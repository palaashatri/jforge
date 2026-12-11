package atri.palaash.jforge.inference;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtSession;
import atri.palaash.jforge.engine.random.LatentNoise;
import atri.palaash.jforge.engine.scheduler.DdimScheduler;
import atri.palaash.jforge.engine.scheduler.EulerScheduler;
import atri.palaash.jforge.engine.scheduler.FlowMatchEulerScheduler;
import atri.palaash.jforge.engine.scheduler.Scheduler;
import atri.palaash.jforge.engine.scheduler.SchedulerConfig;
import atri.palaash.jforge.model.Architecture;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** The one text-to-image loop: condition, denoise, decode. */
final class DiffusionPipeline {

    /** Effective settings after applying the architecture's defaults and limits. */
    record Settings(int width, int height, int steps, float guidance) {

        static Settings of(Architecture architecture, InferenceRequest request) {
            int width = request.width() > 0 ? request.width() : architecture.defaultSize();
            int height = request.height() > 0 ? request.height() : architecture.defaultSize();
            int steps = request.steps() > 0 ? request.steps() : architecture.defaultSteps();
            double guidance = request.guidanceScale() > 0 ? request.guidanceScale() : architecture.defaultGuidance();
            return new Settings(
                    Math.max(256, width / 8 * 8),
                    Math.max(256, height / 8 * 8),
                    Math.max(architecture.minSteps(), Math.min(steps, architecture.maxSteps())),
                    architecture.supportsGuidance() ? (float) guidance : 1f);
        }

        /** At 1 the unconditional pass cancels out, so it is not worth running. */
        boolean useGuidance() {
            return guidance > 1f;
        }
    }

    private final OnnxSessions sessions;

    DiffusionPipeline(OnnxSessions sessions) {
        this.sessions = sessions;
    }

    static List<Path> missingFiles(Architecture architecture, Path bundle) {
        List<String> required = new ArrayList<>(List.of(
                architecture == Architecture.SD3 ? "transformer/model.onnx" : "unet/model.onnx",
                "vae_decoder/model.onnx", "text_encoder/model.onnx",
                "tokenizer/vocab.json", "tokenizer/merges.txt"));
        if (architecture == Architecture.SDXL || architecture == Architecture.SDXL_TURBO
                || architecture == Architecture.SD3) {
            required.addAll(List.of("text_encoder_2/model.onnx",
                    "tokenizer_2/vocab.json", "tokenizer_2/merges.txt"));
        }
        return required.stream().map(bundle::resolve).filter(p -> !Files.exists(p)).toList();
    }

    static Scheduler scheduler(Architecture architecture, Path bundle, int steps) throws IOException {
        Path file = bundle.resolve("scheduler").resolve("scheduler_config.json");
        return switch (architecture) {
            case SD3 -> new FlowMatchEulerScheduler(3f, steps);
            case SD -> new DdimScheduler(SchedulerConfig.load(file, SchedulerConfig.STABLE_DIFFUSION), steps);
            case SDXL -> new EulerScheduler(SchedulerConfig.load(file, SchedulerConfig.STABLE_DIFFUSION), steps);
            case SD_TURBO, SDXL_TURBO -> {
                SchedulerConfig c = SchedulerConfig.load(file, SchedulerConfig.TURBO);
                // Distilled models only work with trailing spacing, whatever the export says.
                yield new EulerScheduler(new SchedulerConfig(c.trainTimesteps(), c.betaStart(), c.betaEnd(),
                        c.betaSchedule(), "trailing", c.stepsOffset(), c.setAlphaToOne()), steps);
            }
        };
    }

    BufferedImage generate(Architecture architecture, Path bundle, InferenceRequest request) throws Exception {
        Settings settings = Settings.of(architecture, request);
        Scheduler scheduler = scheduler(architecture, bundle, settings.steps());

        request.reportProgress("Encoding prompt…");
        TextConditioning text = TextConditioning.encode(sessions, architecture, bundle,
                request.prompt(), request.negativePrompt(), settings.useGuidance());

        float[] latents = denoise(architecture, bundle, request, settings, scheduler, text);

        request.reportProgress("Decoding latents with VAE…");
        return decode(architecture, bundle, settings, latents);
    }

    private float[] denoise(Architecture architecture, Path bundle, InferenceRequest request,
                            Settings settings, Scheduler scheduler, TextConditioning text) throws Exception {
        int channels = architecture.latentChannels();
        int h = settings.height() / 8;
        int w = settings.width() / 8;
        float[] latents = LatentNoise.gaussian(request.seed(), channels * h * w);
        for (int i = 0; i < latents.length; i++) {
            latents[i] *= scheduler.initNoiseSigma();
        }

        Path model = bundle.resolve(architecture == Architecture.SD3 ? "transformer" : "unet").resolve("model.onnx");
        int batch = text.batch();
        float[] input = new float[batch * latents.length];
        request.reportProgress("Loading " + architecture.label() + " denoiser…");
        try (var lease = sessions.open(model)) {
            OrtSession session = lease.get();
            Map<String, OnnxTensor> inputs = new HashMap<>();
            String sampleName = null;
            String timestepName = null;
            try {
                // Conditioning never changes between steps: build those tensors once.
                for (String name : session.getInputNames()) {
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (lower.contains("encoder_hidden") || lower.contains("prompt_embeds") && !lower.contains("pooled")) {
                        inputs.put(name, Tensors.floats(sessions.environment(), session, name,
                                text.hidden(), batch, text.sequence(), text.width()));
                    } else if (lower.contains("text_embeds") || lower.contains("pooled")) {
                        inputs.put(name, Tensors.floats(sessions.environment(), session, name,
                                text.pooled(), batch, text.pooledWidth()));
                    } else if (lower.contains("time_ids")) {
                        inputs.put(name, Tensors.floats(sessions.environment(), session, name,
                                timeIds(settings, batch), batch, 6));
                    } else if (lower.contains("timestep")) {
                        timestepName = name;
                    } else if (lower.contains("sample") || lower.contains("hidden_states")) {
                        sampleName = name;
                    } else {
                        throw new IllegalStateException("The denoiser needs an input JForge cannot supply: " + name);
                    }
                }
                if (sampleName == null || timestepName == null) {
                    throw new IllegalStateException("Not a diffusion denoiser: inputs " + session.getInputNames());
                }
                String output = session.getOutputNames().iterator().next();

                long started = System.currentTimeMillis();
                for (int step = 0; step < scheduler.steps(); step++) {
                    if (request.isCancelled()) {
                        throw new CancellationException();
                    }
                    float scale = scheduler.inputScale(step);
                    for (int b = 0; b < batch; b++) {
                        for (int k = 0; k < latents.length; k++) {
                            input[b * latents.length + k] = latents[k] * scale;
                        }
                    }
                    float[] timesteps = new float[architecture == Architecture.SD3 ? batch : 1];
                    java.util.Arrays.fill(timesteps, scheduler.timestep(step));
                    Tensors.Output prediction;
                    try (OnnxTensor sample = Tensors.floats(sessions.environment(), session, sampleName,
                            input, batch, channels, h, w);
                         OnnxTensor timestep = Tensors.floats(sessions.environment(), session, timestepName,
                                 timesteps, timesteps.length)) {
                        Map<String, OnnxTensor> all = new HashMap<>(inputs);
                        all.put(sampleName, sample);
                        all.put(timestepName, timestep);
                        prediction = Tensors.run(session, all, output);
                    }
                    scheduler.step(step, latents, guide(prediction.data(), latents.length, batch, settings.guidance()));

                    long perStep = (System.currentTimeMillis() - started) / (step + 1);
                    long eta = perStep * (scheduler.steps() - step - 1) / 1000;
                    request.reportProgress(String.format("Denoising: %d/%d steps (%.1fs/step, ETA: %ds)",
                            step + 1, scheduler.steps(), perStep / 1000.0, eta));
                }
            } finally {
                inputs.values().forEach(OnnxTensor::close);
            }
        }
        sessions.finishedWith(model);
        return latents;
    }

    /** Classifier-free guidance over a [negative, positive] batch. */
    static float[] guide(float[] prediction, int length, int batch, float scale) {
        if (prediction.length < batch * length) {
            throw new IllegalStateException("Denoiser returned fewer values than expected");
        }
        float[] out = new float[length];
        if (batch == 1) {
            System.arraycopy(prediction, 0, out, 0, length);
            return out;
        }
        for (int i = 0; i < length; i++) {
            out[i] = prediction[i] + scale * (prediction[length + i] - prediction[i]);
        }
        return out;
    }

    private static float[] timeIds(Settings s, int batch) {
        float[] ids = new float[batch * 6];
        for (int b = 0; b < batch; b++) {
            float[] one = {s.height(), s.width(), 0, 0, s.height(), s.width()};
            System.arraycopy(one, 0, ids, b * 6, 6);
        }
        return ids;
    }

    private BufferedImage decode(Architecture architecture, Path bundle, Settings settings, float[] latents)
            throws Exception {
        float[] scaled = new float[latents.length];
        for (int i = 0; i < latents.length; i++) {
            scaled[i] = latents[i] / architecture.vaeScale() + architecture.vaeShift();
        }
        Path model = bundle.resolve("vae_decoder").resolve("model.onnx");
        Tensors.Output pixels;
        try (var lease = sessions.open(model)) {
            OrtSession session = lease.get();
            String input = session.getInputNames().iterator().next();
            try (OnnxTensor tensor = Tensors.floats(sessions.environment(), session, input, scaled,
                    1, architecture.latentChannels(), settings.height() / 8, settings.width() / 8)) {
                pixels = Tensors.run(session, Map.of(input, tensor), session.getOutputNames().iterator().next());
            }
        }
        sessions.finishedWith(model);
        return ImageOps.fromSignedNchw(pixels.data(), (int) pixels.shape()[3], (int) pixels.shape()[2]);
    }
}

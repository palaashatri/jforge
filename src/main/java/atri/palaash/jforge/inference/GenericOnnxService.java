package atri.palaash.jforge.inference;

import atri.palaash.jforge.model.Architecture;
import atri.palaash.jforge.model.TaskType;
import atri.palaash.jforge.storage.ModelStorage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Entry point for ONNX inference: upscalers go to {@link UpscalePipeline},
 * everything else to {@link DiffusionPipeline} according to its
 * {@link Architecture}.
 */
public class GenericOnnxService implements InferenceService {

    private final ModelStorage storage;
    private final Executor executor;

    public GenericOnnxService(TaskType taskType, ModelStorage storage, Executor executor) {
        this.storage = storage;
        this.executor = executor;
    }

    private static final class Probe {
        static final String PROVIDER = probe();

        private static String probe() {
            String provider = ExecutionProviders.select("auto");
            System.out.println("[JForge] Execution provider: " + ExecutionProviders.displayName(provider));
            return "cpu".equals(provider) ? "" : ExecutionProviders.displayName(provider);
        }
    }

    /** @return the GPU execution provider that automatic selection uses, or "" for CPU */
    public static String detectedProvider() {
        return Probe.PROVIDER;
    }

    /** Free cached sessions and tokenizers; sessions in use are freed when their run ends. */
    public static void clearCache() {
        OnnxSessions.clear();
        TextConditioning.clearTokenizers();
    }

    @Override
    public CompletableFuture<InferenceResult> run(InferenceRequest request) {
        return CompletableFuture.supplyAsync(() -> runNow(request), executor);
    }

    private InferenceResult runNow(InferenceRequest request) {
        if (!storage.isAvailable(request.model())) {
            return InferenceResult.fail("Model not found locally. Open Model Manager and download it first.");
        }
        Path modelPath = storage.modelPath(request.model());
        try {
            request.reportProgress("Starting ONNX Runtime…");
            OnnxSessions sessions = new OnnxSessions(ExecutionProviders.select(request.backend()), modelPath);
            String provider = ExecutionProviders.displayName(sessions.provider());

            if (request.model().taskType() == TaskType.IMAGE_UPSCALE) {
                BufferedImage image = new UpscalePipeline(sessions).upscale(modelPath, request);
                Path out = write(image, "upscaled");
                return InferenceResult.ok("Upscaled to " + image.getWidth() + "×" + image.getHeight(),
                        "EP=" + provider, out.toString(), "image");
            }

            Path bundle = modelPath.getParent().getParent();
            Architecture architecture = Architecture.detect(request.model(), modelPath);
            List<Path> missing = DiffusionPipeline.missingFiles(architecture, bundle);
            if (!missing.isEmpty()) {
                return InferenceResult.fail(architecture.label() + " bundle is incomplete. Missing: "
                        + missing.stream().map(p -> bundle.relativize(p).toString()).collect(Collectors.joining(", "))
                        + ". Download the model again from Model Manager.");
            }
            DiffusionPipeline.Settings settings = DiffusionPipeline.Settings.of(architecture, request);
            BufferedImage image = new DiffusionPipeline(sessions).generate(architecture, bundle, request);
            Path out = write(image, architecture.name().toLowerCase(Locale.ROOT).replace('_', '-'));
            return InferenceResult.ok("Generated image for prompt: \"" + request.prompt() + "\"",
                    architecture.label() + " | " + settings.steps() + " steps | CFG " + settings.guidance()
                            + " | seed " + request.seed() + " | EP=" + provider,
                    out.toString(), "image");
        } catch (CancellationException e) {
            return InferenceResult.fail("Cancelled by user.");
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            System.out.println("[JForge] ERROR: " + message);
            return InferenceResult.fail("Inference failed: " + message);
        }
    }

    private Path write(BufferedImage image, String prefix) throws IOException {
        Path directory = storage.root().resolve("outputs").resolve("images");
        Files.createDirectories(directory);
        Path out = directory.resolve(prefix + "-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS")) + ".png");
        ImageIO.write(image, "png", out.toFile());
        return out;
    }
}

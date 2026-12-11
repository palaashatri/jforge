package atri.palaash.jforge.inference;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtSession;
import atri.palaash.jforge.model.Architecture;
import atri.palaash.jforge.tokenize.ClipTokenizer;
import atri.palaash.jforge.tokenize.T5Tokenizer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns prompts into the denoiser's conditioning tensors. With guidance the
 * batch is [negative, positive]; without it, [positive].
 *
 * @param hidden   [batch, sequence, width] token embeddings
 * @param sequence sequence length
 * @param width    embedding width
 * @param pooled   [batch, pooledWidth], or null for models that take none
 */
record TextConditioning(float[] hidden, int sequence, int width, float[] pooled, int pooledWidth, int batch) {

    private static final int CLIP_LENGTH = 77;
    private static final int T5_LENGTH = 256;
    private static final int SD3_WIDTH = 4096;

    private static final Map<Path, ClipTokenizer> CLIP = new ConcurrentHashMap<>();
    private static final Map<Path, T5Tokenizer> T5 = new ConcurrentHashMap<>();

    /** Embedding of one prompt from one or more encoders. */
    private record Prompt(float[] hidden, int sequence, int width, float[] pooled) {
    }

    static void clearTokenizers() {
        CLIP.clear();
        T5.clear();
    }

    static TextConditioning encode(OnnxSessions sessions, Architecture architecture, Path bundle,
                                   String prompt, String negative, boolean guidance) throws Exception {
        List<String> texts = guidance
                ? List.of(negative == null ? "" : negative, prompt)
                : List.of(prompt);
        boolean xl = architecture == Architecture.SDXL || architecture == Architecture.SDXL_TURBO;
        boolean sd3 = architecture == Architecture.SD3;

        Prompt[] first = clip(sessions, bundle, "text_encoder", "tokenizer", texts, xl || sd3);
        Prompt[] combined = first;
        if (xl || sd3) {
            Prompt[] second = clip(sessions, bundle, "text_encoder_2", "tokenizer_2", texts, true);
            for (int i = 0; i < texts.size(); i++) {
                // CLIP-L and bigG side by side; SD 3 also joins both pooled vectors.
                float[] pooled = sd3 ? concat(first[i].pooled(), second[i].pooled()) : second[i].pooled();
                combined[i] = joinWidth(first[i], second[i], pooled);
            }
        }
        if (sd3) {
            Prompt[] t5 = t5(sessions, bundle, texts);
            for (int i = 0; i < texts.size(); i++) {
                combined[i] = appendSd3(combined[i], t5[i]);
            }
        }
        // SDXL Base is trained with zeros, not an encoded "", for an empty negative prompt.
        if (architecture == Architecture.SDXL && guidance && texts.get(0).isBlank()) {
            Prompt empty = combined[0];
            combined[0] = new Prompt(new float[empty.hidden().length], empty.sequence(), empty.width(),
                    empty.pooled() == null ? null : new float[empty.pooled().length]);
        }

        Prompt shape = combined[0];
        float[] hidden = combined[0].hidden();
        float[] pooled = xl || sd3 ? combined[0].pooled() : null;
        for (int i = 1; i < combined.length; i++) {
            hidden = concat(hidden, combined[i].hidden());
            if (pooled != null) {
                pooled = concat(pooled, combined[i].pooled());
            }
        }
        return new TextConditioning(hidden, shape.sequence(), shape.width(), pooled,
                pooled == null ? 0 : pooled.length / combined.length, combined.length);
    }

    private static Prompt[] clip(OnnxSessions sessions, Path bundle, String encoder, String tokenizerDir,
                                 List<String> texts, boolean penultimate) throws Exception {
        Path model = bundle.resolve(encoder).resolve("model.onnx");
        Path vocab = bundle.resolve(tokenizerDir).resolve("vocab.json");
        ClipTokenizer tokenizer = CLIP.get(vocab);
        if (tokenizer == null) {
            tokenizer = ClipTokenizer.load(vocab, vocab.resolveSibling("merges.txt"));
            CLIP.put(vocab, tokenizer);
        }
        Prompt[] out = new Prompt[texts.size()];
        try (var lease = sessions.open(model)) {
            OrtSession session = lease.get();
            String hiddenName = hiddenOutput(session, penultimate);
            String pooledName = session.getOutputNames().contains("text_embeds") ? "text_embeds"
                    : session.getOutputNames().contains("pooler_output") ? "pooler_output" : null;
            for (int i = 0; i < texts.size(); i++) {
                long[] ids;
                synchronized (tokenizer) {
                    ids = tokenizer.encode(texts.get(i), CLIP_LENGTH);
                }
                String input = inputIds(session);
                try (OnnxTensor tensor = Tensors.integers(sessions.environment(), session, input,
                        ids, 1, ids.length)) {
                    Tensors.Output hidden = Tensors.run(session, Map.of(input, tensor), hiddenName);
                    float[] pooled = pooledName == null ? null
                            : Tensors.run(session, Map.of(input, tensor), pooledName).data();
                    out[i] = new Prompt(hidden.data(), (int) hidden.shape()[1], (int) hidden.shape()[2], pooled);
                }
            }
        }
        sessions.finishedWith(model);
        return out;
    }

    /** SDXL and SD 3 condition on the second to last transformer layer. */
    static String hiddenOutput(OrtSession session, boolean penultimate) {
        return hiddenOutput(List.copyOf(session.getOutputNames()), penultimate);
    }

    static String hiddenOutput(List<String> outputs, boolean penultimate) {
        if (penultimate) {
            int last = outputs.stream()
                    .filter(name -> name.matches("hidden_states\\.\\d+"))
                    .mapToInt(name -> Integer.parseInt(name.substring("hidden_states.".length())))
                    .max().orElse(-1);
            if (last > 0) {
                return "hidden_states." + (last - 1);
            }
        }
        return outputs.contains("last_hidden_state") ? "last_hidden_state" : outputs.get(0);
    }

    private static String inputIds(OrtSession session) {
        return session.getInputNames().stream()
                .filter(name -> name.contains("input_ids"))
                .findFirst()
                .orElse(session.getInputNames().iterator().next());
    }

    /** T5 is optional for SD 3; without it its half of the sequence is zeros. */
    private static Prompt[] t5(OnnxSessions sessions, Path bundle, List<String> texts) throws Exception {
        Path model = bundle.resolve("text_encoder_3").resolve("model.onnx");
        Path json = bundle.resolve("tokenizer_3").resolve("tokenizer.json");
        Prompt[] out = new Prompt[texts.size()];
        if (!Files.exists(model) || !Files.exists(json)) {
            for (int i = 0; i < out.length; i++) {
                out[i] = new Prompt(new float[T5_LENGTH * SD3_WIDTH], T5_LENGTH, SD3_WIDTH, null);
            }
            return out;
        }
        T5Tokenizer tokenizer = T5.get(json);
        if (tokenizer == null) {
            tokenizer = T5Tokenizer.load(json);
            T5.put(json, tokenizer);
        }
        try (var lease = sessions.open(model)) {
            OrtSession session = lease.get();
            String input = inputIds(session);
            for (int i = 0; i < texts.size(); i++) {
                long[] ids = tokenizer.encode(texts.get(i), T5_LENGTH);
                try (OnnxTensor tensor = Tensors.integers(sessions.environment(), session, input,
                        ids, 1, ids.length)) {
                    Tensors.Output hidden = Tensors.run(session, Map.of(input, tensor),
                            hiddenOutput(session, false));
                    out[i] = new Prompt(hidden.data(), (int) hidden.shape()[1], (int) hidden.shape()[2], null);
                }
            }
        }
        sessions.finishedWith(model);
        return out;
    }

    private static Prompt joinWidth(Prompt a, Prompt b, float[] pooled) {
        int width = a.width() + b.width();
        float[] out = new float[a.sequence() * width];
        for (int s = 0; s < a.sequence(); s++) {
            System.arraycopy(a.hidden(), s * a.width(), out, s * width, a.width());
            System.arraycopy(b.hidden(), s * b.width(), out, s * width + a.width(), b.width());
        }
        return new Prompt(out, a.sequence(), width, pooled);
    }

    /** SD 3: pad CLIP to T5's width, then append T5 along the sequence. */
    private static Prompt appendSd3(Prompt clip, Prompt t5) {
        int sequence = clip.sequence() + t5.sequence();
        float[] out = new float[sequence * SD3_WIDTH];
        for (int s = 0; s < clip.sequence(); s++) {
            System.arraycopy(clip.hidden(), s * clip.width(), out, s * SD3_WIDTH, clip.width());
        }
        for (int s = 0; s < t5.sequence(); s++) {
            System.arraycopy(t5.hidden(), s * t5.width(), out, (clip.sequence() + s) * SD3_WIDTH,
                    Math.min(t5.width(), SD3_WIDTH));
        }
        return new Prompt(out, sequence, SD3_WIDTH, clip.pooled());
    }

    static float[] concat(float[] a, float[] b) {
        if (a == null || b == null) {
            throw new IllegalStateException("A text encoder did not produce the pooled embedding this model needs");
        }
        float[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}

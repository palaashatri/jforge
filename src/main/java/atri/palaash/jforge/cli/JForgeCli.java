package atri.palaash.jforge.cli;

import atri.palaash.jforge.api.GenerationRequest;
import atri.palaash.jforge.api.GenerationResult;
import atri.palaash.jforge.api.ImageInput;
import atri.palaash.jforge.api.JForge;
import atri.palaash.jforge.comfy.ComfyWorkflow;
import atri.palaash.jforge.hardware.HardwareMatrix;
import atri.palaash.jforge.perf.BenchmarkHarness;
import atri.palaash.jforge.plugin.JForgePlugin;
import atri.palaash.jforge.plugin.PluginContext;
import atri.palaash.jforge.plugin.PluginManager;
import atri.palaash.jforge.perf.BenchmarkResult;
import atri.palaash.jforge.server.JForgeServer;
import atri.palaash.jforge.video.VideoEncoder;
import atri.palaash.jforge.video.VideoTimeline;
import atri.palaash.jforge.workflow.WorkflowGraph;

import atri.palaash.jforge.inference.ExecutionProviders;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Logger;

/**
 * Headless command-line interface that reuses the same engine as the
 * desktop UI through the {@link JForge} facade.
 *
 * <pre>
 * jforge model list
 * jforge generate --model sd_v15_onnx --prompt "a cat" --steps 20 --seed 42 --width 512 --height 512
 * jforge upscale --model realesrgan --image photo.png
 * </pre>
 *
 * No UI classes are loaded on the CLI path.
 */
public final class JForgeCli {

    /** Not private: the tests run commands through {@link #run}. */
    JForgeCli() {
    }

    public static void main(String[] args) {
        int exit = new JForgeCli().run(args);
        System.exit(exit);
    }

    int run(String[] args) {
        if (args.length == 0) {
            printUsage();
            return 1;
        }
        String command = args[0];
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        // These need no engine, so they must not depend on its model directory being creatable.
        switch (command) {
            case "video" -> {
                return video(rest);
            }
            case "workflow" -> {
                return workflow(rest);
            }
            case "comfy" -> {
                return comfy(rest);
            }
            case "hardware" -> {
                return hardware();
            }
            case "plugin" -> {
                return plugin(rest);
            }
            default -> {
                // An engine command, or an unknown one: handled below.
            }
        }
        try (JForge forge = JForge.create()) {
            switch (command) {
                case "model" -> {
                    return model(forge, rest);
                }
                case "generate" -> {
                    return generate(forge, rest);
                }
                case "upscale" -> {
                    return upscale(forge, rest);
                }
                case "benchmark" -> {
                    return benchmark(forge, rest);
                }
                case "serve" -> {
                    return serve(forge, rest);
                }
                default -> {
                    System.out.println("Unknown command: " + command);
                    printUsage();
                    return 1;
                }
            }
        } catch (IOException e) {
            System.out.println("[jforge] Failed to initialise engine: " + e.getMessage());
            return 1;
        }
    }

    private int model(JForge forge, String[] args) {
        if (args.length >= 1 && "list".equals(args[0])) {
            forge.registry().allModels().stream()
                    .sorted((a, b) -> a.id().compareTo(b.id()))
                    .forEach(d -> System.out.println(d.id() + "\t" + d.taskType().displayName() + "\t" + d.displayName()));
            return 0;
        }
        System.out.println("Usage: jforge model list");
        return 1;
    }

    private int generate(JForge forge, String[] args) {
        String model = value(args, "model", null);
        String prompt = value(args, "prompt", "");

        if (model == null) {
            System.out.println("Usage: jforge generate --model <id> --prompt \"...\" [--negative \"...\"] "
                    + "[--steps N] [--cfg X] [--seed N] [--width N] [--height N] [--backend NAME]");
            System.out.println("Known models:");
            forge.registry().allModels().forEach(d -> System.out.println("  " + d.id()));
            return 1;
        }

        GenerationRequest request;
        try {
            request = generateRequest(forge.requestFor(model), args);
        } catch (IllegalArgumentException e) {
            System.out.println("[jforge] " + e.getMessage());
            return 1;
        }

        System.out.println("[jforge] Generating: " + prompt);
        long start = System.nanoTime();
        GenerationResult result = forge.generate(request);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        if (result.success()) {
            result.images().forEach(image ->
                    System.out.println("[jforge] Wrote " + image.path() + " (" + elapsedMs + " ms)"));
            return 0;
        }
        System.out.println("[jforge] Failed: " + result.error());
        return 1;
    }

    private int upscale(JForge forge, String[] args) {
        String model = value(args, "model", null);
        String image = value(args, "image", null);
        int width = intValue(args, "width", 0);
        int height = intValue(args, "height", 0);

        if (model == null || image == null) {
            System.out.println("Usage: jforge upscale --model <id> --image <path> [--width N] [--height N]");
            System.out.println("Known models:");
            forge.registry().allModels().forEach(d -> System.out.println("  " + d.id()));
            return 1;
        }
        Path source = Path.of(image);
        if (!Files.isRegularFile(source)) {
            System.out.println("[jforge] Input image not found: " + source.toAbsolutePath());
            return 1;
        }

        GenerationRequest request = upscaleRequest(model, source, width, height);
        System.out.println("[jforge] Upscaling: " + source);
        long start = System.nanoTime();
        GenerationResult result = forge.generate(request);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        if (result.success()) {
            result.images().forEach(img ->
                    System.out.println("[jforge] Wrote " + img.path() + " (" + elapsedMs + " ms)"));
            return 0;
        }
        System.out.println("[jforge] Failed: " + result.error());
        return 1;
    }

    /**
     * Pure request factory for the upscale path: routes an input image
     * through the typed API; the legacy engine dispatches by model id.
     */
    /** Apply the command line to a builder that already holds the model's defaults. */
    static GenerationRequest generateRequest(GenerationRequest.Builder builder, String[] args) {
        builder.prompt(value(args, "prompt", ""))
                .negativePrompt(value(args, "negative", ""));
        if (value(args, "steps", null) != null) {
            builder.steps(intValue(args, "steps", 20));
        }
        if (value(args, "width", null) != null) {
            builder.width(intValue(args, "width", 512));
        }
        if (value(args, "height", null) != null) {
            builder.height(intValue(args, "height", 512));
        }
        String cfg = value(args, "cfg", null);
        if (cfg != null) {
            builder.cfgScale(Double.parseDouble(cfg));
        }
        int seed = intValue(args, "seed", -1);
        if (seed >= 0) {
            builder.seed(seed);
        }
        String backend = value(args, "backend", null);
        if (backend != null) {
            builder.backendId(ExecutionProviders.normalize(backend));
        }
        return builder.build();
    }

    static GenerationRequest upscaleRequest(String modelId, Path image, int width, int height) {
        // Without an explicit size, keep the picture's shape at 4x, as the desktop's "Auto" does.
        if (width <= 0 || height <= 0) {
            try {
                java.awt.image.BufferedImage source = javax.imageio.ImageIO.read(image.toFile());
                if (source != null) {
                    double aspect = (double) source.getWidth() / source.getHeight();
                    int w = width > 0 ? width : height > 0 ? (int) Math.round(height * aspect) : source.getWidth() * 4;
                    height = height > 0 ? height : width > 0 ? (int) Math.round(width / aspect) : source.getHeight() * 4;
                    width = w;
                }
            } catch (IOException unreadable) {
                // The engine reports an unreadable input with a clearer message.
            }
        }
        GenerationRequest.Builder builder = GenerationRequest.builder()
                .model(modelId)
                .inputImage(new ImageInput(image, Math.max(0, width), Math.max(0, height)))
                .width(width > 0 ? width : 512)
                .height(height > 0 ? height : 512);
        return builder.build();
    }

    private int video(String[] args) {
        String timelinePath = value(args, "timeline", null);
        String out = value(args, "out", null);
        if (timelinePath == null || out == null) {
            System.out.println("Usage: jforge video --timeline <scene.json> --out <video.mp4> " +
                    "[--width N] [--height N] [--fps N] [--codec h264|h265|vp9] [--bitrate K]");
            return 1;
        }
        Path timelineFile = Path.of(timelinePath);
        if (!Files.isRegularFile(timelineFile)) {
            System.out.println("[jforge] Timeline not found: " + timelineFile.toAbsolutePath());
            return 1;
        }
        if (!VideoEncoder.available()) {
            System.out.println("[jforge] FFmpeg is required for video encoding. Install ffmpeg or set JFORGE_FFMPEG.");
            return 1;
        }
        VideoEncoder.EncodeRequest request = new VideoEncoder.EncodeRequest(
                Path.of(out),
                value(args, "codec", "h264"),
                intValue(args, "width", 512),
                intValue(args, "height", 512),
                intValue(args, "fps", 30),
                intValue(args, "bitrate", 4000));
        try {
            VideoEncoder.encode(VideoTimeline.loadFrom(timelineFile), request);
        } catch (Exception e) {
            System.out.println("[jforge] Video encode failed: " + e.getMessage());
            return 1;
        }
        // The file is complete now. Unreadable metadata is reported, but it must
        // not turn a successful encode into a failure a script would retry.
        System.out.println("[jforge] Wrote " + request.outputPath());
        try {
            System.out.println("[jforge] Metadata " + VideoEncoder.probe(request.outputPath()));
        } catch (IOException e) {
            System.out.println("[jforge] Could not read the video's metadata: " + e.getMessage());
        }
        return 0;
    }

    private int benchmark(JForge forge, String[] args) {
        String model = value(args, "model", null);
        if (model == null) {
            System.out.println("Usage: jforge benchmark --model <id> [--prompt \"...\"] [--steps N] " +
                    "[--width N] [--height N] [--runs N]");
            return 1;
        }
        int steps = intValue(args, "steps", 20);
        int width = intValue(args, "width", 512);
        int height = intValue(args, "height", 512);
        int runs = Math.max(1, intValue(args, "runs", 1));
        List<BenchmarkResult> results = BenchmarkHarness.benchmark(forge,
                new BenchmarkHarness.RunConfig(model, width, height, steps, runs));
        BenchmarkResult avg = BenchmarkHarness.average(results);
        System.out.printf("[jforge] %s: %.2f it/s, avg %.0f ms, peak %.1f MB%n",
                model, avg.stepsPerSecond(), avg.totalMillis(), avg.peakMemoryBytes() / (1024.0 * 1024.0));
        return 0;
    }

    private int workflow(String[] args) {
        if (args.length < 2 || !"validate".equals(args[0])) {
            System.out.println("Usage: jforge workflow validate --file <workflow.json>");
            return 1;
        }
        String file = value(args, "file", null);
        if (file == null) {
            System.out.println("Usage: jforge workflow validate --file <workflow.json>");
            return 1;
        }
        try {
            WorkflowGraph graph = WorkflowGraph.loadFrom(Path.of(file));
            List<String> problems = graph.validate();
            if (!problems.isEmpty()) {
                System.out.println("[jforge] Invalid workflow (" + graph.name() + " v" + graph.version() + "):");
                problems.forEach(problem -> System.out.println("  - " + problem));
                return 1;
            }
            System.out.println("[jforge] Workflow OK: " + graph.name() + " v" + graph.version()
                    + ", " + graph.nodes().size() + " nodes, " + graph.edges().size() + " edges");
            return 0;
        } catch (Exception e) {
            System.out.println("[jforge] Invalid workflow: " + e.getMessage());
            return 1;
        }
    }

    private int plugin(String[] args) {
        if (args.length < 1 || !"list".equals(args[0])) {
            System.out.println("Usage: jforge plugin list");
            return 1;
        }
        PluginManager manager = new PluginManager(new PluginContext(
                Path.of(System.getProperty("user.home"), ".jforge"), Logger.getLogger("jforge.plugin")));
        int loaded = manager.loadAvailable();
        System.out.println("Loaded plugins: " + loaded);
        for (JForgePlugin plugin : manager.all()) {
            System.out.println(plugin.descriptor().id() + "	" + plugin.descriptor().version()
                    + "	api " + plugin.descriptor().apiVersion()
                    + "	" + plugin.descriptor().capabilities());
        }
        return 0;
    }

    private int comfy(String[] args) {
        if (args.length < 2) {
            System.out.println("Usage: jforge comfy import --file <comfy.json> --out <workflow.json>");
            System.out.println("       jforge comfy export --file <workflow.json> --out <comfy.json>");
            return 1;
        }
        String action = args[0];
        String file = value(args, "file", null);
        String out = value(args, "out", null);
        if (file == null || out == null) {
            System.out.println("Usage: jforge comfy " + action + " --file <in.json> --out <out.json>");
            return 1;
        }
        try {
            String json = Files.readString(Path.of(file));
            if ("import".equals(action)) {
                ComfyWorkflow.ImportResult result = ComfyWorkflow.importFromJson(json);
                result.graph.saveTo(Path.of(out));
                System.out.println("[jforge] Imported " + result.graph.nodes().size() + " nodes to " + out);
                result.warnings.forEach(w -> System.out.println("  warning: " + w));
                return 0;
            }
            if ("export".equals(action)) {
                WorkflowGraph graph = WorkflowGraph.loadFrom(Path.of(file));
                Files.writeString(Path.of(out), ComfyWorkflow.exportToJson(graph));
                System.out.println("[jforge] Exported " + graph.nodes().size() + " nodes to " + out);
                return 0;
            }
            System.out.println("Unknown comfy action: " + action);
            return 1;
        } catch (Exception e) {
            System.out.println("[jforge] Comfy conversion failed: " + e.getMessage());
            return 1;
        }
    }

    private int hardware() {
        System.out.println("GPU\tBACKEND\tSTATUS\tNOTES");
        for (HardwareMatrix.Entry entry : HardwareMatrix.all()) {
            System.out.println(entry.gpu() + "\t" + entry.backend() + "\t" + entry.status() + "\t" + entry.notes());
        }
        System.out.println("Verified entries: " + HardwareMatrix.verifiedCount());
        return 0;
    }

    private int serve(JForge forge, String[] args) {
        int port = intValue(args, "port", 8080);
        String host = value(args, "host", "127.0.0.1");
        String token = value(args, "token", System.getenv("JFORGE_TOKEN"));
        try (JForgeServer server = new JForgeServer(forge, host, port, token)) {
            server.start();
            System.out.println("[jforge] REST server listening on http://" + host + ":" + server.port()
                    + (token == null || token.isBlank() ? "" : " (token required)"));
            CountDownLatch stopped = new CountDownLatch(1);
            Runtime.getRuntime().addShutdownHook(new Thread(stopped::countDown));
            stopped.await();
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        } catch (IOException | IllegalArgumentException e) {
            System.out.println("[jforge] Could not start server: " + e.getMessage());
            return 1;
        }
    }

    static String value(String[] args, String key, String fallback) {
        for (int i = 0; i < args.length - 1; i++) {
            if (("--" + key).equals(args[i])) {
                return args[i + 1];
            }
        }
        return fallback;
    }

    static int intValue(String[] args, String key, int fallback) {
        String raw = value(args, key, null);
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            System.out.println("[jforge] Invalid value for --" + key + ": " + raw);
            return fallback;
        }
    }

    private static void printUsage() {
        System.out.println("jforge — local generative media engine (headless)");
        System.out.println();
        System.out.println("Usage:");
        System.out.println("  jforge model list");
        System.out.println("  jforge generate --model <id> --prompt \"...\" [options]");
        System.out.println("  jforge upscale --model <id> --image <path> [--width N] [--height N]");
        System.out.println("  jforge video --timeline <scene.json> --out <video.mp4> [--width N] [--height N] [--fps N]");
        System.out.println("  jforge benchmark --model <id> [--steps N] [--runs N] [--width N] [--height N]");
        System.out.println("  jforge workflow validate --file <workflow.json>");
        System.out.println("  jforge comfy import|export --file <in.json> --out <out.json>");
        System.out.println("  jforge serve [--port N] [--host ADDR --token SECRET]");
        System.out.println("  jforge hardware");
        System.out.println("  jforge plugin list");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  --steps N       denoising steps (default: the model's usual count)");
        System.out.println("  --cfg X         guidance scale (default: the model's usual value)");
        System.out.println("  --negative TXT  what to avoid");
        System.out.println("  --backend NAME  " + String.join("|", ExecutionProviders.BACKENDS) + " (default auto)");
        System.out.println("  --seed N        deterministic seed (default: random)");
        System.out.println("  --width N       output width (default: the model's native size)");
        System.out.println("  --height N      output height (default: the model's native size)");
    }
}
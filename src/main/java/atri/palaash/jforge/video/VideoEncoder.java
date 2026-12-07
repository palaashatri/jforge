package atri.palaash.jforge.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Real video assembly through FFmpeg.
 *
 * <p>Clips are trimmed, converted to square pixels, scaled/padded to the
 * requested frame size without changing their display aspect ratio, normalised
 * to the requested frame rate, concatenated, and encoded to the requested
 * output path. FFmpeg is resolved from {@code JFORGE_FFMPEG} first and then
 * from {@code PATH}; {@link #available()} lets callers fail with a clear
 * message instead of writing a placeholder file.</p>
 */
public final class VideoEncoder {

    private static final long FFMPEG_TIMEOUT_SECONDS = 300;
    private static final long FFPROBE_TIMEOUT_SECONDS = 30;
    /** Most of a tool's output that is kept; the rest of a runaway log is dropped. */
    private static final int MAX_OUTPUT_CHARS = 64_000;

    public record EncodeRequest(
            Path outputPath,
            String codec,
            int width,
            int height,
            double fps,
            int bitrateKbps) {
    }

    /** Exit code and merged output of a finished tool run. */
    record CommandResult(int exitCode, String output) {
        boolean ok() {
            return exitCode == 0;
        }
    }

    private VideoEncoder() {
    }

    /** True when an FFmpeg executable is available. */
    public static boolean available() {
        return ffmpegBinary() != null;
    }

    /** True when ffprobe is available, so {@link #probe} can report media metadata. */
    public static boolean probeAvailable() {
        return ffprobeBinary() != null;
    }

    public static void encode(VideoTimeline timeline, EncodeRequest req) throws IOException {
        encode(timeline, req, FFMPEG_TIMEOUT_SECONDS);
    }

    static void encode(VideoTimeline timeline, EncodeRequest req, long timeoutSeconds) throws IOException {
        if (timeline == null || req == null) {
            throw new IllegalArgumentException("timeline and request are required");
        }
        if (timeline.clipCount() == 0) {
            throw new IllegalArgumentException("timeline has no clips");
        }
        if (req.width() <= 0 || req.height() <= 0 || req.fps() <= 0) {
            throw new IllegalArgumentException("width, height and fps must be positive");
        }
        if (req.width() % 2 != 0 || req.height() % 2 != 0) {
            // libx264 and the other encoders below refuse odd sizes for yuv420p.
            throw new IllegalArgumentException("width and height must be even for "
                    + req.width() + "x" + req.height() + " output");
        }
        String ffmpeg = ffmpegBinary();
        if (ffmpeg == null) {
            throw new IOException("FFmpeg was not found. Install ffmpeg or set JFORGE_FFMPEG.");
        }

        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-y");
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");

        StringBuilder filter = new StringBuilder();
        List<VideoTimeline.Clip> clips = timeline.clips();
        for (int i = 0; i < clips.size(); i++) {
            VideoTimeline.Clip clip = clips.get(i);
            if (clip.sourcePath() == null || clip.sourcePath().isBlank()) {
                throw new IOException("Clip " + clip.id() + " has no source path");
            }
            Path source = Path.of(clip.sourcePath());
            if (!Files.isRegularFile(source)) {
                throw new IOException("Clip source not found: " + clip.sourcePath());
            }
            command.add("-i");
            command.add(source.toAbsolutePath().toString());
            if (i > 0) {
                filter.append(';');
            }
            filter.append('[').append(i).append(":v]")
                    .append("trim=start=").append(formatSeconds(clip.startSec()))
                    .append(":duration=").append(formatSeconds(clip.durationSec()))
                    .append(",setpts=PTS-STARTPTS")
                    // Square pixels first, at the clip's display size: the fit below
                    // ignores the sample aspect ratio, and concat refuses clips whose
                    // sample aspect ratios differ.
                    .append(",scale=iw*sar:ih")
                    .append(",scale=").append(req.width()).append(':').append(req.height())
                    .append(":force_original_aspect_ratio=decrease")
                    .append(",setsar=1")
                    .append(",pad=").append(req.width()).append(':').append(req.height())
                    .append(":(ow-iw)/2:(oh-ih)/2")
                    .append(",fps=").append(formatSeconds(req.fps()))
                    .append("[v").append(i).append(']');
        }
        if (clips.size() > 1) {
            // A new filterchain: it has to be separated from the per-clip chains.
            filter.append(';');
            for (int i = 0; i < clips.size(); i++) {
                filter.append("[v").append(i).append(']');
            }
            filter.append("concat=n=").append(clips.size()).append(":v=1:a=0[vout]");
        } else {
            filter.append(";[v0]null[vout]");
        }

        Path output = req.outputPath().toAbsolutePath();
        Path parent = output.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        command.add("-filter_complex");
        command.add(filter.toString());
        command.add("-map");
        command.add("[vout]");
        command.add("-an");
        command.add("-c:v");
        command.add(codecName(req.codec()));
        if (req.bitrateKbps() > 0) {
            command.add("-b:v");
            command.add(req.bitrateKbps() + "k");
        }
        command.add("-pix_fmt");
        command.add("yuv420p");
        command.add("-movflags");
        command.add("+faststart");
        command.add(output.toString());

        CommandResult result = runCommand(command, timeoutSeconds, "FFmpeg");
        if (!result.ok()) {
            throw new IOException("FFmpeg failed (" + result.exitCode() + "): " + result.output());
        }
        if (!Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg reported success but produced no output: " + output);
        }
    }

    /**
     * Runs a tool to completion and collects its merged output, giving up after
     * {@code timeoutSeconds}. The output is drained while the process runs:
     * reading it to EOF first would wait forever on a tool that stalls with its
     * output pipe open, and the timeout would never be reached.
     */
    static CommandResult runCommand(List<String> command, long timeoutSeconds, String tool) throws IOException {
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        StringBuilder captured = new StringBuilder();
        Thread reader = Thread.ofPlatform().daemon().name("jforge-tool-output").start(
                () -> drain(process.getInputStream(), captured));
        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stop(process, reader);
            throw new IOException(tool + " was interrupted", e);
        }
        if (!finished) {
            stop(process, reader);
            throw new IOException(tool + " timed out after " + timeoutSeconds + "s");
        }
        await(reader);
        return new CommandResult(process.exitValue(), captured.toString().strip());
    }

    private static void stop(Process process, Thread reader) {
        // The whole tree: a wrapper script's children would outlive it and keep
        // the output pipe open.
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        reader.interrupt();
    }

    private static void await(Thread reader) {
        try {
            reader.join(TimeUnit.SECONDS.toMillis(5));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void drain(InputStream in, StringBuilder sink) {
        byte[] buffer = new byte[8192];
        try (in) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (sink.length() < MAX_OUTPUT_CHARS) {
                    sink.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) {
            // The process was torn down; what was captured so far is enough.
        }
    }

    /**
     * Read basic facts about a media file. Uses ffprobe when available and
     * always reports the on-disk size; without ffprobe the metadata keys are
     * simply absent.
     */
    public static Map<String, Object> probe(Path file) throws IOException {
        return probe(file, FFPROBE_TIMEOUT_SECONDS);
    }

    static Map<String, Object> probe(Path file, long timeoutSeconds) throws IOException {
        if (file == null || !Files.exists(file)) {
            throw new IOException("Not found: " + file);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("exists", true);
        result.put("size", Files.size(file));

        String ffprobe = ffprobeBinary();
        if (ffprobe == null) {
            return result;
        }
        String output = runCommand(List.of(
                        ffprobe, "-v", "error",
                        "-show_entries", "format=duration:stream=codec_name,width,height",
                        "-of", "default=noprint_wrappers=1",
                        file.toAbsolutePath().toString()),
                timeoutSeconds, "ffprobe").output();
        for (String line : output.split("\\R")) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (value.isEmpty() || "N/A".equals(value)) {
                continue;
            }
            try {
                result.putIfAbsent(key, switch (key) {
                    case "duration" -> Double.parseDouble(value);
                    case "width", "height" -> Integer.parseInt(value);
                    default -> value;
                });
            } catch (NumberFormatException ignored) {
                result.putIfAbsent(key, value);
            }
        }
        return result;
    }

    private static String codecName(String requested) {
        if (requested == null || requested.isBlank()) {
            return "libx264";
        }
        return switch (requested.toLowerCase(Locale.ROOT)) {
            case "h264", "avc" -> "libx264";
            case "h265", "hevc" -> "libx265";
            case "vp9" -> "libvpx-vp9";
            case "av1" -> "libaom-av1";
            default -> requested;
        };
    }

    private static String formatSeconds(double value) {
        return String.format(Locale.ROOT, "%.3f", Math.max(0, value));
    }

    /** The FFmpeg executable to use: {@code JFORGE_FFMPEG} when it names a file, else the one on {@code PATH}. */
    static String ffmpegBinary() {
        return binary("JFORGE_FFMPEG", "ffmpeg");
    }

    private static String ffprobeBinary() {
        return binary("JFORGE_FFPROBE", "ffprobe");
    }

    private static String binary(String env, String name) {
        String override = System.getenv(env);
        if (override != null && !override.isBlank() && Files.isExecutable(Path.of(override))) {
            return override;
        }
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        String exe = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? name + ".exe"
                : name;
        for (String entry : path.split(java.io.File.pathSeparator)) {
            if (entry.isBlank()) {
                continue;
            }
            Path candidate = Path.of(entry, exe);
            if (Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }
}

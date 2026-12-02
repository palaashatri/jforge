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
 * <p>Clips are trimmed, scaled/padded to the requested frame size, normalised
 * to the requested frame rate, concatenated, and encoded to the requested
 * output path. FFmpeg is resolved from {@code JFORGE_FFMPEG} first and then
 * from {@code PATH}; {@link #available()} lets callers fail with a clear
 * message instead of writing a placeholder file.</p>
 */
public final class VideoEncoder {

    private static final long FFMPEG_TIMEOUT_SECONDS = 300;

    public record EncodeRequest(
            Path outputPath,
            String codec,
            int width,
            int height,
            double fps,
            int bitrateKbps) {
    }

    private VideoEncoder() {
    }

    /** True when an FFmpeg executable is available. */
    public static boolean available() {
        return ffmpegBinary() != null;
    }

    public static void encode(VideoTimeline timeline, EncodeRequest req) throws IOException {
        if (timeline == null || req == null) {
            throw new IllegalArgumentException("timeline and request are required");
        }
        if (timeline.clipCount() == 0) {
            throw new IllegalArgumentException("timeline has no clips");
        }
        if (req.width() <= 0 || req.height() <= 0 || req.fps() <= 0) {
            throw new IllegalArgumentException("width, height and fps must be positive");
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
                    .append(",scale=").append(req.width()).append(':').append(req.height())
                    .append(":force_original_aspect_ratio=decrease")
                    .append(",pad=").append(req.width()).append(':').append(req.height())
                    .append(":(ow-iw)/2:(oh-ih)/2")
                    .append(",fps=").append(formatSeconds(req.fps()))
                    .append("[v").append(i).append(']');
        }
        if (clips.size() > 1) {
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

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        String log;
        try (InputStream in = process.getInputStream()) {
            log = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try {
            if (!process.waitFor(FFMPEG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("FFmpeg timed out after " + FFMPEG_TIMEOUT_SECONDS + "s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("FFmpeg was interrupted", e);
        }
        if (process.exitValue() != 0) {
            throw new IOException("FFmpeg failed (" + process.exitValue() + "): " + log.strip());
        }
        if (!Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg reported success but produced no output: " + output);
        }
    }

    /**
     * Read basic facts about a media file. Uses ffprobe when available and
     * always reports the on-disk size.
     */
    public static Map<String, Object> probe(Path file) throws IOException {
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
        Process process = new ProcessBuilder(
                ffprobe, "-v", "error",
                "-show_entries", "format=duration:stream=codec_name,width,height",
                "-of", "default=noprint_wrappers=1",
                file.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try {
            process.waitFor(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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

    private static String ffmpegBinary() {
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

package atri.palaash.jforge.video;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VideoTimelineTest {
    @Test void addAndDuration() {
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", "a.mp4", 0, 2.5, 24));
        tl.addClip(new VideoTimeline.Clip("c2", "b.mp4", 2.5, 1.5, 24));
        assertEquals(2, tl.clipCount());
        assertEquals(4.0, tl.durationSec(), 1e-9);
        tl.removeClip("c1");
        assertEquals(1, tl.clipCount());
        tl.clear();
        assertEquals(0, tl.clipCount());
    }

    @Test void savesAndLoadsTimeline(@TempDir Path tmp) throws Exception {
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", "a.mp4", 0.5, 2.0, 24));
        tl.addClip(new VideoTimeline.Clip("c2", "b.mp4", 1.0, 1.5, 30));
        Path file = tmp.resolve("scene.json");
        tl.saveTo(file);
        assertTrue(Files.size(file) > 0);

        VideoTimeline loaded = VideoTimeline.loadFrom(file);
        assertEquals(2, loaded.clipCount());
        assertEquals(3.5, loaded.durationSec(), 1e-9);
        assertEquals(file.toAbsolutePath().getParent().resolve("b.mp4").toString(),
                loaded.clips().get(1).sourcePath(), "a relative source path is taken relative to the timeline file");
        assertEquals(30, loaded.clips().get(1).fps());
    }

    @Test void encodesRealVideoWithFfmpeg(@TempDir Path tmp) throws Exception {
        assumeTrue(VideoEncoder.available(), "ffmpeg not installed");
        Path source = makeTestClip(tmp.resolve("source.mp4"), "red");
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", source.toString(), 0, 1.0, 30));

        Path out = tmp.resolve("out").resolve("video.mp4");
        VideoEncoder.encode(tl, new VideoEncoder.EncodeRequest(out, "h264", 320, 240, 30, 1000));

        assertTrue(Files.isRegularFile(out));
        assertTrue(Files.size(out) > 100);
        Map<String, Object> probe = VideoEncoder.probe(out);
        assertEquals(true, probe.get("exists"));
        if (VideoEncoder.probeAvailable()) {
            assertEquals(320, probe.get("width"));
            assertEquals(240, probe.get("height"));
            assertEquals(1.0, ((Number) probe.get("duration")).doubleValue(), 0.25);
        }
    }

    @Test void encodesMultipleClipsIntoOneVideo(@TempDir Path tmp) throws Exception {
        assumeTrue(VideoEncoder.available(), "ffmpeg not installed");
        Path red = makeTestClip(tmp.resolve("red.mp4"), "red");
        Path blue = makeTestClip(tmp.resolve("blue.mp4"), "blue");
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", red.toString(), 0, 1.0, 30));
        tl.addClip(new VideoTimeline.Clip("c2", blue.toString(), 0, 1.0, 30));

        Path out = tmp.resolve("out").resolve("video.mp4");
        VideoEncoder.encode(tl, new VideoEncoder.EncodeRequest(out, "h264", 320, 240, 30, 1000));

        assertTrue(Files.isRegularFile(out));
        assertTrue(Files.size(out) > 100);
        if (VideoEncoder.probeAvailable()) {
            Map<String, Object> probe = VideoEncoder.probe(out);
            assertEquals(320, probe.get("width"));
            assertEquals(240, probe.get("height"));
            assertEquals(2.0, ((Number) probe.get("duration")).doubleValue(), 0.3);
        }
    }

    @Test void rejectsOddDimensions(@TempDir Path tmp) {
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", tmp.resolve("clip.mp4").toString(), 0, 1.0, 30));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> VideoEncoder.encode(
                tl, new VideoEncoder.EncodeRequest(tmp.resolve("out.mp4"), "h264", 321, 241, 30, 0)));

        assertTrue(error.getMessage().contains("even"), error.getMessage());
    }

    @Test void rejectsMissingClipSource(@TempDir Path tmp) {
        assumeTrue(VideoEncoder.available(), "ffmpeg not installed");
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", tmp.resolve("missing.mp4").toString(), 0, 1.0, 30));
        IOException error = assertThrows(IOException.class, () -> VideoEncoder.encode(
                tl, new VideoEncoder.EncodeRequest(tmp.resolve("out.mp4"), "h264", 64, 64, 30, 0)));
        assertTrue(error.getMessage().contains("not found"), error.getMessage());
        assertFalse(Files.exists(tmp.resolve("out.mp4")));
    }

    @Test void rejectsEmptyTimeline(@TempDir Path tmp) {
        assertThrows(IllegalArgumentException.class, () -> VideoEncoder.encode(
                new VideoTimeline(),
                new VideoEncoder.EncodeRequest(tmp.resolve("out.mp4"), "h264", 64, 64, 30, 0)));
    }

    // ── Tool process handling ─────────────────────────────────────────────────

    @Test void commandGivesUpWhenTheToolStallsWithItsOutputPipeOpen() {
        assumeFalse(isWindows(), "uses sh");
        long start = System.nanoTime();

        IOException error = assertThrows(IOException.class, () -> VideoEncoder.runCommand(
                List.of("sh", "-c", "sleep 60"), 1, "stalled tool"));

        long elapsedSeconds = (System.nanoTime() - start) / 1_000_000_000;
        assertTrue(error.getMessage().contains("timed out after 1s"), error.getMessage());
        assertTrue(elapsedSeconds < 20, "took " + elapsedSeconds + "s");
    }

    @Test void commandTakesAStalledToolsChildrenDownToo(@TempDir Path tmp) throws Exception {
        assumeFalse(isWindows(), "uses sh");
        Path pidFile = tmp.resolve("child.pid");
        // The pid file is a positional argument: the shell quotes it, so a path with spaces works.
        String script = "sleep 60 & echo $! > \"$1\"; wait";

        assertThrows(IOException.class, () -> VideoEncoder.runCommand(
                List.of("sh", "-c", script, "sh", pidFile.toString()), 1, "wrapper"));

        long child = childPid(pidFile);
        assertTrue(diesWithin(child, 10), "the wrapper's child " + child + " outlived the timeout");
    }

    @Test void commandFinishesWhenTheToolWritesALotOfOutput() throws Exception {
        assumeFalse(isWindows(), "uses sh");

        VideoEncoder.CommandResult result = VideoEncoder.runCommand(
                List.of("sh", "-c", "head -c 20000000 /dev/zero | tr '\\0' x"), 60, "flooding tool");

        assertTrue(result.ok());
        assertTrue(result.output().length() > 1_000);
        assertTrue(result.output().length() <= 100_000, "output was not capped: " + result.output().length());
    }

    @Test void commandReportsTheExitCodeAndTheMergedOutput() throws Exception {
        assumeFalse(isWindows(), "uses sh");

        VideoEncoder.CommandResult result = VideoEncoder.runCommand(
                List.of("sh", "-c", "echo out; echo err >&2; exit 3"), 30, "tool");

        assertEquals(3, result.exitCode());
        assertEquals("out\nerr", result.output());
    }

    @Test void encodesClipsWithDifferentSampleAspectRatios(@TempDir Path tmp) throws Exception {
        assumeTrue(VideoEncoder.available(), "ffmpeg not installed");
        Path square = makeTestClip(tmp.resolve("square.mp4"), "red");
        // Same 320x240 frames, but twice as wide on screen.
        Path wide = makeTestClip(tmp.resolve("wide.mp4"), "blue", "setsar=2/1");
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("a", square.toString(), 0, 1.0, 30));
        tl.addClip(new VideoTimeline.Clip("b", wide.toString(), 0, 1.0, 30));

        Path out = tmp.resolve("out.mp4");
        VideoEncoder.encode(tl, new VideoEncoder.EncodeRequest(out, "h264", 320, 240, 30, 1000));

        assertTrue(Files.size(out) > 100, "concat used to refuse clips whose sample aspect ratios differ");
        if (VideoEncoder.probeAvailable()) {
            Map<String, Object> probe = VideoEncoder.probe(out);
            assertEquals(320, probe.get("width"));
            assertEquals(240, probe.get("height"));
        }
        BufferedImage frame = frameAt(out, 1.5, tmp.resolve("frame.png"));
        assertTrue(isDark(frame.getRGB(160, 20)), "the wide clip is letterboxed, not squeezed to fill the height");
        assertTrue(isBlue(frame.getRGB(160, 120)), "the wide clip keeps its picture in the middle");
    }

    @Test void relativeClipPathsResolveAgainstTheTimelineFile(@TempDir Path tmp) throws Exception {
        Path scene = tmp.resolve("scene.json");
        Files.writeString(scene, "{\"clips\": [{\"id\": \"c1\", \"sourcePath\": \"clips/a.mp4\", "
                + "\"startSec\": 0, \"durationSec\": 1.0, \"fps\": 30}]}");

        VideoTimeline timeline = VideoTimeline.loadFrom(scene);

        assertEquals(tmp.resolve("clips").resolve("a.mp4").toAbsolutePath().toString(),
                timeline.clips().get(0).sourcePath(), "a relative path is taken relative to the timeline file");

        assumeTrue(VideoEncoder.available(), "ffmpeg not installed");
        makeTestClip(tmp.resolve("clips").resolve("a.mp4"), "green");
        Path out = tmp.resolve("out.mp4");
        VideoEncoder.encode(timeline, new VideoEncoder.EncodeRequest(out, "h264", 320, 240, 30, 1000));
        assertTrue(Files.size(out) > 100, "the clip is found wherever the command is run from");
    }

    private static boolean isDark(int rgb) {
        return (rgb >> 16 & 0xFF) < 40 && (rgb >> 8 & 0xFF) < 40 && (rgb & 0xFF) < 40;
    }

    private static boolean isBlue(int rgb) {
        return (rgb & 0xFF) > 150 && (rgb >> 16 & 0xFF) < 80;
    }

    private static BufferedImage frameAt(Path video, double seconds, Path png) throws IOException {
        run(List.of(VideoEncoder.ffmpegBinary(), "-y", "-hide_banner", "-loglevel", "error",
                "-ss", String.format(Locale.ROOT, "%.2f", seconds), "-i", video.toString(),
                "-frames:v", "1", png.toString()), 120);
        return ImageIO.read(png.toFile());
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** The pid a wrapper script wrote for its background child. */
    private static long childPid(Path pidFile) throws Exception {
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        for (; ; ) {
            if (Files.isRegularFile(pidFile)) {
                String text = Files.readString(pidFile).trim();
                if (!text.isEmpty()) {
                    return Long.parseLong(text);
                }
            }
            if (System.nanoTime() >= giveUp) {
                fail("the wrapper never wrote its child's pid to " + pidFile);
            }
            Thread.sleep(50);
        }
    }

    private static boolean diesWithin(long pid, long seconds) throws InterruptedException {
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (handle.isPresent() && handle.get().isAlive() && System.nanoTime() < giveUp) {
            Thread.sleep(50);
        }
        return handle.isEmpty() || !handle.get().isAlive();
    }

    private static Path makeTestClip(Path out, String color) throws IOException {
        return makeTestClip(out, color, null);
    }

    private static Path makeTestClip(Path out, String color, String videoFilter) throws IOException {
        Path parent = out.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        List<String> command = new ArrayList<>(List.of(
                VideoEncoder.ffmpegBinary(), "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "color=c=" + color + ":s=320x240:d=2:r=30"));
        if (videoFilter != null) {
            command.add("-vf");
            command.add(videoFilter);
        }
        command.addAll(List.of("-c:v", "libx264", "-pix_fmt", "yuv420p", out.toString()));
        run(command, 120);
        return out;
    }

    private static void run(List<String> command, long timeoutSeconds) throws IOException {
        VideoEncoder.CommandResult result =
                VideoEncoder.runCommand(command, timeoutSeconds, "ffmpeg (test clip)");
        if (!result.ok()) {
            throw new IOException("ffmpeg failed (" + result.exitCode() + "): " + result.output());
        }
    }
}

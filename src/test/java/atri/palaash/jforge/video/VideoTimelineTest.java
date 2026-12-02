package atri.palaash.jforge.video;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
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
        assertEquals("b.mp4", loaded.clips().get(1).sourcePath());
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
        assertEquals(320, probe.get("width"));
        assertEquals(240, probe.get("height"));
        assertEquals(1.0, ((Number) probe.get("duration")).doubleValue(), 0.25);
    }

    @Test void rejectsMissingClipSource(@TempDir Path tmp) {
        VideoTimeline tl = new VideoTimeline();
        tl.addClip(new VideoTimeline.Clip("c1", tmp.resolve("missing.mp4").toString(), 0, 1.0, 30));
        IOException error = assertThrows(IOException.class, () -> VideoEncoder.encode(
                tl, new VideoEncoder.EncodeRequest(tmp.resolve("out.mp4"), "h264", 64, 64, 30, 0)));
        assertTrue(error.getMessage().contains("not found") || error.getMessage().contains("FFmpeg"));
    }

    @Test void rejectsEmptyTimeline(@TempDir Path tmp) {
        assertThrows(IllegalArgumentException.class, () -> VideoEncoder.encode(
                new VideoTimeline(),
                new VideoEncoder.EncodeRequest(tmp.resolve("out.mp4"), "h264", 64, 64, 30, 0)));
    }

    private static Path makeTestClip(Path out, String color) throws Exception {
        String ffmpeg = System.getenv("JFORGE_FFMPEG");
        if (ffmpeg == null || ffmpeg.isBlank()) {
            ffmpeg = "ffmpeg";
        }
        Process p = new ProcessBuilder(
                ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "color=c=" + color + ":s=320x240:d=2:r=30",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", out.toString())
                .redirectErrorStream(true)
                .start();
        String log = new String(p.getInputStream().readAllBytes());
        if (!p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw new IOException("could not build test clip: " + log);
        }
        return out;
    }
}

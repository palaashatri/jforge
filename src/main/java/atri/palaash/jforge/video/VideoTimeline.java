package atri.palaash.jforge.video;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class VideoTimeline {
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public record Clip(String id, String sourcePath, double startSec, double durationSec, double fps) {}
    private final List<Clip> clips = new ArrayList<>();
    private double durationSec = 0;

    public void addClip(Clip clip) { clips.add(clip); durationSec += clip.durationSec(); }
    public void removeClip(String id) { clips.removeIf(c -> c.id().equals(id)); recalc(); }
    private void recalc() { durationSec = clips.stream().mapToDouble(Clip::durationSec).sum(); }
    public List<Clip> clips() { return Collections.unmodifiableList(clips); }
    public double durationSec() { return durationSec; }
    public int clipCount() { return clips.size(); }
    public void clear() { clips.clear(); durationSec = 0; }

    /** Persist the clip list as JSON so timelines survive across runs. */
    public void saveTo(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        MAPPER.writeValue(file.toFile(), new Persisted(List.copyOf(clips)));
    }

    public static VideoTimeline loadFrom(Path file) throws IOException {
        Persisted persisted = MAPPER.readValue(file.toFile(), Persisted.class);
        VideoTimeline timeline = new VideoTimeline();
        if (persisted.clips() != null) {
            for (Clip clip : persisted.clips()) {
                timeline.addClip(clip);
            }
        }
        return timeline;
    }

    public record Persisted(List<Clip> clips) {}
}

package atri.palaash.jforge.hardware;

import java.util.List;
import java.util.Map;

/**
 * Declared hardware support and the evidence behind it.
 *
 * <p>Status is deliberately conservative: none of these entries has an
 * automated run in this repository, so they are all {@code unverified}.
 * Change an entry to {@code verified} only when a named person, date and
 * reproducible run (or CI job) is recorded in the notes.</p>
 */
public final class HardwareMatrix {
    public record Entry(String gpu, String backend, String status, String notes) {}
    private static final List<Entry> MATRIX = List.of(
            new Entry("NVIDIA RTX 4090", "CUDA/TensorRT", "unverified", "no hardware run in this repository"),
            new Entry("NVIDIA RTX 3080", "CUDA", "unverified", "no hardware run in this repository"),
            new Entry("AMD RDNA3", "ROCm/DirectML", "unverified", "ROCm via ONNX Runtime; no physical hardware"),
            new Entry("Intel Arc A770", "OpenVINO", "unverified", "OpenVINO via ONNX Runtime; no physical hardware"),
            new Entry("Apple M2", "CoreML", "unverified", "no macOS CI job or hardware run in this repository"),
            new Entry("Apple M1", "CoreML", "unverified", "community reports only")
    );
    public static List<Entry> all() { return MATRIX; }
    public static Map<String, String> summary() {
        java.util.HashMap<String,String> m = new java.util.HashMap<>();
        for (Entry e : MATRIX) m.put(e.gpu(), e.status());
        return Map.copyOf(m);
    }
    public static long verifiedCount() {
        return MATRIX.stream().filter(e -> "verified".equals(e.status())).count();
    }
}

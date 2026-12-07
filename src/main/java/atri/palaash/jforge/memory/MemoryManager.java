package atri.palaash.jforge.memory;

import atri.palaash.jforge.api.GenerationRequest;
import atri.palaash.jforge.engine.ModelBundle;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MemoryManager {
    public enum MemoryMode { LOW, BALANCED, PERFORMANCE }

    private final long availableBytes;
    private MemoryMode mode = MemoryMode.BALANCED;
    private final Map<String, Long> loadedComponents = new LinkedHashMap<>();

    public MemoryManager(long availableBytes) { this.availableBytes = availableBytes; }

    public MemoryMode mode() { return mode; }
    public void setMode(MemoryMode m) { this.mode = m; }

    public MemoryEstimate estimate(ModelBundle bundle, GenerationRequest req) {
        return estimate(parseMemory(bundle.minimumMemory()), req);
    }

    /** Estimate from an explicit base model size (bytes). */
    public MemoryEstimate estimate(long baseBytes, GenerationRequest req) {
        return estimate(baseBytes, req.width(), req.height(), req.batchSize(), req.steps());
    }

    /**
     * Estimate for an explicit shape. The window's legacy request carries the
     * step count in its batch slot, so callers pass the parts they mean.
     */
    public MemoryEstimate estimate(long baseBytes, int width, int height, int batchSize, int steps) {
        long latent = (long) width * height * 4 * 4;
        long batch = latent * batchSize;
        long stepsTerm = batch * steps / 20;
        long total = baseBytes + batch + stepsTerm;
        if (mode == MemoryMode.LOW) total = (long)(total * 0.7);
        if (mode == MemoryMode.PERFORMANCE) total = (long)(total * 1.3);
        long mb = 1024 * 1024;
        String breakdown = String.format("base=%d MB + latents=%d MB + steps=%d MB (mode=%s)",
                baseBytes / mb, batch / mb, stepsTerm / mb, mode);
        return MemoryEstimate.of(total, breakdown);
    }

    /** The memory an estimate has to fit in: model weights and activations. */
    public long availableBytes() { return availableBytes; }

    /**
     * The memory ONNX Runtime loads weights and activations into: the
     * machine's physical memory. The Java heap limit stands in only where the
     * size of the memory cannot be read.
     */
    public static long physicalMemoryBytes() {
        java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        if (os instanceof com.sun.management.OperatingSystemMXBean bean) {
            long total = bean.getTotalMemorySize();
            if (total > 0) {
                return total;
            }
        }
        return Runtime.getRuntime().maxMemory();
    }

    public boolean canFit(MemoryEstimate est) { return est.fitsIn(availableBytes); }

    public void trackLoaded(String component, long bytes) { loadedComponents.put(component, bytes); }
    public void evict(String component) { loadedComponents.remove(component); }
    public void evictAll() { loadedComponents.clear(); }
    public long usedBytes() { return loadedComponents.values().stream().mapToLong(Long::longValue).sum(); }
    public long freeBytes() { return Math.max(0, availableBytes - usedBytes()); }

    public static long parseMemory(String s) {
        if (s == null || s.isBlank() || s.equals("unknown")) return 2L * 1024 * 1024 * 1024;
        s = s.trim().toUpperCase();
        try {
            if (s.endsWith("GB")) return (long)(Double.parseDouble(s.replace("GB","").trim()) * 1024*1024*1024);
            if (s.endsWith("MB")) return (long)(Double.parseDouble(s.replace("MB","").trim()) * 1024*1024);
        } catch (Exception ignored) {}
        return 2L * 1024 * 1024 * 1024;
    }
}

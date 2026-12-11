package atri.palaash.jforge.inference;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import atri.palaash.jforge.memory.MemoryManager;
import atri.palaash.jforge.storage.ModelFiles;

import java.nio.file.Path;

/**
 * Opens sessions for one run through a process wide, byte bounded cache.
 * <p>
 * When a bundle is large compared with the machine, optimisation stops short
 * of ONNX Runtime's layout rewrites (which keep a second copy of the weights)
 * and each component is freed as soon as its stage is over.
 */
final class OnnxSessions {

    private static final long PHYSICAL = MemoryManager.physicalMemoryBytes();
    private static final SessionCache<OrtSession> CACHE = new SessionCache<>(PHYSICAL / 2);

    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final String provider;
    private final boolean constrained;

    OnnxSessions(String provider, Path modelFile) {
        this.provider = provider;
        this.constrained = ModelFiles.bundleBytes(modelFile) > PHYSICAL / 6;
    }

    OrtEnvironment environment() {
        return environment;
    }

    String provider() {
        return provider;
    }

    SessionCache<OrtSession>.Lease open(Path model) throws Exception {
        return CACHE.acquire(key(model), ModelFiles.componentBytes(model), () -> create(model));
    }

    /** Call when a stage is finished with a model. */
    void finishedWith(Path model) {
        if (constrained) {
            CACHE.release(key(model));
        }
    }

    static void clear() {
        CACHE.clear();
    }

    private String key(Path model) {
        return provider + "|" + constrained + "|" + model.toAbsolutePath();
    }

    private OrtSession create(Path model) throws Exception {
        System.out.println("[JForge] Loading " + model.getParent().getFileName() + "/" + model.getFileName()
                + " (" + ExecutionProviders.displayName(provider) + (constrained ? ", low memory" : "") + ")");
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setOptimizationLevel(constrained
                    ? OrtSession.SessionOptions.OptLevel.EXTENDED_OPT
                    : OrtSession.SessionOptions.OptLevel.ALL_OPT);
            options.setCPUArenaAllocator(!constrained);
            options.setMemoryPatternOptimization(true);
            options.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors()));
            ExecutionProviders.enable(options, provider);
            return environment.createSession(model.toString(), options);
        }
    }
}

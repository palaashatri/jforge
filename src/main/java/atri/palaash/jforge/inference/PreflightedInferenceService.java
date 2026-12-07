package atri.palaash.jforge.inference;

import atri.palaash.jforge.memory.MemoryEstimate;
import atri.palaash.jforge.memory.MemoryManager;
import atri.palaash.jforge.model.ModelDescriptor;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToLongFunction;

/**
 * Refuses an inference request that cannot fit in the machine's memory before
 * a model is loaded.
 *
 * <p>The desktop window calls {@link InferenceService} directly, so it never
 * passed through the {@link MemoryManager} preflight that {@code JForge.generate}
 * runs for the CLI and the embeddable API. This adapter wraps a task service in
 * the same preflight: ONNX Runtime keeps weights and activations outside the
 * Java heap, so the budget is the machine's memory, not {@code -Xmx}.
 */
public final class PreflightedInferenceService implements InferenceService {

    private final InferenceService delegate;
    private final MemoryManager memory;
    private final ToLongFunction<ModelDescriptor> baseBytes;

    /**
     * @param delegate  the service that runs the request when it fits
     * @param memory    the preflight budget and estimate
     * @param baseBytes the model's size in bytes (weights), resolved per descriptor
     */
    public PreflightedInferenceService(InferenceService delegate, MemoryManager memory,
                                       ToLongFunction<ModelDescriptor> baseBytes) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.memory = Objects.requireNonNull(memory, "memory");
        this.baseBytes = Objects.requireNonNull(baseBytes, "baseBytes");
    }

    @Override
    public CompletableFuture<InferenceResult> run(InferenceRequest request) {
        Objects.requireNonNull(request, "request");
        ModelDescriptor model = request.model();
        if (model != null) {
            long base = Math.max(0, baseBytes.applyAsLong(model));
            // The legacy request carries the denoising step count in its batch
            // slot, and the window renders one image per run.
            MemoryEstimate estimate = memory.estimate(base, request.width(), request.height(), 1, request.batch());
            if (!memory.canFit(estimate)) {
                return CompletableFuture.completedFuture(InferenceResult.fail(String.format(
                        "Estimated %d MB needed, more than the %d MB this machine may use (%s). "
                                + "Lower width/height/steps or use a smaller model.",
                        estimate.estimatedBytes() / (1024 * 1024),
                        memory.availableBytes() / (1024 * 1024),
                        estimate.breakdown())));
            }
        }
        return delegate.run(request);
    }
}

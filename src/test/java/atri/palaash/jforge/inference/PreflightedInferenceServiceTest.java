package atri.palaash.jforge.inference;

import atri.palaash.jforge.memory.MemoryManager;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.TaskType;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreflightedInferenceServiceTest {

    private static final ModelDescriptor MODEL = new ModelDescriptor(
            "test_model", "Test model", TaskType.TEXT_TO_IMAGE, "test/model.onnx", "", "");

    private static InferenceRequest request(int width, int height, int steps) {
        return new InferenceRequest(MODEL, "a cat", "", 7.0, 42, steps,
                width, height, "", false, "", false);
    }

    private static InferenceService delegateThatRan(AtomicBoolean ran) {
        return request -> {
            ran.set(true);
            return CompletableFuture.completedFuture(
                    InferenceResult.ok("done", "generated", "out.png", "image/png"));
        };
    }

    @Test
    void refusesARequestThatCannotFitWithoutCallingTheService() {
        AtomicBoolean ran = new AtomicBoolean();
        // 4 GiB of weights + 8192x8192 latents for 200 steps is far over 8 GiB.
        PreflightedInferenceService service = new PreflightedInferenceService(
                delegateThatRan(ran), new MemoryManager(8L << 30), model -> 4L << 30);

        InferenceResult result = service.run(request(8192, 8192, 200)).join();

        assertFalse(result.success());
        assertTrue(result.details().contains("Estimated"), result.details());
        assertTrue(result.details().contains("8192 MB"), "the message names the budget: " + result.details());
        assertFalse(ran.get(), "the model must not be loaded when the preflight refuses");
    }

    @Test
    void admitsARequestThatFitsAndDelegates() {
        AtomicBoolean ran = new AtomicBoolean();
        PreflightedInferenceService service = new PreflightedInferenceService(
                delegateThatRan(ran), new MemoryManager(64L << 30), model -> 2L << 30);

        InferenceResult result = service.run(request(512, 512, 20)).join();

        assertTrue(result.success(), result.details());
        assertTrue(ran.get(), "a fitting request reaches the service");
    }

    @Test
    void theBudgetComesFromTheMemoryManagerNotTheHeap() {
        AtomicBoolean ran = new AtomicBoolean();
        // ~15 GiB by the estimate: admitted with a 64 GB budget, refused with 8 GB.
        PreflightedInferenceService roomy = new PreflightedInferenceService(
                delegateThatRan(ran), new MemoryManager(64L << 30), model -> 4L << 30);
        PreflightedInferenceService tight = new PreflightedInferenceService(
                delegateThatRan(new AtomicBoolean()), new MemoryManager(8L << 30), model -> 4L << 30);

        assertTrue(roomy.run(request(8192, 8192, 200)).join().success());
        assertFalse(tight.run(request(8192, 8192, 200)).join().success());
    }

    @Test
    void aRequestWithoutAModelIsLeftToTheService() {
        AtomicBoolean ran = new AtomicBoolean();
        PreflightedInferenceService service = new PreflightedInferenceService(
                delegateThatRan(ran), new MemoryManager(1), model -> Long.MAX_VALUE);

        InferenceResult result = service.run(new InferenceRequest(
                null, "a cat", "", 7.0, 42, 20, 512, 512, "", false, "", false)).join();

        assertTrue(result.success());
        assertTrue(ran.get());
    }
}

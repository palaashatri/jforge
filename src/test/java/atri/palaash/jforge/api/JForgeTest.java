package atri.palaash.jforge.api;

import atri.palaash.jforge.engine.ModelBundle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JForgeTest {

    @Test
    void createBuildsEngineWithoutUi(@TempDir Path modelRoot) throws Exception {
        try (JForge forge = JForge.create(modelRoot)) {
            assertNotNull(forge.pipeline());
            assertNotNull(forge.memoryManager());
            assertTrue(forge.registry().allModels().size() >= 3,
                    "built-in registry should contain the default models");
        }
    }

    @Test
    void unknownModelFailsActionably(@TempDir Path modelRoot) throws Exception {
        try (JForge forge = JForge.create(modelRoot)) {
            GenerationResult result = forge.generate(GenerationRequest.builder()
                    .model("definitely-not-registered")
                    .prompt("x")
                    .steps(4)
                    .width(512)
                    .height(512)
                    .build());
            assertFalse(result.success());
            assertTrue(result.error().contains("definitely-not-registered"),
                    "error must name the unknown model id: " + result.error());
            assertTrue(result.error().contains("jforge model list"),
                    "error must point at 'jforge model list': " + result.error());
        }
    }

    @Test
    void bundlesDeriveFamilyFromTaskType(@TempDir Path modelRoot) throws Exception {
        try (JForge forge = JForge.create(modelRoot)) {
            var registry = forge.registry();
            var t2i = registry.byTask(atri.palaash.jforge.model.TaskType.TEXT_TO_IMAGE).get(0);
            var upscale = registry.byTask(atri.palaash.jforge.model.TaskType.IMAGE_UPSCALE).get(0);

            GenerationRequest req = GenerationRequest.builder().model(t2i.id()).build();
            ModelBundle t2iBundle = JForge.bundleFor(t2i, req);
            assertEquals("stable-diffusion", t2iBundle.family());
            assertEquals(t2i.id(), t2iBundle.id());
            assertEquals(t2i.relativePath(), t2iBundle.componentRoot());

            GenerationRequest upReq = GenerationRequest.builder().model(upscale.id()).build();
            ModelBundle upBundle = JForge.bundleFor(upscale, upReq);
            assertEquals("realesrgan", upBundle.family());
            // no invented architecture: unknown until real ingestion exists
            assertEquals("", upBundle.architecture());
        }
    }

    @Test
    void memoryEstimateScalesWithRequest(@TempDir Path modelRoot) throws Exception {
        try (JForge forge = JForge.create(modelRoot)) {
            GenerationRequest small = GenerationRequest.builder().model("sd_v15_onnx")
                    .width(256).height(256).steps(5).batchSize(1).build();
            GenerationRequest large = GenerationRequest.builder().model("sd_v15_onnx")
                    .width(1024).height(1024).steps(40).batchSize(2).build();
            long base = 512L * 1024 * 1024;
            assertTrue(forge.memoryManager().estimate(base, large).estimatedBytes()
                            > forge.memoryManager().estimate(base, small).estimatedBytes());
        }
    }

    @Test
    void thePreflightComparesAgainstTheMemoryBudgetNotTheJavaHeap(@TempDir Path tmp) throws Exception {
        // About 19 GB by the estimate: base + latents + steps.
        GenerationRequest big = GenerationRequest.builder().model("sd_v15_onnx").prompt("a cat")
                .width(8192).height(8192).batchSize(4).steps(50).build();

        try (JForge roomy = JForge.create(tmp.resolve("roomy"), 64L << 30)) {
            GenerationResult result = roomy.generate(big);
            assertFalse(result.error().contains("Estimated"),
                    "admitted with a 64 GB budget although the heap limit is "
                            + Runtime.getRuntime().maxMemory() + " bytes: " + result.error());
        }
        try (JForge tight = JForge.create(tmp.resolve("tight"), 8L << 30)) {
            GenerationResult result = tight.generate(big);
            assertTrue(result.error().contains("Estimated"), result.error());
            assertTrue(result.error().contains("8192 MB"), "the message names the budget that applies: " + result.error());
        }
    }

    @Test
    void theDefaultBudgetIsTheMachinesMemory() {
        com.sun.management.OperatingSystemMXBean os =
                (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long total = os.getTotalMemorySize();
        if (total > 0) {
            assertEquals(total, JForge.physicalMemoryBytes());
        }
    }

    @Test
    void emptyPromptAndDefaultsAreValid(@TempDir Path modelRoot) throws Exception {
        try (JForge forge = JForge.create(modelRoot)) {
            // Construction + request building must never require a UI thread
            GenerationRequest req = GenerationRequest.builder()
                    .model("sd_v15_onnx")
                    .prompt("")
                    .build();
            assertTrue(req.steps() >= 1);
            assertTrue(req.batchSize() >= 1);
            assertTrue(req.width() >= 8);
            assertTrue(req.height() >= 8);
        }
    }
}
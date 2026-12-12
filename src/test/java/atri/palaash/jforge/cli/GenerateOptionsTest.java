package atri.palaash.jforge.cli;

import atri.palaash.jforge.api.GenerationRequest;
import atri.palaash.jforge.api.JForge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GenerateOptionsTest {

    @Test
    void acceptsCfgNegativeAndBackendAndKeepsModelDefaults(@TempDir Path dir) throws Exception {
        try (JForge forge = JForge.create(dir)) {
            GenerationRequest turbo = JForgeCli.generateRequest(forge.requestFor("sd_turbo_onnx"), new String[]{});
            assertEquals(4, turbo.steps());
            GenerationRequest full = JForgeCli.generateRequest(forge.requestFor("sdxl_base_onnx"),
                    new String[]{"--cfg", "4.5", "--negative", "blurry", "--backend", "dml"});
            assertEquals(1024, full.width());
            assertEquals(4.5, full.cfgScale());
            assertEquals("blurry", full.negativePrompt());
            assertEquals("directml", full.backendId().orElseThrow());
            assertThrows(IllegalArgumentException.class, () -> JForgeCli.generateRequest(
                    forge.requestFor("sd_v15_onnx"), new String[]{"--backend", "quantum"}));
        }
    }
}

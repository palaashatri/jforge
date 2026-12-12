package atri.palaash.jforge.inference;

import atri.palaash.jforge.model.Architecture;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.TaskType;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DiffusionPipelineTest {

    private static ModelDescriptor model(String id, String path) {
        return new ModelDescriptor(id, id, TaskType.TEXT_TO_IMAGE, path, "", "");
    }

    private static InferenceRequest request(double guidance, int steps) {
        return new InferenceRequest(model("m", "m/unet/model.onnx"), "p", "", guidance, 1, steps,
                0, 0, "", false, "", "cpu");
    }

    @Test
    void picksTheArchitectureFromTheBundleNotAFixedId() {
        Path p = Path.of("x/unet/model.onnx");
        assertEquals(Architecture.SD, Architecture.detect(model("hf_someone_dreamshaper", "x/unet/model.onnx"), p));
        assertEquals(Architecture.SD_TURBO, Architecture.detect(model("hf_a_sd_turbo", "x/unet/model.onnx"), p));
        assertEquals(Architecture.SDXL, Architecture.detect(model("hf_a_sdxl_vae_fix", "x/unet/model.onnx"), p));
        assertEquals(Architecture.SDXL_TURBO, Architecture.detect(model("sdxl_turbo_onnx", "x/unet/model.onnx"), p));
        assertEquals(Architecture.SD3,
                Architecture.detect(model("hf_a_sd35", "x/transformer/model.onnx"), p));
    }

    @Test
    void userGuidanceIsHonouredAndZeroMeansTheModelsDefault() {
        assertEquals(3f, DiffusionPipeline.Settings.of(Architecture.SD, request(3, 0)).guidance());
        assertEquals(7.5f, DiffusionPipeline.Settings.of(Architecture.SD, request(0, 0)).guidance());
        assertFalse(DiffusionPipeline.Settings.of(Architecture.SDXL, request(1, 0)).useGuidance());
        assertFalse(DiffusionPipeline.Settings.of(Architecture.SD_TURBO, request(7, 0)).useGuidance());
    }

    @Test
    void guidanceExtrapolatesFromTheNegativeHalf() {
        assertArrayEquals(new float[]{7f, -2f},
                DiffusionPipeline.guide(new float[]{1, 1, 3, 0}, 2, 2, 3f));
    }

    @Test
    void sdxlStyleEncodersUseThePenultimateLayer() {
        List<String> outputs = List.of("last_hidden_state", "hidden_states.0", "hidden_states.11", "hidden_states.12");
        assertEquals("hidden_states.11", TextConditioning.hiddenOutput(outputs, true));
        assertEquals("last_hidden_state", TextConditioning.hiddenOutput(outputs, false));
    }
}

package atri.palaash.jforge.storage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BundleFilesTest {

    @Test
    void takesWhatInferenceNeedsAndNothingElse() {
        List<String> listing = List.of("README.md", "model_index.json", "unet/model.onnx", "unet/model.onnx_data",
                "unet/diffusion_pytorch_model.safetensors", "text_encoder/model.onnx",
                "text_encoder/pytorch_model.bin", "tokenizer/vocab.json", "tokenizer/tokenizer_config.json",
                "scheduler/scheduler_config.json", "vae_encoder/model.onnx", "safety_checker/model.onnx",
                "unet/../../evil");
        assertEquals(List.of("unet/model.onnx", "unet/model.onnx_data", "text_encoder/model.onnx",
                "tokenizer/vocab.json", "tokenizer/tokenizer_config.json", "scheduler/scheduler_config.json"),
                ModelDownloader.bundleFiles(listing));
    }
}

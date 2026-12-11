package atri.palaash.jforge.storage;

import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.TaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelStorageLocationTest {

    private static final ModelDescriptor MODEL =
            new ModelDescriptor("m", "m", TaskType.TEXT_TO_IMAGE, "a/unet/model.onnx", "", "");

    @Test
    void findsModelsAnOlderCliDownloadedElsewhere(@TempDir Path dir) throws Exception {
        Path legacy = dir.resolve("legacy");
        Files.createDirectories(legacy.resolve("a/unet"));
        Files.writeString(legacy.resolve("a/unet/model.onnx"), "x");
        ModelStorage storage = new ModelStorage(dir.resolve("new"), legacy);
        assertEquals(legacy.resolve("a/unet/model.onnx"), storage.modelPath(MODEL));
    }

    @Test
    void bundleSizeCountsExternalDataInEveryComponent(@TempDir Path dir) throws Exception {
        for (String file : new String[]{"unet/model.onnx", "unet/weights.pb", "text_encoder/model.onnx",
                "vae_decoder/model.onnx"}) {
            Files.createDirectories(dir.resolve(file).getParent());
            Files.write(dir.resolve(file), new byte[10]);
        }
        assertEquals(40, ModelFiles.bundleBytes(dir.resolve("unet/model.onnx")));
    }
}

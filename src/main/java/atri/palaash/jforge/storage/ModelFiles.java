package atri.palaash.jforge.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Sizes of model files on disk, external tensor data included. */
public final class ModelFiles {

    private static final List<String> COMPONENTS = List.of("unet", "transformer", "text_encoder",
            "text_encoder_2", "text_encoder_3", "vae_decoder");

    private ModelFiles() {
    }

    /** @return bytes of one component: its directory, or just the file if it stands alone */
    public static long componentBytes(Path modelFile) {
        Path dir = modelFile.getParent();
        if (dir != null && dir.getFileName() != null && COMPONENTS.contains(dir.getFileName().toString())) {
            try (Stream<Path> files = Files.list(dir)) {
                return files.filter(Files::isRegularFile).mapToLong(ModelFiles::size).sum();
            } catch (IOException e) {
                return size(modelFile);
            }
        }
        return size(modelFile);
    }

    /**
     * @param modelFile the registered model file
     * @return bytes of every component in its bundle, or of the file itself
     */
    public static long bundleBytes(Path modelFile) {
        Path dir = modelFile.getParent();
        if (dir == null || dir.getFileName() == null || !COMPONENTS.contains(dir.getFileName().toString())) {
            return size(modelFile);
        }
        Path bundle = dir.getParent();
        long total = 0;
        for (String component : COMPONENTS) {
            Path model = bundle.resolve(component).resolve("model.onnx");
            if (Files.isRegularFile(model)) {
                total += componentBytes(model);
            }
        }
        return total;
    }

    private static long size(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.size(file) : 0;
        } catch (IOException e) {
            return 0;
        }
    }
}

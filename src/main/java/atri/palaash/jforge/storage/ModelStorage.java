package atri.palaash.jforge.storage;

import atri.palaash.jforge.model.ModelDescriptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Manages the local file-system storage for downloaded AI models.
 * <p>
 * Think of this as a filing cabinet for models. It keeps track of
 * the root directory where models are stored and provides simple
 * methods to check if a model is available, get its path, and ensure
 * its parent directory exists before downloading.
 */
public class ModelStorage {

    /** The root directory under which all model files are stored. */
    private final Path modelRoot;
    private final Path legacyRoot;

    /** The one default location, shared by the desktop app, CLI and Java API. */
    public ModelStorage() {
        this(defaultRoot(), Paths.get(System.getProperty("user.home"), ".jforge", "models"));
    }

    public ModelStorage(Path modelRoot) {
        this(modelRoot, null);
    }

    ModelStorage(Path modelRoot, Path legacyRoot) {
        this.modelRoot = modelRoot;
        this.legacyRoot = legacyRoot;
    }

    /** {@code -Djforge.models}, then {@code JFORGE_MODELS}, then {@code ~/.jforge-models}. */
    public static Path defaultRoot() {
        String configured = System.getProperty("jforge.models", System.getenv("JFORGE_MODELS"));
        return configured != null && !configured.isBlank()
                ? Paths.get(configured)
                : Paths.get(System.getProperty("user.home"), ".jforge-models");
    }

    public Path root() {
        return modelRoot;
    }

    /**
     * Resolves the expected file-system path for a given model descriptor.
     *
     * @param descriptor the model descriptor
     * @return the full path where the model file would be located
     */
    public Path modelPath(ModelDescriptor descriptor) {
        Path path = modelRoot.resolve(descriptor.relativePath());
        // Models fetched by older CLI builds stay usable where they are.
        if (legacyRoot != null && !Files.exists(path)) {
            Path legacy = legacyRoot.resolve(descriptor.relativePath());
            if (Files.exists(legacy)) {
                return legacy;
            }
        }
        return path;
    }

    /**
     * Checks whether the model described by {@code descriptor} already
     * exists on disk as a regular file.
     *
     * @param descriptor the model descriptor
     * @return {@code true} if the model file exists and is a regular file
     */
    public boolean isAvailable(ModelDescriptor descriptor) {
        Path file = modelPath(descriptor);
        return Files.exists(file) && Files.isRegularFile(file);
    }

    /**
     * Creates the parent directory of the model file if it does not
     * already exist. Must be called before writing a new model file.
     *
     * @param descriptor the model descriptor
     * @throws IOException if the directory cannot be created
     */
    public void ensureParentDirectory(ModelDescriptor descriptor) throws IOException {
        Path target = modelRoot.resolve(descriptor.relativePath());
        Files.createDirectories(target.getParent());
    }
}

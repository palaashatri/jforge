package atri.palaash.jforge.model;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** The diffusion families JForge can run, with the settings that differ between them. */
public enum Architecture {
    SD("Stable Diffusion", 512, 20, 5, 50, 7.5, 0.18215f, 0f),
    SD_TURBO("SD Turbo", 512, 4, 1, 8, 1.0, 0.18215f, 0f),
    SDXL("SDXL", 1024, 30, 5, 50, 7.5, 0.13025f, 0f),
    SDXL_TURBO("SDXL Turbo", 512, 4, 1, 8, 1.0, 0.13025f, 0f),
    SD3("Stable Diffusion 3", 1024, 28, 5, 50, 7.0, 1.5305f, 0.0609f);

    private final String label;
    private final int defaultSize;
    private final int defaultSteps;
    private final int minSteps;
    private final int maxSteps;
    private final double defaultGuidance;
    private final float vaeScale;
    private final float vaeShift;

    Architecture(String label, int defaultSize, int defaultSteps, int minSteps, int maxSteps,
                 double defaultGuidance, float vaeScale, float vaeShift) {
        this.label = label;
        this.defaultSize = defaultSize;
        this.defaultSteps = defaultSteps;
        this.minSteps = minSteps;
        this.maxSteps = maxSteps;
        this.defaultGuidance = defaultGuidance;
        this.vaeScale = vaeScale;
        this.vaeShift = vaeShift;
    }

    public String label() { return label; }
    public int defaultSize() { return defaultSize; }
    public int defaultSteps() { return defaultSteps; }
    public int minSteps() { return minSteps; }
    public int maxSteps() { return maxSteps; }
    public double defaultGuidance() { return defaultGuidance; }
    public float vaeScale() { return vaeScale; }
    public float vaeShift() { return vaeShift; }

    /** Turbo models are distilled without classifier-free guidance. */
    public boolean supportsGuidance() {
        return this != SD_TURBO && this != SDXL_TURBO;
    }

    public int latentChannels() {
        return this == SD3 ? 16 : 4;
    }

    /**
     * Work out the family from the bundle's layout and name, so that models
     * found on Hugging Face run as well as the registered ones.
     *
     * @param descriptor the model
     * @param modelPath  its {@code unet/model.onnx} or {@code transformer/model.onnx};
     *                   need not exist yet
     * @return the architecture
     */
    public static Architecture detect(ModelDescriptor descriptor, Path modelPath) {
        if (descriptor.relativePath().contains("transformer/")) {
            return SD3;
        }
        String name = (descriptor.id() + " " + descriptor.displayName()).toLowerCase(Locale.ROOT);
        Path bundle = modelPath.getParent() == null ? null : modelPath.getParent().getParent();
        boolean xl = name.contains("sdxl") || name.contains("-xl") || name.contains("_xl")
                || (bundle != null && Files.isDirectory(bundle.resolve("text_encoder_2")));
        boolean turbo = name.contains("turbo");
        if (xl) {
            return turbo ? SDXL_TURBO : SDXL;
        }
        return turbo ? SD_TURBO : SD;
    }
}

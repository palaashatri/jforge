package atri.palaash.jforge.api;

import atri.palaash.jforge.engine.CancellationToken;
import atri.palaash.jforge.engine.LoadOptions;
import atri.palaash.jforge.engine.ModelBundle;
import atri.palaash.jforge.engine.ProgressListener;
import atri.palaash.jforge.engine.legacy.LegacyInferencePipeline;
import atri.palaash.jforge.engine.legacy.OnnxRuntimeBackend;
import atri.palaash.jforge.inference.GenericOnnxService;
import atri.palaash.jforge.inference.InferenceService;
import atri.palaash.jforge.memory.MemoryEstimate;
import atri.palaash.jforge.memory.MemoryManager;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.ModelRegistry;
import atri.palaash.jforge.model.Architecture;
import atri.palaash.jforge.storage.ModelFiles;
import atri.palaash.jforge.storage.ModelStorage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Entry point to the embeddable JForge engine.
 *
 * <pre>{@code
 * try (JForge forge = JForge.create()) {
 *     GenerationResult result = forge.generate(
 *             GenerationRequest.builder()
 *                     .model("sd_v15_onnx")
 *                     .prompt("a cat")
 *                     .steps(20)
 *                     .build());
 *     result.images().get(0).path();
 * }
 * }</pre>
 *
 * <p>This facade wires the legacy ONNX Runtime engine behind the new typed
 * {@link GenerationRequest} API through a {@link LegacyInferencePipeline}.
 * It requires no Swing/Compose classes and no UI.
 */
public final class JForge implements AutoCloseable {

    private final ModelRegistry registry;
    private final ModelStorage storage;
    private final ExecutorService executor;
    private final LegacyInferencePipeline pipeline;
    private final MemoryManager memoryManager;

    private JForge(ModelRegistry registry, ModelStorage storage, ExecutorService executor,
                   LegacyInferencePipeline pipeline, MemoryManager memoryManager) {
        this.registry = registry;
        this.storage = storage;
        this.executor = executor;
        this.pipeline = pipeline;
        this.memoryManager = memoryManager;
    }

    /**
     * Create an engine rooted at the default models directory.
     *
     * @return a new engine; caller must close it
     * @throws IOException if the model root cannot be created
     */
    public static JForge create() throws IOException {
        return create(new ModelStorage(), physicalMemoryBytes());
    }

    /**
     * Create an engine rooted at an explicit models directory.
     *
     * @param modelRoot directory where models are stored (created if missing)
     * @return a new engine; caller must close it
     * @throws IOException if the model root cannot be created
     */
    public static JForge create(Path modelRoot) throws IOException {
        return create(modelRoot, physicalMemoryBytes());
    }

    /**
     * Create an engine whose memory preflight compares against
     * {@code memoryBudgetBytes}. ONNX Runtime keeps model weights and
     * activations in native memory, so the budget is memory the process can
     * use, not the Java heap: a heap limit of 512 MB must not turn away a
     * model that fits in the machine's memory.
     */
    static JForge create(Path modelRoot, long memoryBudgetBytes) throws IOException {
        return create(new ModelStorage(modelRoot), memoryBudgetBytes);
    }

    private static JForge create(ModelStorage storage, long memoryBudgetBytes) throws IOException {
        Files.createDirectories(storage.root());
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        ModelRegistry registry = new ModelRegistry();
        GenericOnnxService delegate = new GenericOnnxService(
                atri.palaash.jforge.model.TaskType.TEXT_TO_IMAGE, storage, executor);
        InferenceService service = delegate;
        LegacyInferencePipeline pipeline = new LegacyInferencePipeline(
                service, bundle -> registry.allModels().stream()
                        .filter(d -> d.id().equals(bundle.id()))
                        .findFirst()
                        .orElse(null));
        return new JForge(registry, storage, executor, pipeline, new MemoryManager(memoryBudgetBytes));
    }

    /**
     * The memory weights and activations are loaded into: the machine's
     * physical memory. The Java heap limit stands in only where the size of
     * the memory cannot be read.
     */
    static long physicalMemoryBytes() {
        return MemoryManager.physicalMemoryBytes();
    }

    /**
     * All registered model descriptors (id → descriptor).
     *
     * @return the model registry
     */
    public ModelRegistry registry() {
        return registry;
    }

    /**
     * The pipeline driving this facade (advisory; the legacy engine owns
     * session and scheduler selection internally).
     *
     * @return the pipeline
     */
    public LegacyInferencePipeline pipeline() {
        return pipeline;
    }

    /** Memory preflight/accounting for this engine. */
    public MemoryManager memoryManager() {
        return memoryManager;
    }

    /**
     * Execute a generation request on the configured pipeline.
     *
     * @param request the typed request
     * @return the result (success or an actionable failure)
     */
    public GenerationResult generate(GenerationRequest request) {
        return generate(request, ProgressListener.NONE, CancellationToken.NONE);
    }

    /**
     * Execute a generation request with progress and cancellation hooks.
     *
     * @param request      the typed request
     * @param progress     progress listener (never null)
     * @param cancellation cancellation token (never null)
     * @return the result
     */
    public GenerationResult generate(GenerationRequest request,
                                     ProgressListener progress,
                                     CancellationToken cancellation) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(progress, "progress");
        Objects.requireNonNull(cancellation, "cancellation");
        ModelDescriptor descriptor = findDescriptor(request.modelId());
        if (descriptor == null) {
            return GenerationResult.fail(request.modelId(), "Unknown model '"
                    + request.modelId() + "'. Run 'jforge model list' to see registered models.");
        }
        ModelBundle bundle = bundleFor(descriptor, request);
        long onDisk = ModelFiles.bundleBytes(storage.modelPath(descriptor));
        long baseBytes = onDisk > 0 ? onDisk
                : descriptor.fileSizeBytes() > 0 ? descriptor.fileSizeBytes()
                : MemoryManager.parseMemory(bundle.minimumMemory());
        MemoryEstimate estimate = memoryManager.estimate(baseBytes, request);
        if (!memoryManager.canFit(estimate)) {
            return GenerationResult.fail(request.modelId(), String.format(
                    "Estimated %d MB needed, more than the %d MB this engine may use (%s). " +
                    "Lower width/height/steps, reduce batch size, or use a smaller model.",
                    estimate.estimatedBytes() / (1024 * 1024),
                    memoryManager.availableBytes() / (1024 * 1024),
                    estimate.breakdown()));
        }
        memoryManager.trackLoaded(descriptor.id(), baseBytes);
        try (var loaded = pipeline.load(bundle, new OnnxRuntimeBackend(), LoadOptions.DEFAULT)) {
            return pipeline.generate(loaded, request, progress, cancellation);
        } catch (Exception e) {
            return GenerationResult.fail(request.modelId(), messageOf(e));
        }
    }

    /**
     * A builder already set to the model's usual step count, size and guidance.
     *
     * @param modelId a registered model id; unknown ids get the builder's own defaults
     * @return the builder
     */
    public GenerationRequest.Builder requestFor(String modelId) {
        GenerationRequest.Builder builder = GenerationRequest.builder().model(modelId);
        ModelDescriptor descriptor = findDescriptor(modelId);
        if (descriptor != null && descriptor.taskType() == atri.palaash.jforge.model.TaskType.TEXT_TO_IMAGE) {
            Architecture architecture = Architecture.detect(descriptor, storage.modelPath(descriptor));
            builder.steps(architecture.defaultSteps())
                    .width(architecture.defaultSize())
                    .height(architecture.defaultSize())
                    .cfgScale(architecture.defaultGuidance());
        }
        return builder;
    }

    private ModelDescriptor findDescriptor(String modelId) {
        return registry.allModels().stream()
                .filter(d -> d.id().equals(modelId))
                .findFirst()
                .orElse(null);
    }

    /**
     * Derive the bundle identity from what the registry actually knows:
     * display name, storage root, source URL, and a family implied by the
     * task type. Architecture is left empty until real bundle ingestion
     * (safetensors / Diffusers) lands — the legacy engine still dispatches
     * by model id internally.
     */
    static ModelBundle bundleFor(ModelDescriptor descriptor, GenerationRequest request) {
        return ModelBundle.builder()
                .id(descriptor.id())
                .displayName(descriptor.displayName())
                .family(familyOf(descriptor.taskType()))
                .componentRoot(descriptor.relativePath())
                .source(descriptor.sourceUrl())
                .recommendedSteps(request.steps())
                .recommendedCfg(request.cfgScale())
                .build();
    }

    private static String familyOf(atri.palaash.jforge.model.TaskType taskType) {
        return switch (taskType) {
            case TEXT_TO_IMAGE -> "stable-diffusion";
            case IMAGE_UPSCALE -> "realesrgan";
        };
    }

    private static String messageOf(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    @Override
    public void close() {
        executor.close();
    }
}

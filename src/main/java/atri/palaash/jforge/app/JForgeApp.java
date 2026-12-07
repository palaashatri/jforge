package atri.palaash.jforge.app;

import atri.palaash.jforge.cli.JForgeCli;
import atri.palaash.jforge.inference.InferenceService;
import atri.palaash.jforge.inference.PreflightedInferenceService;
import atri.palaash.jforge.inference.ServiceFactory;
import atri.palaash.jforge.memory.MemoryManager;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.ModelRegistry;
import atri.palaash.jforge.model.TaskType;
import atri.palaash.jforge.storage.ModelDownloader;
import atri.palaash.jforge.storage.ModelStorage;
import atri.palaash.jforge.ui.MainFrame;
import atri.palaash.jforge.ui.NativeLookAndFeel;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Application entry point for JForge. Bootstraps the model registry, storage,
 * downloader, inference services, and launches the main Swing window with a
 * macOS-optimized look and feel.
 */
public class JForgeApp {

    /**
     * Application entry point. Configures macOS desktop integration, initializes
     * the model registry, storage, HTTP client, downloader, inference services,
     * and opens the main window on the Swing event thread.
     *
     * @param args command-line arguments; when present they are handled by the
     *             headless CLI instead of opening the desktop window
     */
    public static void main(String[] args) {
        if (args != null && args.length > 0) {
            JForgeCli.main(args);
            return;
        }
        configureDesktopIntegration();

        System.out.println("[JForge] Starting \u2014 Java " + Runtime.version()
                + ", " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        System.out.println("[JForge] Max heap: " + (Runtime.getRuntime().maxMemory() / (1024 * 1024)) + " MB"
                + ", CPUs: " + Runtime.getRuntime().availableProcessors());

        ExecutorService workerPool = Executors.newVirtualThreadPerTaskExecutor();
        ModelStorage storage = new ModelStorage();
        ModelRegistry registry = new ModelRegistry();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        ModelDownloader downloader = new ModelDownloader(httpClient, storage, workerPool);
        Map<TaskType, InferenceService> services = new EnumMap<>(TaskType.class);
        ServiceFactory serviceFactory = new ServiceFactory(registry, storage, workerPool);
        // The window calls InferenceService directly; wrap it in the same
        // memory preflight JForge.generate runs, against physical memory.
        MemoryManager windowMemory = new MemoryManager(MemoryManager.physicalMemoryBytes());
        for (TaskType type : TaskType.values()) {
            services.put(type, new PreflightedInferenceService(
                    serviceFactory.create(type), windowMemory, descriptor -> modelBytes(storage, descriptor)));
        }

        Runtime.getRuntime().addShutdownHook(new Thread(workerPool::close));

        NativeLookAndFeel.apply();

        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame(registry, storage, downloader, services);
            frame.setVisible(true);
        });
    }

    /**
     * The model's weight size: the registered size, else the file actually on
     * disk (0 when it has not been downloaded yet).
     */
    private static long modelBytes(ModelStorage storage, ModelDescriptor descriptor) {
        if (descriptor.fileSizeBytes() > 0) {
            return descriptor.fileSizeBytes();
        }
        Path file = storage.modelPath(descriptor);
        try {
            return Files.isRegularFile(file) ? Files.size(file) : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Sets macOS-specific system properties for native menu bar integration
     * and FlatLaf embedded title bar styling. No-op on other operating systems.
     */
    private static void configureDesktopIntegration() {
        String osName = System.getProperty("os.name", "").toLowerCase();
        if (osName.contains("mac")) {
            System.setProperty("apple.laf.useScreenMenuBar", "true");
            System.setProperty("apple.awt.application.name", "JForge");
            System.setProperty("apple.awt.application.appearance", "system");
            // Enable FlatLaf embedded title bar on macOS for a unified toolbar look
            System.setProperty("flatlaf.menuBarEmbedded", "true");
            System.setProperty("flatlaf.useWindowDecorations", "false");
        }
    }
}

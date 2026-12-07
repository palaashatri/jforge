package atri.palaash.jforge.ui;

import atri.palaash.jforge.inference.InferenceService;
import atri.palaash.jforge.model.ModelRegistry;
import atri.palaash.jforge.model.TaskType;
import atri.palaash.jforge.storage.ModelDownloader;
import atri.palaash.jforge.storage.ModelStorage;
import atri.palaash.jforge.ui.workspace.CanvasPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Builds the real window, the way {@code JForgeApp} does. It needs a display,
 * so it is skipped on a runner without one.
 */
class MainFrameTest {

    @Test void theWindowOpensOnImagine(@TempDir Path tmp) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
        MainFrame frame = build(tmp);

        try {
            assertEquals("Imagine", frame.currentCard());
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void canvasShortcutsOnlyActWhileTheCanvasIsOnScreen(@TempDir Path tmp) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
        Path png = tmp.resolve("layer.png");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        MainFrame frame = build(tmp);

        try {
            CanvasPanel canvas = frame.canvas();
            canvas.addImageLayer(png);
            Action undo = frame.getRootPane().getActionMap().get("canvas.undo");

            undo.actionPerformed(null);                    // Imagine is on screen
            assertEquals(1, canvas.getDocument().layerCount(), "the shortcut edited the hidden canvas");

            frame.showCard("Canvas");
            assertEquals("Canvas", frame.currentCard());
            undo.actionPerformed(null);
            assertEquals(0, canvas.getDocument().layerCount(), "the shortcut works once the canvas is on screen");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    /** The frame is built on the event thread, with its files under a temporary home. */
    private static MainFrame build(Path tmp) throws Exception {
        String realHome = System.getProperty("user.home");
        System.setProperty("user.home", tmp.toString());
        try {
            AtomicReference<MainFrame> frame = new AtomicReference<>();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ModelStorage storage = new ModelStorage(tmp.resolve("models"));
                    Map<TaskType, InferenceService> services = new EnumMap<>(TaskType.class);
                    frame.set(new MainFrame(new ModelRegistry(), storage,
                            new ModelDownloader(HttpClient.newHttpClient(), storage, Runnable::run), services));
                } catch (Throwable t) {
                    failure.set(t);
                }
            });
            if (failure.get() != null) {
                AssertionError error = new AssertionError("MainFrame could not be constructed");
                error.initCause(failure.get());
                throw error;
            }
            return frame.get();
        } finally {
            System.setProperty("user.home", realHome);
        }
    }
}

package atri.palaash.jforge.ui.workspace;

import atri.palaash.jforge.canvas.CanvasDocument;
import atri.palaash.jforge.canvas.ImageLayer;
import atri.palaash.jforge.canvas.MaskLayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CanvasPanelTest {

    @Test void addImageLayerAndUndoRedo(@TempDir Path tmp) throws Exception {
        Path png = makePng(tmp.resolve("layer.png"), 40, 30);
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(100, 100));

        panel.addImageLayer(png);

        assertEquals(1, panel.getDocument().layerCount());
        ImageLayer layer = (ImageLayer) panel.getSelectedLayer().orElseThrow();
        assertEquals(40, layer.width());
        assertEquals(30, layer.height());

        assertTrue(panel.undo());
        assertEquals(0, panel.getDocument().layerCount());
        assertTrue(panel.redo());
        assertEquals(1, panel.getDocument().layerCount());
    }

    @Test void removeAndVisibilityOperateOnSelection(@TempDir Path tmp) throws Exception {
        Path png = makePng(tmp.resolve("layer.png"), 10, 10);
        CanvasPanel panel = new CanvasPanel();
        panel.addImageLayer(png);
        ImageLayer layer = (ImageLayer) panel.getSelectedLayer().orElseThrow();

        panel.toggleSelectedVisibility();
        assertFalse(panel.getDocument().findById(layer.id()).orElseThrow().visible());
        panel.toggleSelectedVisibility();
        assertTrue(panel.getDocument().findById(layer.id()).orElseThrow().visible());

        assertTrue(panel.removeSelected());
        assertEquals(0, panel.getDocument().layerCount());
        assertTrue(panel.getSelectedLayer().isEmpty());
    }

    @Test void savesAndReopensDocument(@TempDir Path tmp) throws Exception {
        Path png = makePng(tmp.resolve("layer.png"), 20, 20);
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(64, 48));
        panel.addImageLayer(png);
        Path file = tmp.resolve("scene.jforge");

        panel.saveDocument(file);
        assertTrue(Files.size(file) > 0);

        CanvasPanel reopened = new CanvasPanel();
        reopened.openDocument(file);
        assertEquals(64, reopened.getDocument().width());
        assertEquals(48, reopened.getDocument().height());
        assertEquals(1, reopened.getDocument().layerCount());
    }

    @Test void rejectsUnreadableImage(@TempDir Path tmp) throws Exception {
        Path bogus = tmp.resolve("not-an-image.png");
        Files.writeString(bogus, "nope");
        CanvasPanel panel = new CanvasPanel();
        assertThrows(java.io.IOException.class, () -> panel.addImageLayer(bogus));
    }

    @Test void paintsAndPersistsMaskLayer(@TempDir Path tmp) throws Exception {
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(80, 60));
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(tmp.resolve("masks"));          // keep the mask out of the real home

        MaskLayer mask = panel.ensureMaskLayer();
        assertEquals(1, panel.getDocument().layerCount());
        assertEquals(mask.id(), panel.getSelectedLayerId());

        panel.paintMaskAt(20, 20, 6);
        panel.finishMaskStroke();

        MaskLayer saved = (MaskLayer) panel.getDocument().findById(mask.id()).orElseThrow();
        assertFalse(saved.maskPath().isBlank());
        Path file = Path.of(saved.maskPath());
        assertEquals(tmp.resolve("masks"), file.getParent(), "the mask goes to the configured directory");
        assertTrue(Files.isRegularFile(file));
        BufferedImage pixels = ImageIO.read(file.toFile());
        assertEquals(80, pixels.getWidth());
        assertEquals(60, pixels.getHeight());
        assertTrue((pixels.getRGB(20, 20) >>> 24) > 0, "painted pixel should be opaque");
        assertEquals(0, pixels.getRGB(0, 0) >>> 24, "unpainted corner should stay transparent");
        Files.deleteIfExists(file);
    }

    // ── mask layers ───────────────────────────────────────────────────────────

    private static String maskPath(CanvasPanel panel, String layerId) {
        return ((MaskLayer) panel.getDocument().findById(layerId).orElseThrow()).maskPath();
    }

    private static int alpha(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) >>> 24;
    }

    private static BufferedImage pixels(Path file) throws IOException {
        return ImageIO.read(file.toFile());
    }

    @Test void twoMasksKeepTheirStrokesApart(@TempDir Path tmp) throws Exception {
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(80, 60));
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(tmp.resolve("masks"));
        MaskLayer first = panel.ensureMaskLayer();
        panel.paintMaskAt(10, 10, 4);
        panel.finishMaskStroke();
        MaskLayer second = new MaskLayer(80, 60);
        panel.getDocument().addLayer(second);

        panel.selectLayer(second.id());
        panel.paintMaskAt(50, 40, 4);
        panel.finishMaskStroke();

        Path firstFile = Path.of(maskPath(panel, first.id()));
        Path secondFile = Path.of(maskPath(panel, second.id()));
        assertNotEquals(firstFile, secondFile);
        assertTrue(alpha(pixels(firstFile), 10, 10) > 0, "the first mask keeps its stroke");
        assertEquals(0, alpha(pixels(firstFile), 50, 40), "the first mask did not get the second stroke");
        assertEquals(0, alpha(pixels(secondFile), 10, 10), "the second mask did not get the first mask's strokes");
        assertTrue(alpha(pixels(secondFile), 50, 40) > 0, "the second mask has its own stroke");
    }

    @Test void undoBringsBackTheStrokesBeforeTheLastOne(@TempDir Path tmp) throws Exception {
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(80, 60));
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(tmp.resolve("masks"));
        MaskLayer mask = panel.ensureMaskLayer();

        panel.paintMaskAt(10, 10, 4);
        panel.finishMaskStroke();
        String firstRevision = maskPath(panel, mask.id());
        panel.paintMaskAt(50, 40, 4);
        panel.finishMaskStroke();
        String secondRevision = maskPath(panel, mask.id());
        assertNotEquals(firstRevision, secondRevision, "a stroke is a new file, not an overwrite");

        assertTrue(panel.undo());
        assertEquals(firstRevision, maskPath(panel, mask.id()));
        assertTrue(alpha(panel.maskPixels(), 10, 10) > 0, "the first stroke is back");
        assertEquals(0, alpha(panel.maskPixels(), 50, 40), "the undone stroke left the working pixels");

        assertTrue(panel.redo());
        assertEquals(secondRevision, maskPath(panel, mask.id()));
        assertTrue(alpha(panel.maskPixels(), 50, 40) > 0, "the second stroke is back again");
        assertEquals(0, alpha(pixels(Path.of(firstRevision)), 50, 40),
                "the second stroke did not change the first revision's file");
    }

    @Test void aMaskIdFromAnOpenedDocumentCannotWriteOutsideTheMaskDirectory(@TempDir Path tmp) throws Exception {
        Path masks = tmp.resolve("masks");
        Path documentFile = tmp.resolve("opened.jforge");
        String hostileId = "../../outside/escape";
        CanvasDocument opened = new CanvasDocument(80, 60);
        opened.addLayer(new MaskLayer(hostileId, "Mask", 0, 0, 80, 60, 1f, true, "", 0f, 0));
        opened.saveTo(documentFile);

        CanvasPanel panel = new CanvasPanel();
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(masks);
        panel.openDocument(documentFile);
        panel.selectLayer(hostileId);
        panel.paintMaskAt(10, 10, 4);
        panel.finishMaskStroke();

        assertEquals(masks.toAbsolutePath().normalize(), Path.of(maskPath(panel, hostileId)).getParent(),
                "the mask went straight into the mask directory");
        assertFalse(Files.exists(tmp.resolve("outside")), "nothing was written through the layer id");
        try (var files = Files.walk(tmp)) {
            assertTrue(files.filter(p -> p.toString().endsWith(".png")).allMatch(p -> p.startsWith(masks)),
                    "every mask file is inside the mask directory");
        }
    }

    @Test void aMaskThatCannotBeStoredStopsTheDocumentSave(@TempDir Path tmp) throws Exception {
        Path blocker = tmp.resolve("not-a-directory");
        Files.writeString(blocker, "a file where the mask directory should be");
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(80, 60));
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(blocker.resolve("masks"));

        panel.paintMaskAt(10, 10, 4);
        panel.finishMaskStroke();
        assertTrue(panel.maskSaveError().isPresent(), "the failed store is reported");
        IOException error = assertThrows(IOException.class, () -> panel.saveDocument(tmp.resolve("doc.jforge")));
        assertTrue(error.getMessage().contains("could not be stored"), error.getMessage());
        assertFalse(Files.exists(tmp.resolve("doc.jforge")), "no document was saved over missing mask pixels");

        panel.setMaskDirectory(tmp.resolve("masks"));               // storage works again
        panel.saveDocument(tmp.resolve("doc.jforge"));
        assertTrue(Files.isRegularFile(tmp.resolve("doc.jforge")), "saving retries the store first");
        assertTrue(panel.maskSaveError().isEmpty());
        assertTrue(Files.isRegularFile(Path.of(maskPath(panel, panel.getSelectedLayerId()))));
    }

    @Test void everyStrokeShowsWhileItIsPainted(@TempDir Path tmp) throws Exception {
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(100, 100));
        panel.setSize(300, 300);
        panel.setTool(ToolRail.Tool.BRUSH);
        panel.setMaskDirectory(tmp.resolve("masks"));

        panel.paintMaskAt(20, 20, 6);                               // drawn at view (120, 120)
        assertTrue(isWhite(render(panel), 120, 120), "the first stroke shows before it is stored");
        panel.paintMaskAt(60, 60, 6);
        panel.finishMaskStroke();

        BufferedImage shown = render(panel);
        assertTrue(isWhite(shown, 120, 120), "the first stroke still shows");
        assertTrue(isWhite(shown, 160, 160), "the second stroke shows without reopening the document");
    }

    // ── dragging layers ───────────────────────────────────────────────────────

    private static void mouse(CanvasPanel panel, int id, int x, int y) {
        panel.dispatchEvent(new MouseEvent(panel, id, System.currentTimeMillis(),
                id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false,
                MouseEvent.BUTTON1));
    }

    private static int layerX(CanvasPanel panel, String layerId) {
        return panel.getDocument().findById(layerId).orElseThrow().x();
    }

    @Test void aDragFollowsThePointerFromWhereItStartedAndIsOneUndoStep(@TempDir Path tmp) throws Exception {
        CanvasPanel panel = new CanvasPanel(new CanvasDocument(200, 200));
        panel.setSize(600, 600);
        panel.setZoom(4.0);
        panel.addImageLayer(makePng(tmp.resolve("layer.png"), 50, 50));
        String layerId = panel.getSelectedLayerId();

        mouse(panel, MouseEvent.MOUSE_PRESSED, 20, 20);
        for (int x = 21; x <= 24; x++) {                             // four events, one view pixel each
            mouse(panel, MouseEvent.MOUSE_DRAGGED, x, 20);
        }
        assertEquals(1, layerX(panel, layerId), "at 400 % four view pixels are one document pixel");
        mouse(panel, MouseEvent.MOUSE_RELEASED, 24, 20);

        assertEquals(1, layerX(panel, layerId));
        assertTrue(panel.undo());
        assertEquals(0, layerX(panel, layerId), "one undo takes the layer back to where the drag started");
        assertTrue(panel.undo());                                    // undoing "add image layer"
        assertEquals(0, panel.getDocument().layerCount());
        assertFalse(panel.undo(), "the drag left a single history entry");
    }

    private static BufferedImage render(CanvasPanel panel) {
        BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        panel.paint(g);
        g.dispose();
        return image;
    }

    private static boolean isWhite(BufferedImage image, int x, int y) {
        Color c = new Color(image.getRGB(x, y), true);
        return c.getAlpha() > 200 && c.getRed() > 240 && c.getGreen() > 240 && c.getBlue() > 240;
    }

    private static Path makePng(Path file, int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(0x33, 0x66, 0xCC));
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(image, "png", file.toFile());
        return file;
    }
}

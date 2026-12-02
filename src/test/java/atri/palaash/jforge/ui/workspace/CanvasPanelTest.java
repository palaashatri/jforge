package atri.palaash.jforge.ui.workspace;

import atri.palaash.jforge.canvas.CanvasDocument;
import atri.palaash.jforge.canvas.ImageLayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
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

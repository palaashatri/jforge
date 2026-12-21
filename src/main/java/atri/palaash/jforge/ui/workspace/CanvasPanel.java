package atri.palaash.jforge.ui.workspace;

import atri.palaash.jforge.canvas.CanvasDocument;
import atri.palaash.jforge.canvas.GenerationLayer;
import atri.palaash.jforge.canvas.GroupLayer;
import atri.palaash.jforge.canvas.GuideLayer;
import atri.palaash.jforge.canvas.ImageLayer;
import atri.palaash.jforge.canvas.Layer;
import atri.palaash.jforge.canvas.MaskLayer;
import atri.palaash.jforge.canvas.ReferenceLayer;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Renders a {@link CanvasDocument} and supports pan, zoom, layer selection and
 * drag-to-move editing. The pane is a real editor surface: image layers are
 * drawn from disk, mask/generation/reference layers show tinted overlays, and
 * undo/redo/save/load operate on the document model.
 */
public class CanvasPanel extends JPanel {
    private CanvasDocument document;
    private String selectedLayerId;
    private double zoom = 1.0;
    private Point pan = new Point(0, 0);
    private Point dragStart;              // view position where a pan gesture started
    private Point layerDragStart;         // view position where the layer drag started
    private Point layerOrigin;            // the dragged layer's position when the drag started
    private boolean draggingLayer;
    private ToolRail.Tool tool = ToolRail.Tool.SELECT;
    /** Working pixels of the mask layer {@code maskLayerId}. */
    private BufferedImage maskImage;
    private String maskLayerId;
    /** The file the working pixels were loaded from or last stored to; "" when they were never stored. */
    private String maskBufferPath;
    /** True while the working pixels differ from what {@code maskBufferPath} holds. */
    private boolean maskDirty;
    /** Why strokes could not be stored, when they could not. A document save must not hide it. */
    private String maskSaveError;
    /** Where painted masks are stored; tests point this at a temporary directory. */
    private Path maskDirectory = Path.of(System.getProperty("user.home"), ".jforge", "canvas-masks");
    private final Map<String, Image> imageCache = new HashMap<>();

    public void setMaskDirectory(Path directory) {
        maskDirectory = directory;
    }

    public CanvasPanel() {
        this(new CanvasDocument(1024, 1024));
    }

    public CanvasPanel(CanvasDocument document) {
        this.document = document != null ? document : new CanvasDocument(1024, 1024);
        setLayout(new BorderLayout());
        setFocusable(true);

        JLabel hint = new JLabel("Canvas  ·  drag empty space to pan  ·  scroll to zoom  ·  drag a layer to move",
                SwingConstants.CENTER);
        hint.setEnabled(false);
        hint.setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));
        add(hint, BorderLayout.SOUTH);

        MouseAdapter handler = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                dragStart = e.getPoint();
                if (tool == ToolRail.Tool.BRUSH) {
                    Point docPoint = toDocumentPoint(e.getPoint());
                    if (docPoint != null) {
                        paintMaskAt(docPoint.x, docPoint.y, 24);
                    }
                    return;
                }
                Optional<Layer> hit = layerAt(e.getPoint());
                if (hit.isPresent()) {
                    selectedLayerId = hit.get().id();
                    layerDragStart = e.getPoint();
                    layerOrigin = new Point(hit.get().x(), hit.get().y());
                    draggingLayer = true;
                    document.beginDrag();
                } else {
                    selectedLayerId = null;
                    draggingLayer = false;
                }
                repaint();
            }

            @Override public void mouseDragged(MouseEvent e) {
                if (tool == ToolRail.Tool.BRUSH) {
                    Point docPoint = toDocumentPoint(e.getPoint());
                    if (docPoint != null) {
                        paintMaskAt(docPoint.x, docPoint.y, 24);
                    }
                    return;
                }
                if (draggingLayer && selectedLayerId != null && layerDragStart != null && layerOrigin != null) {
                    // From where the gesture started: adding up per-event deltas
                    // loses every movement smaller than a document pixel.
                    int dx = (int) Math.round((e.getX() - layerDragStart.x) / zoom);
                    int dy = (int) Math.round((e.getY() - layerDragStart.y) / zoom);
                    document.previewLayerPosition(selectedLayerId,
                            Math.max(0, layerOrigin.x + dx), Math.max(0, layerOrigin.y + dy));
                } else if (dragStart != null) {
                    pan.translate(e.getX() - dragStart.x, e.getY() - dragStart.y);
                    dragStart = e.getPoint();
                }
                repaint();
            }

            @Override public void mouseReleased(MouseEvent e) {
                if (tool == ToolRail.Tool.BRUSH) {
                    finishMaskStroke();
                }
                if (draggingLayer) {
                    document.endDrag();               // one history entry for the whole gesture
                }
                dragStart = null;
                layerDragStart = null;
                layerOrigin = null;
                draggingLayer = false;
            }

            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                double factor = e.getPreciseWheelRotation() < 0 ? 1.1 : 0.9;
                zoom = Math.max(0.1, Math.min(8.0, zoom * factor));
                repaint();
            }
        };
        addMouseListener(handler);
        addMouseMotionListener(handler);
        addMouseWheelListener(handler);
    }

    /** The canvas actions, added to the row the tools are on. */
    public void addActionsTo(JToolBar bar) {
        bar.add(button("Add Image…", this::chooseImageLayer));
        bar.add(button("Open…", this::openDocument));
        bar.add(button("Save…", this::saveDocument));
        bar.addSeparator();
        bar.add(button("Undo", this::undo));
        bar.add(button("Redo", this::redo));
        bar.add(button("Delete", this::removeSelected));
        bar.add(Box.createHorizontalGlue());
        bar.add(button("Fit", this::fitToView));
    }

    private JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    private static boolean isDark() {
        Color bg = UIManager.getColor("Panel.background");
        return bg == null || (0.2126 * bg.getRed() + 0.7152 * bg.getGreen() + 0.0722 * bg.getBlue()) < 128;
    }

    private static Color muted() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : Color.GRAY;
    }

    private static Color accent() {
        Color c = UIManager.getColor("Component.accentColor");
        return c != null ? c : new Color(0x3A6BC5);
    }

    public CanvasDocument getDocument() { return document; }

    public void setTool(ToolRail.Tool tool) {
        this.tool = tool != null ? tool : ToolRail.Tool.SELECT;
        setCursor(Cursor.getPredefinedCursor(tool == ToolRail.Tool.BRUSH
                ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
    }

    public ToolRail.Tool getTool() { return tool; }

    /**
     * The mask layer the brush paints on: the mask that is selected, else the
     * one painted on before, else a new full-document layer.
     */
    public MaskLayer ensureMaskLayer() {
        MaskLayer target = null;
        Optional<Layer> selected = getSelectedLayer();
        if (selected.isPresent() && selected.get() instanceof MaskLayer chosen) {
            target = chosen;
        } else if (maskLayerId != null
                && document.findById(maskLayerId).orElse(null) instanceof MaskLayer previous) {
            target = previous;
        }
        if (target != null) {
            useMaskPixels(target);
            selectedLayerId = target.id();
            return target;
        }
        MaskLayer mask = new MaskLayer(document.width(), document.height());
        document.addLayer(mask);
        selectedLayerId = mask.id();
        maskLayerId = mask.id();
        maskBufferPath = "";
        maskDirty = false;
        maskSaveError = null;
        maskImage = new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
        return mask;
    }

    /**
     * Makes the working pixels hold this mask's content. The buffer is kept
     * only when it already belongs to this layer and this file: reusing it
     * across masks would write one mask's strokes into the other.
     */
    private void useMaskPixels(MaskLayer mask) {
        if (mask.id().equals(maskLayerId) && maskImage != null
                && Objects.equals(mask.maskPath(), maskBufferPath)) {
            return;
        }
        maskLayerId = mask.id();
        maskDirty = false;
        maskSaveError = null;
        maskBufferPath = mask.maskPath();
        maskImage = blankMask();
        if (!maskBufferPath.isBlank()) {
            try {
                BufferedImage loaded = ImageIO.read(Path.of(maskBufferPath).toFile());
                if (loaded != null) maskImage = loaded;
            } catch (IOException | RuntimeException ignored) {
                // Unreadable file: start from an empty mask rather than failing the stroke.
            }
        }
    }

    private BufferedImage blankMask() {
        return new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
    }

    /** Paint a white brush dab at document coordinates, creating a mask if needed. */
    public MaskLayer paintMaskAt(int docX, int docY, int radius) {
        MaskLayer mask = ensureMaskLayer();
        int x = Math.max(0, Math.min(document.width(), docX));
        int y = Math.max(0, Math.min(document.height(), docY));
        Graphics2D g = maskImage.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillOval(x - radius, y - radius, radius * 2, radius * 2);
        g.dispose();
        selectedLayerId = mask.id();
        maskDirty = true;
        repaint();
        return mask;
    }

    /**
     * Stores the strokes of the finished gesture. Every call writes a new
     * file, so an earlier save of the document keeps the pixels it refers to
     * and undo gets the previous strokes back.
     */
    public void finishMaskStroke() {
        if (maskImage == null || maskLayerId == null || !maskDirty) return;
        storeMask();
        repaint();
    }

    private void storeMask() {
        Path file = newMaskFile(maskLayerId);
        try {
            Files.createDirectories(file.getParent());
            ImageIO.write(maskImage, "png", file.toFile());
        } catch (IOException | RuntimeException e) {
            // Painting goes on, but a later document save must not look successful.
            maskSaveError = "Mask strokes could not be stored in " + file.getParent() + ": " + e;
            return;
        }
        maskSaveError = null;
        maskDirty = false;
        maskBufferPath = file.toString();
        document.findById(maskLayerId).ifPresent(layer -> {
            if (layer instanceof MaskLayer old && !file.toString().equals(old.maskPath())) {
                document.replaceLayer(new MaskLayer(old.id(), old.name(), old.x(), old.y(),
                        old.width(), old.height(), old.opacity(), old.visible(), file.toString(),
                        old.feather(), old.grow()));
            }
        });
    }

    /**
     * A fresh file straight inside the mask directory. The layer id is read
     * from documents and can be anything, including a path: it only ever
     * contributes plain file-name characters.
     */
    private Path newMaskFile(String layerId) {
        String safe = layerId.replaceAll("[^A-Za-z0-9_-]", "_").replaceAll("^_+", "");
        if (safe.isEmpty()) safe = "mask";
        return maskDirectory.toAbsolutePath().normalize().resolve(safe + "-" + UUID.randomUUID() + ".png");
    }

    /** Why strokes could not be stored, when they could not. */
    public Optional<String> maskSaveError() {
        return Optional.ofNullable(maskSaveError);
    }

    /**
     * Aligns the working pixels with the mask layer's current record, after
     * undo, redo, open or a layer removal moved the document to another state.
     */
    private void realignMask() {
        if (maskLayerId == null) return;
        if (document.findById(maskLayerId).orElse(null) instanceof MaskLayer mask) {
            useMaskPixels(mask);
        } else {
            maskLayerId = null;
            maskBufferPath = null;
            maskImage = null;
            maskDirty = false;
            maskSaveError = null;
        }
    }

    private Point toDocumentPoint(Point point) {
        Rectangle doc = documentRect();
        if (!doc.contains(point)) return null;
        return new Point((int) ((point.x - doc.x) / zoom), (int) ((point.y - doc.y) / zoom));
    }

    public void setDocument(CanvasDocument document) {
        this.document = document != null ? document : new CanvasDocument(1024, 1024);
        this.selectedLayerId = null;
        this.maskImage = null;
        this.maskLayerId = null;
        this.maskBufferPath = null;
        this.maskDirty = false;
        this.maskSaveError = null;
        this.imageCache.clear();
        repaint();
    }

    public String getSelectedLayerId() { return selectedLayerId; }

    /** Selects a layer, the way a click on it does. */
    public void selectLayer(String id) {
        selectedLayerId = document.findById(id).map(Layer::id).orElse(null);
        repaint();
    }

    /** The pixels the brush is painting on, for the mask layer that has the brush. */
    BufferedImage maskPixels() { return maskImage; }

    public Optional<Layer> getSelectedLayer() {
        return selectedLayerId == null ? Optional.empty() : document.findById(selectedLayerId);
    }

    public void addImageLayer(Path imagePath) throws IOException {
        BufferedImage image = ImageIO.read(imagePath.toFile());
        if (image == null) {
            throw new IOException("Not a readable image: " + imagePath);
        }
        ImageLayer layer = new ImageLayer(imagePath.toString(), image.getWidth(), image.getHeight());
        document.addLayer(layer);
        selectedLayerId = layer.id();
        imageCache.put(layer.id(), image);
        repaint();
    }

    public boolean undo() {
        boolean changed = document.undo();
        if (changed) refreshAfterHistoryMove();
        return changed;
    }

    public boolean redo() {
        boolean changed = document.redo();
        if (changed) refreshAfterHistoryMove();
        return changed;
    }

    /** Layers can point at other files after undo or redo: drop what was loaded and realign the mask. */
    private void refreshAfterHistoryMove() {
        imageCache.clear();
        realignMask();
        repaint();
    }

    public boolean removeSelected() {
        if (selectedLayerId == null) return false;
        boolean removed = document.removeLayer(selectedLayerId);
        if (removed) {
            imageCache.remove(selectedLayerId);
            selectedLayerId = null;
            realignMask();
            repaint();
        }
        return removed;
    }

    public void toggleSelectedVisibility() {
        getSelectedLayer().ifPresent(layer -> {
            document.setLayerVisible(layer.id(), !layer.visible());
            repaint();
        });
    }

    /**
     * Saves the document. Strokes that are not stored yet are stored first,
     * and when that fails the save fails: a document must not be written
     * while it refers to mask pixels that only exist in memory.
     */
    public void saveDocument(Path file) throws IOException {
        if (maskImage != null && maskLayerId != null && (maskDirty || maskSaveError != null)) {
            storeMask();
        }
        if (maskSaveError != null) {
            throw new IOException(maskSaveError);
        }
        document.saveTo(file);
    }

    public void openDocument(Path file) throws IOException {
        setDocument(CanvasDocument.loadFrom(file));
    }

    public double getZoom() { return zoom; }
    public void setZoom(double z) { this.zoom = Math.max(0.1, Math.min(8.0, z)); repaint(); }
    public void fitToView() { zoom = 1.0; pan.setLocation(0, 0); repaint(); }

    private void chooseImageLayer() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Add image layer");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                addImageLayer(chooser.getSelectedFile().toPath());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not add image: " + ex.getMessage(),
                        "Add Image", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void saveDocument() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save canvas");
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path path = chooser.getSelectedFile().toPath();
            if (!path.toString().endsWith(".jforge")) path = Path.of(path + ".jforge");
            try {
                saveDocument(path);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage(),
                        "Save Canvas", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void openDocument() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open canvas");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                openDocument(chooser.getSelectedFile().toPath());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not open: " + ex.getMessage(),
                        "Open Canvas", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private Rectangle documentRect() {
        int w = getWidth(), h = getHeight();
        int cw = (int) (document.width() * zoom);
        int ch = (int) (document.height() * zoom);
        return new Rectangle(w / 2 - cw / 2 + pan.x, h / 2 - ch / 2 + pan.y, cw, ch);
    }

    private Optional<Layer> layerAt(Point point) {
        Rectangle doc = documentRect();
        if (!doc.contains(point)) return Optional.empty();
        double lx = (point.x - doc.x) / zoom;
        double ly = (point.y - doc.y) / zoom;
        for (int i = document.layers().size() - 1; i >= 0; i--) {
            Layer layer = document.layers().get(i);
            if (layer.visible() && lx >= layer.x() && ly >= layer.y()
                    && lx <= layer.x() + layer.width() && ly <= layer.y() + layer.height()) {
                return Optional.of(layer);
            }
        }
        return Optional.empty();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        int w = getWidth(), h = getHeight();
        int checker = 12;
        Color c1 = isDark() ? new Color(0x18181B) : new Color(0xEDEDF0);
        Color c2 = isDark() ? new Color(0x1E1E22) : new Color(0xF5F5F7);
        for (int y = 0; y < h; y += checker) {
            for (int x = 0; x < w; x += checker) {
                g2.setColor(((x / checker + y / checker) % 2 == 0) ? c1 : c2);
                g2.fillRect(x, y, checker, checker);
            }
        }

        Rectangle doc = documentRect();
        g2.setColor(UIManager.getColor("TextField.background"));
        g2.fillRect(doc.x, doc.y, doc.width, doc.height);

        Composite originalComposite = g2.getComposite();
        for (Layer layer : document.layers()) {
            if (!layer.visible()) continue;
            int lx = doc.x + (int) Math.round(layer.x() * zoom);
            int ly = doc.y + (int) Math.round(layer.y() * zoom);
            int lw = Math.max(1, (int) Math.round(layer.width() * zoom));
            int lh = Math.max(1, (int) Math.round(layer.height() * zoom));
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                    Math.max(0f, Math.min(1f, layer.opacity()))));
            drawLayer(g2, layer, lx, ly, lw, lh);
            g2.setComposite(originalComposite);
            if (layer.id().equals(selectedLayerId)) {
                g2.setColor(accent());
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(lx, ly, lw, lh);
                g2.setStroke(new BasicStroke(1f));
            }
        }

        g2.setColor(new Color(128, 128, 128, 120));
        g2.drawRect(doc.x, doc.y, doc.width, doc.height);

        g2.setColor(muted());
        g2.setFont(g2.getFont().deriveFont(11f));
        String label = String.format("%.0f%%  ·  %d layers", zoom * 100, document.layerCount());
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(label, 10, getHeight() - 22);
        g2.dispose();
    }

    private void drawLayer(Graphics2D g2, Layer layer, int lx, int ly, int lw, int lh) {
        if (layer instanceof ImageLayer imageLayer) {
            Image image = imageCache.get(layer.id());
            if (image == null && imageLayer.imagePath() != null && !imageLayer.imagePath().isBlank()) {
                try {
                    image = ImageIO.read(Path.of(imageLayer.imagePath()).toFile());
                } catch (IOException | RuntimeException ignored) {
                    image = null;
                }
                if (image != null) imageCache.put(layer.id(), image);
            }
            if (image != null) {
                g2.drawImage(image, lx, ly, lw, lh, null);
            } else {
                drawPlaceholder(g2, lx, ly, lw, lh, muted(), "missing image");
            }
            return;
        }
        if (layer instanceof MaskLayer mask) {
            if (mask.id().equals(maskLayerId) && maskImage != null) {
                // The working pixels, not a cached copy: every stroke shows as it is painted.
                g2.drawImage(maskImage, lx, ly, lw, lh, null);
                return;
            }
            if (!mask.maskPath().isBlank()) {
                String key = mask.id() + "|" + mask.maskPath();     // a new revision file is a new image
                Image maskImg = imageCache.get(key);
                if (maskImg == null) {
                    try {
                        maskImg = ImageIO.read(Path.of(mask.maskPath()).toFile());
                    } catch (IOException | RuntimeException ignored) {
                        maskImg = null;
                    }
                    if (maskImg != null) imageCache.put(key, maskImg);
                }
                if (maskImg != null) {
                    g2.drawImage(maskImg, lx, ly, lw, lh, null);
                    return;
                }
            }
            g2.setColor(new Color(0xEF4444));
            g2.fillRect(lx, ly, lw, lh);
            drawOutline(g2, lx, ly, lw, lh, new Color(0xF87171));
            return;
        }
        if (layer instanceof GenerationLayer) {
            g2.setColor(new Color(0x6366F1));
            g2.fillRect(lx, ly, lw, lh);
            drawPlaceholder(g2, lx, ly, lw, lh, Color.WHITE, "generation");
            return;
        }
        if (layer instanceof ReferenceLayer) {
            g2.setColor(new Color(0x0EA5E9));
            g2.fillRect(lx, ly, lw, lh);
            drawPlaceholder(g2, lx, ly, lw, lh, Color.WHITE, "reference");
            return;
        }
        if (layer instanceof GuideLayer) {
            g2.setColor(new Color(0x22C55E));
            g2.drawRect(lx, ly, lw, lh);
            g2.drawLine(lx, ly, lx + lw, ly + lh);
            g2.drawLine(lx + lw, ly, lx, ly + lh);
            return;
        }
        if (layer instanceof GroupLayer) {
            drawOutline(g2, lx, ly, lw, lh, muted());
            return;
        }
        drawPlaceholder(g2, lx, ly, lw, lh, muted(), layer.name());
    }

    private void drawPlaceholder(Graphics2D g2, int lx, int ly, int lw, int lh, Color color, String text) {
        g2.setColor(color);
        g2.setFont(g2.getFont().deriveFont(11f));
        FontMetrics fm = g2.getFontMetrics();
        int tx = lx + Math.max(4, (lw - fm.stringWidth(text)) / 2);
        int ty = ly + Math.max(fm.getAscent(), lh / 2);
        g2.drawString(text, tx, ty);
    }

    private void drawOutline(Graphics2D g2, int lx, int ly, int lw, int lh, Color color) {
        g2.setColor(color);
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                10f, new float[]{6f, 4f}, 0f));
        g2.drawRect(lx, ly, lw, lh);
        g2.setStroke(new BasicStroke(1f));
    }
}

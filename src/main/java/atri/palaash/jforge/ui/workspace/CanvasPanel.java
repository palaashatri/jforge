package atri.palaash.jforge.ui.workspace;

import atri.palaash.jforge.canvas.CanvasDocument;
import atri.palaash.jforge.canvas.GenerationLayer;
import atri.palaash.jforge.canvas.GroupLayer;
import atri.palaash.jforge.canvas.GuideLayer;
import atri.palaash.jforge.canvas.ImageLayer;
import atri.palaash.jforge.canvas.Layer;
import atri.palaash.jforge.canvas.MaskLayer;
import atri.palaash.jforge.canvas.ReferenceLayer;
import atri.palaash.jforge.ui.design.DesignTokens;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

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
    private Point dragStart;
    private Point layerDragStart;
    private boolean draggingLayer;
    private ToolRail.Tool tool = ToolRail.Tool.SELECT;
    private BufferedImage maskImage;
    private String maskLayerId;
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
        setBackground(DesignTokens.bgCanvas());
        setLayout(new BorderLayout());
        setFocusable(true);
        add(buildToolbar(), BorderLayout.NORTH);

        JLabel hint = new JLabel("Canvas  ·  drag empty space to pan  ·  scroll to zoom  ·  drag a layer to move",
                SwingConstants.CENTER);
        hint.setFont(DesignTokens.fontCaption());
        hint.setForeground(DesignTokens.fgSubtle());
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
                    draggingLayer = true;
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
                if (draggingLayer && selectedLayerId != null && layerDragStart != null) {
                    int dx = (int) Math.round((e.getX() - layerDragStart.x) / zoom);
                    int dy = (int) Math.round((e.getY() - layerDragStart.y) / zoom);
                    document.findById(selectedLayerId).ifPresent(layer -> {
                        int nx = Math.max(0, layer.x() + dx);
                        int ny = Math.max(0, layer.y() + dy);
                        document.moveLayer(selectedLayerId, nx, ny);
                    });
                    layerDragStart = e.getPoint();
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
                dragStart = null;
                layerDragStart = null;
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

    private JComponent buildToolbar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        bar.setOpaque(true);
        bar.setBackground(DesignTokens.bgSurface());
        bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, DesignTokens.borderSeparator()));
        bar.add(button("Add Image…", this::chooseImageLayer));
        bar.add(button("Undo", this::undo));
        bar.add(button("Redo", this::redo));
        bar.add(button("Delete", this::removeSelected));
        bar.add(button("Save…", this::saveDocument));
        bar.add(button("Open…", this::openDocument));
        bar.add(button("Fit", this::fitToView));
        return bar;
    }

    private JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFont(DesignTokens.fontCaption());
        b.setFocusable(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    public CanvasDocument getDocument() { return document; }

    public void setTool(ToolRail.Tool tool) {
        this.tool = tool != null ? tool : ToolRail.Tool.SELECT;
        setCursor(Cursor.getPredefinedCursor(tool == ToolRail.Tool.BRUSH
                ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
    }

    public ToolRail.Tool getTool() { return tool; }

    /** Create (or select) a full-document mask layer for brush painting. */
    public MaskLayer ensureMaskLayer() {
        Optional<Layer> selected = getSelectedLayer();
        if (selected.isPresent() && selected.get() instanceof MaskLayer mask) {
            maskLayerId = mask.id();
            if (maskImage == null) {
                loadMaskImage(mask);
            }
            return mask;
        }
        MaskLayer mask = new MaskLayer(document.width(), document.height());
        document.addLayer(mask);
        selectedLayerId = mask.id();
        maskLayerId = mask.id();
        maskImage = new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
        return mask;
    }

    /** Paint a white brush dab at document coordinates, creating a mask if needed. */
    public void paintMaskAt(int docX, int docY, int radius) {
        MaskLayer mask = ensureMaskLayer();
        int x = Math.max(0, Math.min(document.width(), docX));
        int y = Math.max(0, Math.min(document.height(), docY));
        Graphics2D g = maskImage.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillOval(x - radius, y - radius, radius * 2, radius * 2);
        g.dispose();
        selectedLayerId = mask.id();
        repaint();
    }

    /** Persist the painted mask and store its path in the document layer. */
    public void finishMaskStroke() {
        if (maskImage == null || maskLayerId == null) return;
        try {
            Path dir = maskDirectory;
            java.nio.file.Files.createDirectories(dir);
            Path file = dir.resolve(maskLayerId + ".png");
            ImageIO.write(maskImage, "png", file.toFile());
            document.findById(maskLayerId).ifPresent(layer -> {
                if (layer instanceof MaskLayer old) {
                    document.replaceLayer(new MaskLayer(old.id(), old.name(), old.x(), old.y(),
                            old.width(), old.height(), old.opacity(), old.visible(), file.toString(),
                            old.feather(), old.grow()));
                }
            });
            repaint();
        } catch (IOException ignored) {
            // A failed mask save must not break painting in the current session.
        }
    }

    private void loadMaskImage(MaskLayer mask) {
        if (mask.maskPath() == null || mask.maskPath().isBlank()) {
            if (maskImage == null || maskImage.getWidth() != document.width()
                    || maskImage.getHeight() != document.height()) {
                maskImage = new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
            }
            return;
        }
        try {
            BufferedImage loaded = ImageIO.read(Path.of(mask.maskPath()).toFile());
            maskImage = loaded != null ? loaded : new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
        } catch (IOException | RuntimeException ignored) {
            maskImage = new BufferedImage(document.width(), document.height(), BufferedImage.TYPE_INT_ARGB);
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
        this.imageCache.clear();
        repaint();
    }

    public String getSelectedLayerId() { return selectedLayerId; }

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
        if (changed) repaint();
        return changed;
    }

    public boolean redo() {
        boolean changed = document.redo();
        if (changed) repaint();
        return changed;
    }

    public boolean removeSelected() {
        if (selectedLayerId == null) return false;
        boolean removed = document.removeLayer(selectedLayerId);
        if (removed) {
            imageCache.remove(selectedLayerId);
            selectedLayerId = null;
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

    public void saveDocument(Path file) throws IOException {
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
        Color c1 = DesignTokens.isDark() ? new Color(0x18181B) : new Color(0xEDEDF0);
        Color c2 = DesignTokens.isDark() ? new Color(0x1E1E22) : new Color(0xF5F5F7);
        for (int y = 0; y < h; y += checker) {
            for (int x = 0; x < w; x += checker) {
                g2.setColor(((x / checker + y / checker) % 2 == 0) ? c1 : c2);
                g2.fillRect(x, y, checker, checker);
            }
        }

        Rectangle doc = documentRect();
        g2.setColor(DesignTokens.bgSurfaceRaised());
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
                g2.setColor(DesignTokens.accent());
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(lx, ly, lw, lh);
                g2.setStroke(new BasicStroke(1f));
            }
        }

        g2.setColor(DesignTokens.borderSeparator());
        g2.drawRect(doc.x, doc.y, doc.width, doc.height);

        g2.setColor(DesignTokens.fgSubtle());
        g2.setFont(DesignTokens.fontCaption());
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
                drawPlaceholder(g2, lx, ly, lw, lh, DesignTokens.fgMuted(), "missing image");
            }
            return;
        }
        if (layer instanceof MaskLayer) {
            MaskLayer mask = (MaskLayer) layer;
            if (mask.maskPath() != null && !mask.maskPath().isBlank()) {
                Image maskImg = imageCache.get(layer.id());
                if (maskImg == null) {
                    try {
                        maskImg = ImageIO.read(Path.of(mask.maskPath()).toFile());
                    } catch (IOException | RuntimeException ignored) {
                        maskImg = null;
                    }
                    if (maskImg != null) imageCache.put(layer.id(), maskImg);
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
            drawOutline(g2, lx, ly, lw, lh, DesignTokens.fgMuted());
            return;
        }
        drawPlaceholder(g2, lx, ly, lw, lh, DesignTokens.fgMuted(), layer.name());
    }

    private void drawPlaceholder(Graphics2D g2, int lx, int ly, int lw, int lh, Color color, String text) {
        g2.setColor(color);
        g2.setFont(DesignTokens.fontCaption());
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

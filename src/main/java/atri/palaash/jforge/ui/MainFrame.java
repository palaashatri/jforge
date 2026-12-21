package atri.palaash.jforge.ui;

import atri.palaash.jforge.inference.InferenceService;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.model.ModelRegistry;
import atri.palaash.jforge.model.TaskType;
import atri.palaash.jforge.storage.ModelDownloader;
import atri.palaash.jforge.storage.ModelStorage;
import atri.palaash.jforge.ui.console.DeveloperConsole;
import atri.palaash.jforge.ui.palette.CommandPalette;
import atri.palaash.jforge.ui.workspace.CanvasPanel;
import atri.palaash.jforge.ui.workspace.FilmstripPanel;
import atri.palaash.jforge.ui.workspace.GenerationStatusBar;
import atri.palaash.jforge.ui.workspace.ToolRail;
import atri.palaash.jforge.ui.workspace.WorkspaceShell;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.ListCellRenderer;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.ActionEvent;
import java.util.List;
import java.util.Map;

/**
 * Main application window — Apple Human Interface Guidelines–inspired layout.
 * <ul>
 *   <li>Left sidebar with grouped navigation (Imagine / Enhance) and Models at the bottom</li>
 *   <li>Card-layout content area</li>
 *   <li>Menu bar: View, Inference, Tools</li>
 * </ul>
 */
public class MainFrame extends JFrame {

    /* Card names */
    private static final String CARD_CANVAS   = "Canvas";
    private static final String CARD_GENERATE = "Imagine";
    private static final String CARD_UPSCALE  = "Enhance";
    private static final String CARD_MODELS   = "Models";

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentPanel = new JPanel(cardLayout);

    /* Lazy-created panels */
    private TextToImagePanel textToImagePanel;
    private ImageUpscalePanel imageUpscalePanel;
    private ModelManagerPanel modelManagerPanel;

    /* Workspace shell (M1) */
    private WorkspaceShell workspaceShell;
    private GenerationStatusBar generationStatusBar;
    private DeveloperConsole developerConsole;
    private boolean devConsoleVisible = false;

    /* Factory state for lazy construction */
    private final ModelRegistry registry;
    private final ModelStorage storage;
    private final ModelDownloader downloader;
    private final Map<TaskType, InferenceService> services;

    /* Navigation toolbar */
    private final Map<String, JToggleButton> navButtons = new java.util.LinkedHashMap<>();
    /** The card on screen; the canvas shortcuts only act while it is the canvas. */
    private String currentCard;

    /* GPU state (shared across panels via supplier) */
    private boolean gpuEnabled = true;
    private static final int FILMSTRIP_LIMIT = 30;

    /* Shared Runnable for navigating to Models panel */
    private final Runnable goToModels;

    /**
     * Constructs the main application window with a sidebar, card-based content
     * panel, menu bar, and status bar. Only the Text-to-Image panel is created
     * eagerly; other panels are lazily constructed on first navigation.
     *
     * @param registry  the model registry containing all known model descriptors
     * @param storage   the model storage backend for checking local availability
     * @param downloader handles downloading models from remote sources
     * @param services   map of task types to their inference services
     */
    public MainFrame(ModelRegistry registry,
                     ModelStorage storage,
                     ModelDownloader downloader,
                     Map<TaskType, InferenceService> services) {
        this.registry = registry;
        this.storage = storage;
        this.downloader = downloader;
        this.services = services;

        setTitle("JForge");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1060, 740);
        setMinimumSize(new Dimension(800, 540));
        setLocationRelativeTo(null);

        this.goToModels = () -> {
            if (workspaceShell != null) showCard(CARD_MODELS);
        };

        /* ── Create only the initially-visible panel ───────────── */
        textToImagePanel = createTextToImagePanel();

        /* ── Content cards (lazy: only TextToImage now) ───────── */
        contentPanel.add(textToImagePanel, CARD_GENERATE);
        contentPanel.add(new JPanel(), CARD_UPSCALE);
        contentPanel.add(new JPanel(), CARD_MODELS);

        /* ── Workspace shell ───────────────────────────────────────── */
        workspaceShell = new WorkspaceShell(tool -> {
            workspaceShell.getCanvas().setTool(tool);
            showStatus("Tool: " + tool);
        });
        workspaceShell.setCenterComponent(contentPanel);
        workspaceShell.setInspectorContent(textToImagePanel.settingsPanel());
        workspaceShell.getCanvas().setToolTipText("Canvas: drag to pan, wheel to zoom, double-click Fit");

        textToImagePanel.getHistoryPanel().load();
        List<HistoryEntry> past = textToImagePanel.getHistoryPanel().entries();
        for (int i = Math.min(past.size(), FILMSTRIP_LIMIT) - 1; i >= 0; i--) {
            addToFilmstrip(past.get(i));
        }
        textToImagePanel.getHistoryPanel().setOnEntryAdded(this::addToFilmstrip);

        generationStatusBar = new GenerationStatusBar();
        showStatus("Ready");

        /* Developer console (hidden, toggled via View menu) */
        developerConsole = new DeveloperConsole();
        developerConsole.setVisible(false);
        developerConsole.log("INFO", "JForge workspace initialized — EP: " + detectEpInfo());

        /* Show Imagine first. Selecting fires the listener above, which needs
         * the workspace shell, so this has to come after the shell exists. */
        JToolBar navigation = buildNavigation();
        showCard(CARD_GENERATE);

        /* ── Root assembly — workspace anatomy ────────────────────── */
        JPanel root = new JPanel(new BorderLayout());
        root.add(navigation, BorderLayout.NORTH);
        root.add(workspaceShell, BorderLayout.CENTER);
        JPanel southStack = new JPanel(new BorderLayout());
        southStack.add(generationStatusBar, BorderLayout.NORTH);
        southStack.add(developerConsole, BorderLayout.SOUTH);
        root.add(southStack, BorderLayout.SOUTH);
        setContentPane(root);

        CommandPalette.registerShortcut(getRootPane(), this::showCommandPalette);
        syncInspectorToCard(CARD_GENERATE);
        setSize(1180, 780);
        installCanvasShortcuts();

        /* ── Menu bar ────────────────────────────────────────────── */
        setJMenuBar(buildMenuBar());
    }

    /**
     * Creates and configures the Text-to-Image panel, wiring it to model storage,
     * the model manager navigation callback, and the GPU supplier.
     *
     * @return a fully wired TextToImagePanel
     */
    private TextToImagePanel createTextToImagePanel() {
        List<ModelDescriptor> t2iModels = registry.byTask(TaskType.TEXT_TO_IMAGE);
        TextToImagePanel panel = new TextToImagePanel(
                t2iModels, downloader, services.get(TaskType.TEXT_TO_IMAGE));
        panel.setModelStorage(storage);
        panel.setOpenModelManager(goToModels);
        panel.setGpuSupplier(() -> gpuEnabled);
        panel.updateModels(t2iModels);
        return panel;
    }

    /**
     * Lazily creates and configures the Image Upscale panel, wiring it to
     * model storage, the model manager navigation callback, and the GPU supplier.
     *
     * @return a fully wired ImageUpscalePanel
     */
    private ImageUpscalePanel createImageUpscalePanel() {
        List<ModelDescriptor> upscaleModels = registry.byTask(TaskType.IMAGE_UPSCALE);
        ImageUpscalePanel panel = new ImageUpscalePanel(
                upscaleModels, downloader, services.get(TaskType.IMAGE_UPSCALE));
        panel.setModelStorage(storage);
        panel.setOpenModelManager(goToModels);
        panel.setGpuSupplier(() -> gpuEnabled);
        panel.updateModels(upscaleModels);
        return panel;
    }

    /**
     * Lazily creates and configures the Model Manager panel, registering a
     * callback that refreshes the model lists in the other panels when models
     * are added or removed.
     *
     * @return a fully wired ModelManagerPanel
     */
    private ModelManagerPanel createModelManagerPanel() {
        ModelManagerPanel panel = new ModelManagerPanel(registry, storage, downloader);
        panel.setOnModelsUpdated(() -> {
            if (textToImagePanel != null) {
                textToImagePanel.updateModels(
                        registry.byTask(TaskType.TEXT_TO_IMAGE));
            }
            if (imageUpscalePanel != null) {
                imageUpscalePanel.updateModels(
                        registry.byTask(TaskType.IMAGE_UPSCALE));
            }
        });
        return panel;
    }

    /**
     * Ensure a lazily-created panel exists and is installed in the card layout.
     */
    private Object getOrCreatePanel(String card) {
        return switch (card) {
            case CARD_CANVAS -> workspaceShell.getCanvas();
            case CARD_GENERATE -> textToImagePanel;
            case CARD_UPSCALE -> {
                if (imageUpscalePanel == null) {
                    imageUpscalePanel = createImageUpscalePanel();
                    contentPanel.add(imageUpscalePanel, CARD_UPSCALE);
                }
                yield imageUpscalePanel;
            }
            case CARD_MODELS -> {
                if (modelManagerPanel == null) {
                    modelManagerPanel = createModelManagerPanel();
                    contentPanel.add(modelManagerPanel, CARD_MODELS);
                }
                yield modelManagerPanel;
            }
            default -> throw new IllegalArgumentException("Unknown card: " + card);
        };
    }

    /* ================================================================== */
    /*  Menu bar                                                           */
    /* ================================================================== */

    /**
     * Builds the menu bar with View (dark mode, navigation), Inference (GPU toggle),
     * and Tools (save preset, open logs) menus.
     *
     * @return the configured JMenuBar
     */
    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

        JMenu file = new JMenu("File");
        file.setMnemonic(KeyEvent.VK_F);
        file.add(item("Save Current Preset", null, () -> textToImagePanel.saveCurrentPreset()));
        file.add(item("Open Logs Folder", null, () -> textToImagePanel.openLogsFolder()));
        file.addSeparator();
        file.add(item("Exit", KeyStroke.getKeyStroke(KeyEvent.VK_Q, mask), this::dispose));
        bar.add(file);

        JMenu edit = new JMenu("Edit");
        edit.setMnemonic(KeyEvent.VK_E);
        edit.add(item("Undo Canvas Edit", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mask), () -> runCanvasShortcut(() -> canvas().undo())));
        edit.add(item("Redo Canvas Edit", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mask | KeyEvent.SHIFT_DOWN_MASK), () -> runCanvasShortcut(() -> canvas().redo())));
        edit.add(item("Delete Selected Layer", KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), () -> runCanvasShortcut(() -> canvas().removeSelected())));
        edit.add(item("Toggle Layer Visibility", KeyStroke.getKeyStroke(KeyEvent.VK_H, mask), () -> runCanvasShortcut(() -> canvas().toggleSelectedVisibility())));
        bar.add(edit);

        JMenu view = new JMenu("View");
        view.setMnemonic(KeyEvent.VK_V);
        view.add(item("Imagine", KeyStroke.getKeyStroke(KeyEvent.VK_1, mask), () -> showCard(CARD_GENERATE)));
        view.add(item("Enhance", KeyStroke.getKeyStroke(KeyEvent.VK_2, mask), () -> showCard(CARD_UPSCALE)));
        view.add(item("Canvas", KeyStroke.getKeyStroke(KeyEvent.VK_0, mask), () -> showCard(CARD_CANVAS)));
        view.addSeparator();
        JCheckBoxMenuItem darkModeItem = new JCheckBoxMenuItem("Dark Mode", NativeLookAndFeel.isDarkMode());
        darkModeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_D, mask | KeyEvent.SHIFT_DOWN_MASK));
        darkModeItem.addActionListener(e -> {
            NativeLookAndFeel.setDarkMode(darkModeItem.isSelected());
            repaintAll();
        });
        view.add(darkModeItem);
        JCheckBoxMenuItem devConsoleItem = new JCheckBoxMenuItem("Developer Console", devConsoleVisible);
        devConsoleItem.addActionListener(e -> toggleDeveloperConsole());
        view.add(devConsoleItem);
        view.addSeparator();
        view.add(item("Command Palette…", KeyStroke.getKeyStroke(KeyEvent.VK_K, mask), this::showCommandPalette));
        bar.add(view);

        JMenu models = new JMenu("Models");
        models.setMnemonic(KeyEvent.VK_M);
        models.add(item("Manage Models…", KeyStroke.getKeyStroke(KeyEvent.VK_M, mask), () -> showCard(CARD_MODELS)));
        models.addSeparator();
        JCheckBoxMenuItem gpuItem = new JCheckBoxMenuItem("Use GPU", gpuEnabled);
        gpuItem.addActionListener(e -> {
            gpuEnabled = gpuItem.isSelected();
            showStatus("Ready");
        });
        models.add(gpuItem);
        models.add(item("Diagnostics…", null, () -> javax.swing.JOptionPane.showMessageDialog(this,
                detectEpInfo().replace("  \u2502  ", "\n"), "Diagnostics",
                javax.swing.JOptionPane.INFORMATION_MESSAGE)));
        bar.add(models);
        return bar;
    }

    private static JMenuItem item(String text, KeyStroke accelerator, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(accelerator);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** One toolbar row: the four places the app can be, as toggles. */
    private JToolBar buildNavigation() {
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        ButtonGroup group = new ButtonGroup();
        for (String card : new String[]{CARD_GENERATE, CARD_UPSCALE, CARD_CANVAS, CARD_MODELS}) {
            JToggleButton button = new JToggleButton(card);
            button.setFocusable(false);
            button.addActionListener(e -> showCard(card));
            group.add(button);
            navButtons.put(card, button);
            if (CARD_CANVAS.equals(card)) {
                bar.addSeparator();
            }
            bar.add(button);
        }
        return bar;
    }

    /* ================================================================== */
    /*  Navigation helpers                                                 */
    /* ================================================================== */

    /** Shows the named card, creating its panel on first use, and updates the toolbar. */
    private void switchToCard(String card) {
        getOrCreatePanel(card);
        if (CARD_CANVAS.equals(card)) {
            workspaceShell.setCenterComponent(null);
        } else {
            workspaceShell.setCenterComponent(contentPanel);
            cardLayout.show(contentPanel, card);
        }
        navButtons.get(card).setSelected(true);
        currentCard = card;
        syncInspectorToCard(card);
    }

    /** The card on screen: Canvas, Imagine, Enhance or Models. */
    String currentCard() { return currentCard; }

    /** Shows a card the way the menu, the palette and the sidebar do. */
    void showCard(String card) {
        if (!navButtons.containsKey(card)) {
            throw new IllegalArgumentException("Unknown card: " + card);
        }
        switchToCard(card);
    }

    CanvasPanel canvas() { return workspaceShell.getCanvas(); }

    /** What the canvas shortcuts run: nothing unless the canvas is the card on screen. */
    void runCanvasShortcut(Runnable action) {
        if (CARD_CANVAS.equals(currentCard)) {
            action.run();
            workspaceShell.getCanvas().requestFocusInWindow();
        }
    }

    private void syncInspectorToCard(String card) {
        if (workspaceShell == null) return;
        // Settings belong to Imagine, drawing tools to Canvas.
        workspaceShell.getInspector().setInspectorTitle("Settings");
        workspaceShell.getInspector().setVisible(CARD_GENERATE.equals(card));
        workspaceShell.getToolRail().setVisible(CARD_CANVAS.equals(card));
        workspaceShell.getFilmstrip().setVisible(!CARD_MODELS.equals(card));
        if (developerConsole != null) developerConsole.log("INFO", "Navigated to " + card);
    }

    private void showStatus(String message) {
        if (generationStatusBar == null) return;
        String provider = atri.palaash.jforge.inference.GenericOnnxService.detectedProvider();
        generationStatusBar.setIdle(message + " \u2014 " + (gpuEnabled && !provider.isBlank() ? provider : "CPU"));
    }

    private void addToFilmstrip(HistoryEntry entry) {
        JButton thumb = new JButton();
        thumb.setPreferredSize(new Dimension(80, 72));
        thumb.setMargin(new java.awt.Insets(2, 2, 2, 2));
        thumb.setToolTipText(entry.prompt() + " \u2014 " + entry.model() + " (" + entry.status() + ")");
        thumb.setText("OK".equals(entry.status()) ? "\u2026" : "Failed");
        thumb.addActionListener(e -> {
            showCard(CARD_GENERATE);
            syncInspectorToCard(CARD_GENERATE);
            textToImagePanel.restore(entry);
        });
        workspaceShell.getFilmstrip().addThumb(thumb);
        workspaceShell.getFilmstrip().setInfo(textToImagePanel.getHistoryPanel().entryCount() + " generations");
        if (!"OK".equals(entry.status()) || entry.outputPath() == null || entry.outputPath().isBlank()) return;
        // Reading and scaling a PNG does not belong on the event thread.
        Thread.ofVirtual().start(() -> {
            try {
                java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new java.io.File(entry.outputPath()));
                if (image == null) return;
                double scale = Math.min(76.0 / image.getWidth(), 68.0 / image.getHeight());
                java.awt.Image small = image.getScaledInstance(Math.max(1, (int) (image.getWidth() * scale)),
                        Math.max(1, (int) (image.getHeight() * scale)), java.awt.Image.SCALE_SMOOTH);
                javax.swing.SwingUtilities.invokeLater(() -> {
                    thumb.setText(null);
                    thumb.setIcon(new javax.swing.ImageIcon(small));
                });
            } catch (java.io.IOException unreadable) {
                // The file may have been deleted; the button keeps its placeholder.
            }
        });
    }

    private void showCommandPalette() {
        java.util.List<CommandPalette.Command> cmds = java.util.List.of(
                new CommandPalette.Command("view.canvas", "Go to Canvas", "Layered canvas editor", () -> showCard(CARD_CANVAS)),
                new CommandPalette.Command("view.imagine", "Go to Imagine", "Text-to-image generation", () -> showCard(CARD_GENERATE)),
                new CommandPalette.Command("view.enhance", "Go to Enhance", "Image upscaling", () -> showCard(CARD_UPSCALE)),
                new CommandPalette.Command("view.models", "Go to Models", "Model manager", () -> showCard(CARD_MODELS)),
                new CommandPalette.Command("view.toggleDark", "Toggle Dark Mode", "Switch theme", () -> { NativeLookAndFeel.toggleDarkMode(); repaintAll(); }),
                new CommandPalette.Command("view.devConsole", "Toggle Developer Console", "Show/hide logs", this::toggleDeveloperConsole),
                new CommandPalette.Command("canvas.fit", "Fit Canvas", "Reset zoom and pan", () -> workspaceShell.getCanvas().fitToView()),
                new CommandPalette.Command("canvas.zoomIn", "Zoom In", "Increase canvas zoom", () -> workspaceShell.getCanvas().setZoom(workspaceShell.getCanvas().getZoom()*1.2)),
                new CommandPalette.Command("canvas.zoomOut", "Zoom Out", "Decrease canvas zoom", () -> workspaceShell.getCanvas().setZoom(workspaceShell.getCanvas().getZoom()*0.8)),
                new CommandPalette.Command("canvas.undo", "Undo Canvas Edit", "Revert the last layer change", () -> workspaceShell.getCanvas().undo()),
                new CommandPalette.Command("canvas.redo", "Redo Canvas Edit", "Reapply the last undone change", () -> workspaceShell.getCanvas().redo()),
                new CommandPalette.Command("canvas.delete", "Delete Selected Layer", "Remove the selected layer", () -> workspaceShell.getCanvas().removeSelected()),
                new CommandPalette.Command("canvas.visibility", "Toggle Layer Visibility", "Show or hide the selected layer", () -> workspaceShell.getCanvas().toggleSelectedVisibility())
        );
        CommandPalette p = new CommandPalette(this, cmds, id -> {});
        p.setVisible(true);
    }

    private void toggleDeveloperConsole() {
        devConsoleVisible = !devConsoleVisible;
        developerConsole.setVisible(devConsoleVisible);
        revalidate(); repaint();
        developerConsole.log("INFO", devConsoleVisible ? "Developer console shown" : "Developer console hidden");
    }

    /** Undo/redo/delete/visibility shortcuts for the layered canvas. */
    private void installCanvasShortcuts() {
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        bindCanvasShortcut("canvas.undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mask),
                () -> workspaceShell.getCanvas().undo());
        bindCanvasShortcut("canvas.redo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mask | KeyEvent.SHIFT_DOWN_MASK),
                () -> workspaceShell.getCanvas().redo());
        bindCanvasShortcut("canvas.delete", KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0),
                () -> workspaceShell.getCanvas().removeSelected());
        bindCanvasShortcut("canvas.visibility", KeyStroke.getKeyStroke(KeyEvent.VK_H, mask),
                () -> workspaceShell.getCanvas().toggleSelectedVisibility());
    }

    private void bindCanvasShortcut(String key, KeyStroke stroke, Runnable action) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, key);
        getRootPane().getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                // WHEN_IN_FOCUSED_WINDOW is window-wide: without the guard these
                // would edit the canvas while another card is on screen.
                runCanvasShortcut(action);
            }
        });
    }

    /* ================================================================== */
    /*  L&F helpers                                                        */
    /* ================================================================== */

    /**
     * Refreshes the UI of all open windows after a look-and-feel change
     * (e.g. toggling dark mode).
     */
    private void repaintAll() {
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            javax.swing.SwingUtilities.updateComponentTreeUI(w);
        }
    }

    /* ================================================================== */
    /*  Status bar EP detection                                            */
    /* ================================================================== */

    /**
     * Detects the available execution provider (GPU/CPU) and builds a status
     * bar string showing the provider, CPU core count, heap size, and Java version.
     *
     * @return a formatted status string like "EP: CUDA | Cores: 8 | Heap: 4096 MB | Java 21"
     */
    private String detectEpInfo() {
        String detected = atri.palaash.jforge.inference.GenericOnnxService.detectedProvider();
        String ep = detected.isBlank() ? (gpuEnabled ? "GPU unavailable, CPU" : "CPU") : detected;
        int cores = Runtime.getRuntime().availableProcessors();
        long mem = Runtime.getRuntime().maxMemory() / (1024 * 1024);
        return "EP: " + ep + "  \u2502  Cores: " + cores + "  \u2502  Heap: " + mem
                + " MB  \u2502  Java " + Runtime.version();
    }
}

package atri.palaash.jforge.ui;

import atri.palaash.jforge.inference.InferenceRequest;
import atri.palaash.jforge.inference.InferenceResult;
import atri.palaash.jforge.inference.InferenceService;
import atri.palaash.jforge.model.Architecture;
import atri.palaash.jforge.model.ModelDescriptor;
import atri.palaash.jforge.storage.ModelDownloader;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import atri.palaash.jforge.storage.ModelStorage;

/**
 * Text → Image panel. Noob-friendly by default: just model + prompt + Generate.
 * Generation settings are exposed through {@link #settingsPanel()}, not behind
 * a disclosure triangle. All download/inference progress goes to the Log tab.
 * GPU preference is injected from the menu bar.
 */
public class TextToImagePanel extends JPanel {

    private final ModelDownloader modelDownloader;
    private final InferenceService inferenceService;
    private ModelStorage modelStorage;
    private Runnable openModelManager;

    /* Controls */
    private final JComboBox<ModelDescriptor> modelCombo;
    private final JTextArea promptField;
    private final JTextField negativePromptField;
    private final JSpinner seedSpinner;
    private final JComboBox<String> aspectRatioBox;
    private final JTextField widthField;
    private final JTextField heightField;
    private final JComboBox<String> stylePresetBox;
    private final JSpinner stepsSpinner;
    private final JSpinner guidanceSpinner;
    private final JPanel settingsPanel = new SettingsColumn();
    private final java.awt.CardLayout previewCards = new java.awt.CardLayout();
    private final JPanel previewHost = new JPanel(previewCards);

    /* Output */
    private final JLabel outputPreview;
    private final JLabel statusLabel;
    private final JButton runButton;
    private final JButton cancelButton;
    private final JButton saveButton;
    private final JProgressBar progressBar;

    /* Log / History / Library */
    private final JTextPane logArea;
    private final PromptLibraryPanel promptLibraryPanel;
    private final HistoryPanel historyPanel;
    public HistoryPanel getHistoryPanel() { return historyPanel; }

    /* State */
    private String lastArtifactPath = "";
    private boolean running;
    private BooleanSupplier gpuSupplier = () -> true;
    private AtomicBoolean cancellationFlag;
    private static final Pattern STEP_PATTERN = Pattern.compile("Denoising:\\s*(\\d+)/(\\d+)");

    /**
     * Constructs the text-to-image panel with all controls, listeners, and layout.
     *
     * @param models              list of available model descriptors to populate the model combo box
     * @param modelDownloader     handles downloading models from remote sources
     * @param inferenceService    handles running the ONNX inference pipeline
     */
    public TextToImagePanel(List<ModelDescriptor> models,
                            ModelDownloader modelDownloader,
                            InferenceService inferenceService) {
        super(new BorderLayout(0, 0));
        this.modelDownloader = modelDownloader;
        this.inferenceService = inferenceService;

        /* ---- init components ---- */
        modelCombo = new JComboBox<>(models.toArray(new ModelDescriptor[0]));
        modelCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value,
                                                           int index, boolean isSelected,
                                                           boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setText(value == null ? "" : ((ModelDescriptor) value).displayName());
                setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
                return this;
            }
        });

        promptField = new JTextArea(3, 40);
        promptField.setLineWrap(true);
        promptField.setWrapStyleWord(true);
        promptField.putClientProperty("JTextField.placeholderText",
                "Describe the image you want to create\u2026");

        negativePromptField = new JTextField();
        negativePromptField.putClientProperty("JTextField.placeholderText",
                "Things to avoid (optional)");
        guidanceSpinner = new JSpinner(new SpinnerNumberModel(7.5, 1.0, 20.0, 0.5));
        seedSpinner = new JSpinner(new SpinnerNumberModel(42, 0, Integer.MAX_VALUE, 1));
        aspectRatioBox = new JComboBox<>(new String[]{"1:1", "4:3", "16:9", "3:2", "Custom"});
        widthField = new JTextField("512");
        heightField = new JTextField("512");
        stylePresetBox = new JComboBox<>(PromptStyle.ALL.stream().map(PromptStyle::name).toArray(String[]::new));
        stepsSpinner = new JSpinner(new SpinnerNumberModel(20, 1, 50, 1));
        stepsSpinner.setToolTipText("Denoising steps. Reset to the model's usual count when you pick a model.");

        outputPreview = new JLabel("", JLabel.CENTER);
        outputPreview.setVerticalAlignment(JLabel.CENTER);

        statusLabel = new JLabel("Ready");
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 11f));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(6, 20, 8, 20));

        runButton = new JButton("Imagine");
        cancelButton = new JButton("Cancel");
        cancelButton.setEnabled(false);
        cancelButton.setToolTipText("Cancel the current generation");
        saveButton = new JButton("Save Output");
        saveButton.setEnabled(false);

        progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(0, 4));
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 4));

        logArea = new JTextPane();
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        promptLibraryPanel = new PromptLibraryPanel();
        historyPanel = new HistoryPanel();

        /* ---- listeners ---- */
        aspectRatioBox.addActionListener(e -> applyAspectRatio());
        runButton.addActionListener(e -> runInference());
        cancelButton.addActionListener(e -> cancelInference());
        saveButton.addActionListener(e -> saveOutput());
        promptLibraryPanel.setOnApply(this::applyPreset);
        modelCombo.addActionListener(e -> applyModelDefaults());

        /* ---- keyboard shortcuts ---- */
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuMask), "generate");
        getActionMap().put("generate", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (!running) { runInference(); }
            }
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask), "save");
        getActionMap().put("save", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { saveOutput(); }
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_PERIOD, menuMask), "cancel");
        getActionMap().put("cancel", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (running) { cancelInference(); }
            }
        });

        /* ---- tooltips ---- */
        modelCombo.setToolTipText("Choose an ONNX text-to-image model");
        promptField.setToolTipText("Describe the image you want to create");
        negativePromptField.setToolTipText("Concepts to exclude from the generated image");
        seedSpinner.setToolTipText("Random seed for reproducible results");
        aspectRatioBox.setToolTipText("Preset aspect ratios for output dimensions");
        widthField.setToolTipText("Output width in pixels (multiple of 8)");
        heightField.setToolTipText("Output height in pixels (multiple of 8)");
        stylePresetBox.setToolTipText("Adds style wording to the prompt");
        stepsSpinner.setToolTipText("Denoising steps. Reset to the model's usual count when you pick a model.");
        runButton.setToolTipText("Imagine (\u2318Enter)");
        saveButton.setToolTipText("Save output image (\u2318S)");

        if (models.isEmpty()) {
            statusLabel.setText("No models configured \u2014 open Models \u2192 Model Manager to get started.");
            runButton.setEnabled(false);
        }

        buildLayout();
    }

    /* ================================================================== */
    /*  Layout                                                             */
    /* ================================================================== */

    /**
     * Builds the full panel layout: model selector, prompt area, advanced settings,
     * action buttons, progress bar, and the tabbed output area (preview, history,
     * library, and log).
     */
    private void buildLayout() {
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(BorderFactory.createEmptyBorder(20, 24, 12, 24));

        /* Model selector */
        JPanel modelRow = new JPanel(new BorderLayout(10, 0));
        modelRow.add(tinyLabel("Model"), BorderLayout.NORTH);
        modelRow.add(modelCombo, BorderLayout.CENTER);
        cap(modelRow, 52);
        top.add(modelRow);
        top.add(Box.createVerticalStrut(12));

        /* Prompt */
        JPanel promptRow = new JPanel(new BorderLayout(0, 4));
        promptRow.add(tinyLabel("Prompt"), BorderLayout.NORTH);
        JScrollPane promptScroll = new JScrollPane(promptField);
        promptScroll.setBorder(BorderFactory.createEmptyBorder());
        promptRow.add(promptScroll, BorderLayout.CENTER);
        promptRow.setPreferredSize(new Dimension(0, 80));
        promptRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        top.add(promptRow);
        top.add(Box.createVerticalStrut(8));

        /* Actions */
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        saveButton.setPreferredSize(new Dimension(120, 32));
        cancelButton.setPreferredSize(new Dimension(90, 32));
        runButton.setPreferredSize(new Dimension(120, 32));
        buttons.add(saveButton);
        buttons.add(cancelButton);
        buttons.add(runButton);
        actionRow.add(buttons, BorderLayout.EAST);
        cap(actionRow, 40);
        top.add(actionRow);

        /* Progress bar */
        top.add(Box.createVerticalStrut(4));
        top.add(progressBar);

        /* Bottom: output area with tabs */
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(0, 24, 4, 24));

        javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
        JPanel previewCard = new JPanel(new BorderLayout(8, 8));
        previewCard.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        previewHost.add(new JScrollPane(outputPreview), "image");
        previewHost.add(emptyState(), "empty");
        previewCard.add(previewHost, BorderLayout.CENTER);
        tabs.addTab("Output", previewCard);
        tabs.addTab("History", historyPanel);
        tabs.addTab("Library", promptLibraryPanel);
        tabs.addTab("Log", new JScrollPane(logArea));
        tabs.addChangeListener(e -> {
            int idx = tabs.getSelectedIndex();
            if (idx == 1) historyPanel.load();
            if (idx == 2) promptLibraryPanel.load();
        });
        bottom.add(tabs, BorderLayout.CENTER);

        add(top, BorderLayout.NORTH);
        add(bottom, BorderLayout.CENTER);
        add(statusLabel, BorderLayout.SOUTH);
        buildSettingsPanel();
    }

    /** Every generation setting lives here, once; the main window shows it beside the output. */
    private void buildSettingsPanel() {
        settingsPanel.setLayout(new BoxLayout(settingsPanel, BoxLayout.Y_AXIS));
        JPanel size = new JPanel(new GridLayout(1, 2, 8, 0));
        size.add(labeled("Width", widthField));
        size.add(labeled("Height", heightField));
        for (JPanel row : new JPanel[]{
                labeled("Negative prompt", negativePromptField),
                labeled("Style", stylePresetBox),
                labeled("Steps", stepsSpinner),
                labeled("Guidance (CFG)", guidanceSpinner),
                labeled("Seed", seedSpinner),
                labeled("Aspect", aspectRatioBox),
                size}) {
            cap(row, 52);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            settingsPanel.add(row);
            settingsPanel.add(Box.createVerticalStrut(10));
        }
    }

    /** @return the generation settings, for the window's side column */
    public JComponent settingsPanel() {
        return settingsPanel;
    }

    /** Tracks the column's width so nothing is ever clipped sideways. */
    private static final class SettingsColumn extends JPanel implements javax.swing.Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return 12; }
        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return 100; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private JPanel emptyState() {
        JButton download = new JButton("Download a model\u2026");
        download.addActionListener(e -> {
            if (openModelManager != null) {
                openModelManager.run();
            }
        });
        JLabel text = new JLabel("No model yet. SD Turbo (2.5 GB) is the quickest to try.");
        JPanel panel = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.gridx = 0;
        c.insets = new java.awt.Insets(6, 6, 6, 6);
        panel.add(text, c);
        panel.add(download, c);
        return panel;
    }

    /** Set steps, guidance and size to what the chosen model expects. */
    private void applyModelDefaults() {
        ModelDescriptor model = (ModelDescriptor) modelCombo.getSelectedItem();
        if (model == null || modelStorage == null) {
            return;
        }
        Architecture architecture = Architecture.detect(model, modelStorage.modelPath(model));
        stepsSpinner.setModel(new SpinnerNumberModel(architecture.defaultSteps(),
                architecture.minSteps(), architecture.maxSteps(), 1));
        guidanceSpinner.setValue(architecture.defaultGuidance());
        guidanceSpinner.setEnabled(architecture.supportsGuidance());
        negativePromptField.setEnabled(architecture.supportsGuidance());
        negativePromptField.setToolTipText(architecture.supportsGuidance()
                ? "Concepts to exclude from the generated image"
                : architecture.label() + " does not use a negative prompt");
        aspectRatioBox.setSelectedItem("1:1");
        widthField.setText(String.valueOf(architecture.defaultSize()));
        heightField.setText(String.valueOf(architecture.defaultSize()));
    }

    /** Bring back a past generation: its image and the settings that made it. */
    public void restore(HistoryEntry entry) {
        for (int i = 0; i < modelCombo.getItemCount(); i++) {
            if (modelCombo.getItemAt(i).displayName().equals(entry.model())) {
                modelCombo.setSelectedIndex(i);
            }
        }
        promptField.setText(entry.prompt());
        negativePromptField.setText(entry.negativePrompt());
        stylePresetBox.setSelectedItem(entry.style());
        seedSpinner.setValue((int) Math.min(Integer.MAX_VALUE, entry.seed()));
        if (entry.steps() > 0) {
            stepsSpinner.setValue(entry.steps());
        }
        if (entry.guidance() > 0) {
            guidanceSpinner.setValue(entry.guidance());
        }
        String[] size = entry.size().split("\u00D7");
        if (size.length == 2) {
            widthField.setText(size[0]);
            heightField.setText(size[1]);
        }
        if (entry.outputPath() != null && !entry.outputPath().isBlank()
                && Files.exists(Path.of(entry.outputPath()))) {
            lastArtifactPath = entry.outputPath();
            saveButton.setEnabled(true);
            previewCards.show(previewHost, "image");
            renderPreview(lastArtifactPath);
        }
    }

    /* ================================================================== */
    /*  Inference                                                          */
    /* ================================================================== */

    /**
     * Starts the generation pipeline: validates input, downloads the model if needed,
     * runs ONNX inference, and displays the result in the preview area.
     */
    private void runInference() {
        ModelDescriptor selectedModel = (ModelDescriptor) modelCombo.getSelectedItem();
        if (selectedModel == null) {
            if (openModelManager != null) {
                statusLabel.setText("No models available. Opening Model Manager\u2026");
                openModelManager.run();
            } else {
                statusLabel.setText("No models downloaded. Open Model Manager (\u2318M) to download one.");
            }
            return;
        }
        String prompt = promptField.getText().trim();
        if (prompt.isEmpty()) {
            statusLabel.setText("Enter a prompt.");
            return;
        }

        setRunning(true, "Preparing\u2026");
        logArea.setText("");
        lastArtifactPath = "";
        saveButton.setEnabled(false);
        outputPreview.setIcon(null);
        outputPreview.setText("");
        cancellationFlag = new AtomicBoolean(false);

        CompletableFuture<?> downloadFuture;
        if (!modelDownloader.canDownload(selectedModel)) {
            Path localPath = modelStorage.modelPath(selectedModel);
            if (!Files.exists(localPath)) {
                setRunning(false, "Model not found locally.");
                appendLog("Model requires manual import. Open Models \u2192 Model Manager.");
                return;
            }
            downloadFuture = CompletableFuture.completedFuture(null);
        } else {
            downloadFuture = modelDownloader.downloadIfMissing(selectedModel,
                    progress -> SwingUtilities.invokeLater(() -> {
                        setRunning(true, "Downloading model\u2026");
                        if (progress.isStatusMessage()) {
                            appendLog(progress.statusMessage() + "\n");
                        } else {
                            appendLog("Download: " + progress.percent() + "% ("
                                    + formatBytes(progress.bytesRead()) + " / "
                                    + formatBytes(progress.totalBytes()) + ")\n");
                        }
                    }));
        }

        PromptStyle style = PromptStyle.named(String.valueOf(stylePresetBox.getSelectedItem()));
        String negative = negativePromptField.getText().trim();
        double guidance = ((Number) guidanceSpinner.getValue()).doubleValue();
        long seed = ((Number) seedSpinner.getValue()).longValue();
        int steps = ((Number) stepsSpinner.getValue()).intValue();
        int width = parseInt(widthField.getText(), 0);
        int height = parseInt(heightField.getText(), 0);
        String backend = gpuSupplier.getAsBoolean() ? "auto" : "cpu";

        downloadFuture.thenCompose(ignored -> {
            SwingUtilities.invokeLater(() -> setRunning(true, "Generating image\u2026"));
            return inferenceService.run(new InferenceRequest(
                    selectedModel,
                    style.prompt(prompt),
                    style.negativePrompt(negative),
                    guidance,
                    seed,
                    steps,
                    width,
                    height,
                    style.name(),
                    false,
                    "",
                    backend,
                    msg -> SwingUtilities.invokeLater(() -> {
                        setRunning(true, msg);
                        appendLog(msg);
                    }),
                    cancellationFlag
            ));
        }).whenComplete((result, error) -> SwingUtilities.invokeLater(() -> {
            if (error != null) {
                setRunning(false, "Failed");
                appendLog("Error: " + error.getMessage());
                return;
            }
            renderResult(result);
            addHistoryEntry(new HistoryEntry(
                    LocalDateTime.now(), selectedModel.displayName(), prompt, negative, seed, steps, guidance,
                    width + "\u00D7" + height, style.name(),
                    result.success() ? "OK" : "FAIL", result.artifactPath()), result);
            setRunning(false, result.success() ? "Done" : "Failed");
        }));
    }

    /**
     * Updates the UI to reflect a running or idle state.
     * When busy, the progress bar tracks denoising steps if the message contains
     * a "Denoising: current/total" pattern.
     *
     * @param busy    true to show progress state, false to restore idle state
     * @param message status text to display (e.g. "Preparing...", "Generating image...")
     */
    private void setRunning(boolean busy, String message) {
        running = busy;
        runButton.setEnabled(!busy);
        cancelButton.setEnabled(busy);
        runButton.setText(busy ? message : "Imagine");
        statusLabel.setText(message);
        progressBar.setVisible(busy);
        if (busy) {
            Matcher m = STEP_PATTERN.matcher(message);
            if (m.find()) {
                int current = Integer.parseInt(m.group(1));
                int total = Integer.parseInt(m.group(2));
                progressBar.setIndeterminate(false);
                progressBar.setMaximum(total);
                progressBar.setValue(current);
            }
        } else {
            progressBar.setIndeterminate(true);
        }
    }

    /**
     * Signals the inference thread to cancel by setting the cancellation flag.
     */
    private void cancelInference() {
        if (cancellationFlag != null) {
            cancellationFlag.set(true);
        }
        cancelButton.setEnabled(false);
        statusLabel.setText("Cancelling\u2026");
    }

    /**
     * Processes the inference result: logs details, enables the save button if
     * successful, and renders the preview thumbnail.
     *
     * @param result the outcome of the inference call
     */
    private void renderResult(InferenceResult result) {
        if (result.success()) {
            appendLog(result.details() + "\n" + result.output());
            if (result.artifactPath() != null && !result.artifactPath().isBlank()) {
                lastArtifactPath = result.artifactPath();
                saveButton.setEnabled(true);
                renderPreview(lastArtifactPath);
            }
        } else {
            appendLog(result.details());
        }
    }

    /**
     * Loads the generated image from disk and displays a scaled-down preview.
     *
     * @param path file path to the generated output image
     */
    private void renderPreview(String path) {
        try {
            Image image = ImageIO.read(Path.of(path).toFile());
            if (image == null) { return; }
            // Fit the whole picture in the visible preview.
            int maxW = previewHost.getWidth() > 40 ? previewHost.getWidth() - 8 : 512;
            int maxH = previewHost.getHeight() > 40 ? previewHost.getHeight() - 8 : 480;
            Image scaled = scaleToFit(image, maxW, maxH);
            outputPreview.setIcon(new ImageIcon(scaled));
            outputPreview.setText("");
        } catch (Exception ex) {
            appendLog("Preview error: " + ex.getMessage());
        }
    }

    /* ================================================================== */
    /*  Save output                                                        */
    /* ================================================================== */

    /**
     * Opens a file-save dialog to let the user export the last generated image
     * to a location of their choice. Defaults to PNG format.
     */
    private void saveOutput() {
        if (lastArtifactPath == null || lastArtifactPath.isBlank()) { return; }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save Generated Image");
        chooser.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        chooser.setSelectedFile(new File(Path.of(lastArtifactPath).getFileName().toString()));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Path target = chooser.getSelectedFile().toPath();
                if (!target.toString().toLowerCase().endsWith(".png")) {
                    target = target.resolveSibling(target.getFileName() + ".png");
                }
                Files.copy(Path.of(lastArtifactPath), target, StandardCopyOption.REPLACE_EXISTING);
                statusLabel.setText("Saved to " + target.getFileName());
            } catch (Exception ex) {
                statusLabel.setText("Save failed: " + ex.getMessage());
            }
        }
    }

    /* ================================================================== */
    /*  Presets & history                                                   */
    /* ================================================================== */

    /**
     * Applies a saved prompt preset by filling in the prompt, negative prompt,
     * and style fields.
     *
     * @param preset the preset to load
     */
    private void applyPreset(PromptPreset preset) {
        promptField.setText(preset.prompt());
        negativePromptField.setText(preset.negativePrompt());
        stylePresetBox.setSelectedItem(preset.style());
        statusLabel.setText("Preset loaded: " + preset.name());
    }

    /**
     * Saves the current prompt settings as a new preset in the prompt library.
     * The preset is auto-named with a timestamp suffix.
     */
    public void saveCurrentPreset() {
        String name = "Preset " + (System.currentTimeMillis() % 10000);
        PromptPreset preset = new PromptPreset(
                name, promptField.getText().trim(),
                negativePromptField.getText().trim(),
                "custom", String.valueOf(stylePresetBox.getSelectedItem()));
        promptLibraryPanel.addPreset(preset);
        statusLabel.setText("Preset saved: " + name);
    }

    private void addHistoryEntry(HistoryEntry entry, InferenceResult result) {
        historyPanel.addEntry(entry);
        writeLog(entry, result);
    }

    /**
     * Appends a single-line log entry to the persistent log file under
     * ~/.jforge-models/outputs/logs/jforge.log.
     *
     * @param entry  the history entry metadata
     * @param result the inference result details
     */
    private void writeLog(HistoryEntry entry, InferenceResult result) {
        try {
            Path logDir = atri.palaash.jforge.storage.ModelStorage.defaultRoot().resolve(java.nio.file.Path.of("outputs", "logs"));
            Files.createDirectories(logDir);
            Path logFile = logDir.resolve("jforge.log");
            String line = entry.timestamp() + " | " + entry.model() + " | "
                    + entry.prompt() + " | " + entry.status() + " | "
                    + result.details().replace("\n", " ") + "\n";
            Files.writeString(logFile, line, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (Exception ignored) { }
    }

    /**
     * Opens the logs directory (~/.jforge-models/outputs/logs) in the
     * desktop file manager.
     */
    public void openLogsFolder() {
        try {
            Path logDir = atri.palaash.jforge.storage.ModelStorage.defaultRoot().resolve(java.nio.file.Path.of("outputs", "logs"));
            Files.createDirectories(logDir);
            Desktop.getDesktop().open(logDir.toFile());
        } catch (Exception ex) {
            statusLabel.setText("Unable to open logs: " + ex.getMessage());
        }
    }

    /* ================================================================== */
    /*  GPU (injected from MainFrame menu)                                 */
    /* ================================================================== */

    /**
     * Injects a supplier that tells the panel whether GPU acceleration is
     * enabled. Called from the main menu bar's "Use GPU" toggle.
     *
     * @param supplier returns true if GPU should be used
     */
    public void setGpuSupplier(BooleanSupplier supplier) {
        this.gpuSupplier = supplier;
    }

    /**
     * Sets the model storage backend, used to filter the model combo to
     * only show locally available models.
     *
     * @param storage the model storage instance
     */
    public void setModelStorage(ModelStorage storage) {
        this.modelStorage = storage;
    }

    /**
     * Registers a callback that opens the Model Manager panel. Invoked when
     * the user tries to generate but no models are available.
     *
     * @param callback the runnable to switch to the Model Manager card
     */
    public void setOpenModelManager(Runnable callback) {
        this.openModelManager = callback;
    }

    /* ================================================================== */
    /*  Model updates                                                      */
    /* ================================================================== */

    /**
     * Replaces the model combo box contents with a new list of descriptors.
     * Only models that are locally available (according to modelStorage) are shown.
     *
     * @param models the complete list of model descriptors for this task type
     */
    public void updateModels(List<ModelDescriptor> models) {
        List<ModelDescriptor> available = models;
        if (modelStorage != null) {
            available = models.stream()
                    .filter(m -> modelStorage.isAvailable(m))
                    .collect(java.util.stream.Collectors.toList());
        }
        modelCombo.removeAllItems();
        for (ModelDescriptor m : available) { modelCombo.addItem(m); }
        previewCards.show(previewHost, available.isEmpty() ? "empty" : "image");
        if (modelCombo.getItemCount() > 0) {
            modelCombo.setSelectedIndex(0);
            applyModelDefaults();
            if (!running) { runButton.setEnabled(true); }
            statusLabel.setText("Ready");
        } else {
            runButton.setEnabled(false);
            statusLabel.setText("No models downloaded. Open Model Manager to download one.");
        }
    }

    /* ================================================================== */
    /*  Helpers                                                            */
    /* ================================================================== */

    /**
     * Appends a line to the log text pane shown in the Log tab.
     *
     * @param text the message to log
     */
    private void appendLog(String text) {
        try {
            var doc = logArea.getStyledDocument();
            doc.insertString(doc.getLength(), text + "\n", null);
        } catch (Exception ignored) { }
    }

    /**
     * Reads the selected aspect ratio and updates the width/height fields
     * accordingly. "Custom" leaves the fields unchanged.
     */
    private void applyAspectRatio() {
        switch (String.valueOf(aspectRatioBox.getSelectedItem())) {
            case "1:1" -> { widthField.setText("512"); heightField.setText("512"); }
            case "4:3" -> { widthField.setText("640"); heightField.setText("480"); }
            case "16:9" -> { widthField.setText("768"); heightField.setText("432"); }
            case "3:2" -> { widthField.setText("768"); heightField.setText("512"); }
            default -> { }
        }
    }

    /**
     * Creates a small-format label used as a field header throughout the UI.
     *
     * @param text the label text
     * @return a JLabel styled as a tiny header (11pt plain)
     */
    private static JLabel tinyLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(lbl.getFont().deriveFont(Font.PLAIN, 11f));
        lbl.setBorder(BorderFactory.createEmptyBorder(0, 2, 2, 0));
        return lbl;
    }

    /**
     * Wraps a UI component with a tiny label above it, forming a labeled
     * control row (e.g. "Steps" above a spinner).
     *
     * @param text the label text
     * @param comp the control component
     * @return a panel containing the label and component
     */
    private static JPanel labeled(String text, java.awt.Component comp) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(tinyLabel(text), BorderLayout.NORTH);
        p.add(comp, BorderLayout.CENTER);
        return p;
    }

    /**
     * Constrains a panel's maximum height so it does not grow vertically
     * beyond the given value when placed in a BoxLayout.
     *
     * @param panel  the panel to constrain
     * @param height the maximum height in pixels
     */
    private static void cap(JPanel panel, int height) {
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
    }

    /**
     * Scales an image down to fit within a bounding box while preserving
     * its aspect ratio. Does not upscale images smaller than the box.
     *
     * @param img  the source image
     * @param maxW maximum allowed width
     * @param maxH maximum allowed height
     * @return the original image if already small enough, otherwise a scaled instance
     */
    private static Image scaleToFit(Image img, int maxW, int maxH) {
        int w = img.getWidth(null), h = img.getHeight(null);
        double s = Math.min((double) maxW / w, (double) maxH / h);
        if (s >= 1.0) { return img; }
        return img.getScaledInstance(Math.max(1, (int)(w * s)),
                Math.max(1, (int)(h * s)), Image.SCALE_SMOOTH);
    }

    /**
     * Safely parses an integer from a string, returning a fallback value
     * if the string is not a valid number.
     *
     * @param t  the string to parse
     * @param fb the fallback value
     * @return the parsed integer, or fb on failure
     */
    private static int parseInt(String t, int fb) {
        try { return Integer.parseInt(t.trim()); } catch (Exception e) { return fb; }
    }

    /**
     * Converts a byte count into a human-readable string (B, KB, or MB).
     *
     * @param bytes the number of bytes
     * @return a formatted string like "1.5 MB" or "?" for negative input
     */
    private static String formatBytes(long bytes) {
        if (bytes < 0) { return "?"; }
        if (bytes < 1024) { return bytes + " B"; }
        if (bytes < 1024 * 1024) { return String.format("%.1f KB", bytes / 1024.0); }
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }
}

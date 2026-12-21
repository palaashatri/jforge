package atri.palaash.jforge.ui.console;

import javax.swing.*;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class DeveloperConsole extends JPanel {
    private final JTextArea logArea = new JTextArea();
    private final JLabel backendLabel = new JLabel("Backend: —");
    private final JLabel memoryLabel = new JLabel("Memory: —");
    private final JLabel modelLabel = new JLabel("Model: —");

    public DeveloperConsole() {
        super(new BorderLayout(0, 0));
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(128, 128, 128, 60)));

        JToolBar header = new JToolBar();
        header.setFloatable(false);
        header.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        header.add(backendLabel);
        header.addSeparator();
        header.add(memoryLabel);
        header.addSeparator();
        header.add(modelLabel);
        header.add(Box.createHorizontalGlue());
        JButton clear = new JButton("Clear");
        clear.setFocusable(false);
        clear.addActionListener(e -> logArea.setText(""));
        header.add(clear);
        add(header, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setPreferredSize(new Dimension(0, 120));
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(scroll, BorderLayout.CENTER);
    }

    public void log(String level, String message) {
        String ts = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        SwingUtilities.invokeLater(() -> {
            logArea.append(String.format("[%s] %s: %s%n", ts, level, message));
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    public void setBackendInfo(String backend, String device) {
        backendLabel.setText("Backend: " + backend + " · " + device);
    }

    public void setMemoryInfo(String text) { memoryLabel.setText("Memory: " + text); }
    public void setModelInfo(String text) { modelLabel.setText("Model: " + text); }
}

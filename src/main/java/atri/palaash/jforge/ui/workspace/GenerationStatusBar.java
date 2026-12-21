package atri.palaash.jforge.ui.workspace;

import javax.swing.*;
import java.awt.*;

public class GenerationStatusBar extends JPanel {
    private final JLabel progressLabel = new JLabel("Ready");
    private final JLabel deviceLabel = new JLabel("");
    private final JLabel memoryLabel = new JLabel("");
    private final JProgressBar bar = new JProgressBar();
    private final JButton cancelButton = new JButton("Cancel");

    public GenerationStatusBar() {
        super(new BorderLayout(12, 0));
        setBorder(new javax.swing.border.EmptyBorder(5, 10, 5, 10));
        bar.setPreferredSize(new Dimension(160, bar.getPreferredSize().height));
        bar.setVisible(false);
        cancelButton.setVisible(false);
        cancelButton.setFocusable(false);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.add(bar);
        right.add(cancelButton);
        right.add(deviceLabel);
        right.add(memoryLabel);

        add(progressLabel, BorderLayout.CENTER);
        add(right, BorderLayout.EAST);
    }

    public void setProgress(String text, int step, int total, double itPerSec, String eta) {
        if (total > 0) {
            bar.setVisible(true);
            bar.setMaximum(total);
            bar.setValue(step);
            bar.setIndeterminate(false);
            progressLabel.setText(String.format("%s  %d/%d  %.1f it/s  ETA %s", text, step, total, itPerSec, eta));
        } else {
            bar.setVisible(true);
            bar.setIndeterminate(true);
            progressLabel.setText(text);
        }
    }

    public void setDeviceInfo(String device, String backend, String memory) {
        deviceLabel.setText(device + " · " + backend);
        memoryLabel.setText(memory);
    }

    public void setCancelAction(Runnable onCancel) {
        cancelButton.setVisible(onCancel != null);
        for (java.awt.event.ActionListener al : cancelButton.getActionListeners()) cancelButton.removeActionListener(al);
        if (onCancel != null) cancelButton.addActionListener(e -> onCancel.run());
    }

    public void setIdle(String text) {
        progressLabel.setText(text);
        bar.setVisible(false);
        cancelButton.setVisible(false);
    }
}

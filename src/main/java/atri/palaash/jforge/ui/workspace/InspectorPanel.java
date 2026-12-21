package atri.palaash.jforge.ui.workspace;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class InspectorPanel extends JPanel {
    private final JPanel contentHost = new WidthTrackingPanel();
    private final JLabel titleLabel = new JLabel("Settings");

    public InspectorPanel() {
        super(new BorderLayout());
        setPreferredSize(new Dimension(280, 0));
        setMinimumSize(new Dimension(240, 0));
        setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, new Color(128, 128, 128, 60)));

        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD));
        titleLabel.setBorder(new EmptyBorder(8, 10, 6, 10));
        add(titleLabel, BorderLayout.NORTH);

        contentHost.setBorder(new EmptyBorder(4, 8, 8, 8));
        JScrollPane scroll = new JScrollPane(contentHost,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(12);
        add(scroll, BorderLayout.CENTER);
    }

    public void setContent(JComponent c) {
        contentHost.removeAll();
        if (c != null) contentHost.add(c, BorderLayout.NORTH);
        revalidate(); repaint();
    }

    public void setInspectorTitle(String title) {
        titleLabel.setText(title);
    }

    /** Fills the viewport's width, so content wraps instead of being cut off. */
    private static final class WidthTrackingPanel extends JPanel implements Scrollable {
        WidthTrackingPanel() { super(new BorderLayout()); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 12; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 100; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}

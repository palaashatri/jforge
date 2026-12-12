package atri.palaash.jforge.ui.workspace;

import atri.palaash.jforge.ui.design.ComponentStyles;
import atri.palaash.jforge.ui.design.DesignTokens;

import javax.swing.*;
import java.awt.*;

public class InspectorPanel extends JPanel {
    private final JPanel contentHost = new WidthTrackingPanel();
    private final JLabel titleLabel = new JLabel("Inspector");

    public InspectorPanel() {
        super(new BorderLayout());
        setBackground(DesignTokens.bgSurface());
        setPreferredSize(new Dimension(260, 0));
        setBorder(ComponentStyles.separatorBorder(false));
        setMinimumSize(new Dimension(240, 0));

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(DesignTokens.bgSurface());
        header.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        ComponentStyles.styleSectionHeader(titleLabel);
        titleLabel.setBorder(BorderFactory.createEmptyBorder(0,0,0,0));
        titleLabel.setText("INSPECTOR");
        header.add(titleLabel, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        contentHost.setBackground(DesignTokens.bgSurface());
        contentHost.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));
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
        titleLabel.setText(title.toUpperCase());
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

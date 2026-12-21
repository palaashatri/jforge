package atri.palaash.jforge.ui.workspace;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Recent generations, newest first. */
public class FilmstripPanel extends JPanel {
    private final JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
    private final JLabel infoLabel = new JLabel("No generations yet");
    private final JLabel emptyLabel = new JLabel("Generated images appear here");

    public FilmstripPanel() {
        super(new BorderLayout());
        setPreferredSize(new Dimension(0, 110));
        setMinimumSize(new Dimension(0, 80));
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(128, 128, 128, 60)));

        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(new EmptyBorder(4, 10, 0, 10));
        JLabel title = new JLabel("Recent");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        header.add(title, BorderLayout.WEST);
        header.add(infoLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        emptyLabel.setEnabled(false);
        strip.add(emptyLabel);
        JScrollPane scroll = new JScrollPane(strip, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getHorizontalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
    }

    public void setInfo(String text) { infoLabel.setText(text); }

    public void addThumb(JComponent thumb) {
        strip.remove(emptyLabel);
        strip.add(thumb, 0);
        revalidate(); repaint();
    }
}

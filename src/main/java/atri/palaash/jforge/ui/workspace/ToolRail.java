package atri.palaash.jforge.ui.workspace;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.util.EnumMap;
import java.util.Map;

/** Canvas tools: one row of toggle buttons. */
public class ToolRail extends JToolBar {
    public enum Tool { SELECT, BRUSH, TEXT, SHAPE, HAND }
    public interface ToolListener { void onToolSelected(Tool tool); }

    private Tool selected = Tool.SELECT;

    public ToolRail(ToolListener listener) {
        setFloatable(false);
        setBorder(new EmptyBorder(4, 6, 4, 6));
        ButtonGroup group = new ButtonGroup();
        Map<Tool, String> tips = new EnumMap<>(Tool.class);
        tips.put(Tool.SELECT, "Select / Move (V)");
        tips.put(Tool.BRUSH, "Brush / Mask (B)");
        tips.put(Tool.TEXT, "Text (T)");
        tips.put(Tool.SHAPE, "Shape (U)");
        tips.put(Tool.HAND, "Pan / Hand (H)");
        for (Tool tool : Tool.values()) {
            String name = tool.name().charAt(0) + tool.name().substring(1).toLowerCase();
            JToggleButton button = new JToggleButton(name, tool == selected);
            button.setToolTipText(tips.get(tool));
            button.setFocusable(false);
            button.addActionListener(e -> {
                selected = tool;
                if (listener != null) listener.onToolSelected(tool);
            });
            group.add(button);
            add(button);
        }
    }

    public Tool getSelectedTool() { return selected; }
}

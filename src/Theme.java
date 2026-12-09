import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import java.awt.*;

/**
 * Shared Blue & White UI Theme constants and Swing component helpers.
 */
public final class Theme {
    public static final Color SIDEBAR_BG = new Color(15, 41, 74);        // Deep Navy Blue
    public static final Color SIDEBAR_ACTIVE = new Color(25, 118, 210);  // Active Nav Blue
    public static final Color SIDEBAR_HOVER = new Color(24, 60, 107);
    public static final Color PRIMARY_BLUE = new Color(21, 101, 192);    // Primary Brand Blue
    public static final Color ACCENT_BLUE = new Color(33, 150, 243);
    public static final Color LIGHT_BLUE_BG = new Color(240, 246, 255);  // Soft Page Background
    public static final Color CARD_BG = Color.WHITE;
    public static final Color CARD_BORDER = new Color(212, 226, 244);
    public static final Color TEXT_DARK = new Color(23, 43, 77);
    public static final Color TEXT_MUTED = new Color(94, 108, 132);
    public static final Color SUCCESS_GREEN = new Color(46, 125, 50);
    public static final Color SUCCESS_BG = new Color(232, 245, 233);
    public static final Color DANGER_RED = new Color(198, 40, 40);
    public static final Color DANGER_BG = new Color(255, 235, 238);
    public static final Color WARNING_AMBER = new Color(230, 81, 0);
    public static final Color WARNING_BG = new Color(255, 243, 224);

    public static final Font FONT_TITLE = new Font("Segoe UI", Font.BOLD, 22);
    public static final Font FONT_SUBTITLE = new Font("Segoe UI", Font.BOLD, 15);
    public static final Font FONT_BODY = new Font("Segoe UI", Font.PLAIN, 13);
    public static final Font FONT_BODY_BOLD = new Font("Segoe UI", Font.BOLD, 13);
    public static final Font FONT_SMALL = new Font("Segoe UI", Font.PLAIN, 12);
    public static final Font FONT_KPI = new Font("Segoe UI", Font.BOLD, 26);

    private Theme() {
    }

    public static void applyLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        UIManager.put("Label.font", FONT_BODY);
        UIManager.put("Button.font", FONT_BODY_BOLD);
        UIManager.put("TextField.font", FONT_BODY);
        UIManager.put("PasswordField.font", FONT_BODY);
        UIManager.put("ComboBox.font", FONT_BODY);
        UIManager.put("Table.font", FONT_BODY);
        UIManager.put("TableHeader.font", FONT_BODY_BOLD);
    }

    public static Border cardBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(CARD_BORDER, 1),
                BorderFactory.createEmptyBorder(16, 18, 16, 18)
        );
    }

    public static JPanel createCardPanel() {
        JPanel panel = new JPanel();
        panel.setBackground(CARD_BG);
        panel.setBorder(cardBorder());
        return panel;
    }

    public static JButton createPrimaryButton(String text) {
        return createStyledButton(text, PRIMARY_BLUE, Color.WHITE);
    }

    public static JButton createSuccessButton(String text) {
        return createStyledButton(text, SUCCESS_GREEN, Color.WHITE);
    }

    public static JButton createDangerButton(String text) {
        return createStyledButton(text, DANGER_RED, Color.WHITE);
    }

    public static JButton createOutlineButton(String text) {
        JButton btn = new JButton(text);
        btn.setFont(FONT_BODY_BOLD);
        btn.setForeground(PRIMARY_BLUE);
        btn.setBackground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(PRIMARY_BLUE, 1),
                BorderFactory.createEmptyBorder(7, 14, 7, 14)
        ));
        btn.setOpaque(true);
        return btn;
    }

    public static JButton createStyledButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text);
        btn.setFont(FONT_BODY_BOLD);
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setOpaque(true);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        return btn;
    }

    public static void styleTable(JTable table) {
        table.setRowHeight(30);
        table.setFont(FONT_BODY);
        table.setGridColor(new Color(230, 238, 248));
        table.setSelectionBackground(new Color(219, 234, 254));
        table.setSelectionForeground(TEXT_DARK);
        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);

        JTableHeader header = table.getTableHeader();
        header.setBackground(new Color(232, 241, 253));
        header.setForeground(TEXT_DARK);
        header.setFont(FONT_BODY_BOLD);
        header.setPreferredSize(new Dimension(header.getPreferredSize().width, 34));
        ((DefaultTableCellRenderer) header.getDefaultRenderer()).setHorizontalAlignment(SwingConstants.LEFT);
    }
}

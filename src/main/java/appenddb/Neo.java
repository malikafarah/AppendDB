package appenddb;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;

/** The neobrutalist look: flat colour, thick black outlines and hard shadows. */
final class Neo {
    static final Color INK = new Color(0x111111);
    static final Color PAPER = new Color(0xFFF4E0);
    static final Color YELLOW = new Color(0xFFD23F);
    static final Color PINK = new Color(0xFF7AA2);
    static final Color GREEN = new Color(0x7CE38B);
    static final Color BLUE = new Color(0x7FC8FF);
    static final Color LILAC = new Color(0xC9B6FF);
    static final Color GREY = new Color(0xDDD8CC);
    private static final int SHADOW = 5;

    static Font bold(int size) {
        return new Font("Segoe UI", Font.BOLD, size);
    }

    static Font mono(int size) {
        return new Font("Consolas", Font.PLAIN, size);
    }

    static JLabel label(String text, Font font) {
        JLabel label = new JLabel(text);
        label.setFont(font);
        label.setForeground(INK);
        label.putClientProperty("html.disable", true); // stored text is never markup
        return label;
    }

    static Border outline(int padY, int padX) {
        return new CompoundBorder(new LineBorder(INK, 3), new EmptyBorder(padY, padX, padY, padX));
    }

    /** A black-edged box with a shadow down and to the right. */
    static JPanel card(Color fill, LayoutManager layout) {
        JPanel panel = new JPanel(layout) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(INK);
                g.fillRect(SHADOW, SHADOW, getWidth() - SHADOW, getHeight() - SHADOW);
                g.setColor(fill);
                g.fillRect(0, 0, getWidth() - SHADOW, getHeight() - SHADOW);
                g.setColor(INK);
                ((Graphics2D) g).setStroke(new BasicStroke(3));
                g.drawRect(1, 1, getWidth() - SHADOW - 3, getHeight() - SHADOW - 3);
            }
        };
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(14, 14, 14 + SHADOW, 14 + SHADOW));
        return panel;
    }

    /** A button that sinks into its shadow while pressed. */
    static JButton button(String text, Color fill) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                ButtonModel model = getModel();
                boolean down = model.isArmed() && model.isPressed();
                int shift = down ? SHADOW - 1 : model.isRollover() && isEnabled() ? 0 : 1;
                int w = getWidth() - SHADOW;
                int h = getHeight() - SHADOW;
                if (isEnabled()) {
                    g2.setColor(INK);
                    g2.fillRect(SHADOW, SHADOW, w, h);
                }
                g2.translate(shift, shift);
                g2.setColor(isEnabled() ? fill : GREY);
                g2.fillRect(0, 0, w, h);
                g2.setColor(isEnabled() ? INK : new Color(0x77736A));
                g2.setStroke(new BasicStroke(3));
                g2.drawRect(1, 1, w - 3, h - 3);
                if (isFocusOwner()) {
                    g2.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {3}, 0));
                    g2.drawRect(5, 5, w - 11, h - 11);
                }
                g2.setFont(getFont());
                FontMetrics metrics = g2.getFontMetrics();
                g2.drawString(getText(), (w - metrics.stringWidth(getText())) / 2,
                        (h - metrics.getHeight()) / 2 + metrics.getAscent());
                g2.dispose();
            }
        };
        button.setFont(bold(14));
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        button.setBorder(new EmptyBorder(9, 16, 9 + SHADOW, 16 + SHADOW));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    /** Outlines a text box and turns it yellow while it has the cursor. */
    static <T extends javax.swing.text.JTextComponent> T field(T text, String name) {
        text.setName(name);
        text.setFont(mono(16));
        text.setForeground(INK);
        text.setBackground(Color.WHITE);
        text.setCaretColor(INK);
        text.setBorder(outline(7, 10));
        text.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                text.setBackground(new Color(0xFFF0A8));
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                text.setBackground(Color.WHITE);
            }
        });
        return text;
    }

    static JScrollPane scroll(JComponent view) {
        JScrollPane pane = new JScrollPane(view,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        pane.setBorder(new LineBorder(INK, 3));
        pane.getVerticalScrollBar().setUnitIncrement(16);
        pane.getVerticalScrollBar().setUI(new BasicScrollBarUI() {
            @Override
            protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                g.setColor(INK);
                g.fillRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4);
            }

            @Override
            protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
                g.setColor(PAPER);
                g.fillRect(r.x, r.y, r.width, r.height);
            }

            @Override
            protected JButton createDecreaseButton(int orientation) {
                return none();
            }

            @Override
            protected JButton createIncreaseButton(int orientation) {
                return none();
            }

            private JButton none() {
                JButton button = new JButton();
                button.setPreferredSize(new Dimension());
                return button;
            }
        });
        return pane;
    }
}

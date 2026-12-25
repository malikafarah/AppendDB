package appenddb;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import javax.swing.text.JTextComponent;

/** A window onto one database: browse, search, save, delete and compact. */
public class Gui {
    private final AppendDB db;
    private final JFrame frame = new JFrame("AppendDB");
    private final DefaultListModel<String> keys = new DefaultListModel<>();
    private final JList<String> list = new JList<>(keys) {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getModel().getSize() == 0) { // say what to do instead of showing a blank box
                g.setColor(Neo.INK);
                g.setFont(Neo.bold(15));
                g.drawString(search.getText().isEmpty() ? "No keys yet" : "No matches", 16, 32);
                g.setFont(Neo.bold(12));
                g.drawString(search.getText().isEmpty() ? "Fill in the form and press Save" : "Press Esc to clear", 16, 54);
            }
        }
    };
    private final JTextField search = Neo.field(new JTextField(), "search");
    private final JTextField key = Neo.field(new JTextField(), "key");
    private final JTextArea value = Neo.field(new JTextArea(4, 20), "value");
    private final JTextField seconds = Neo.field(new JTextField(7), "seconds");
    private final JButton save = Neo.button("Save", Neo.GREEN);
    private final JButton delete = Neo.button("Delete", Neo.PINK);
    private final JLabel heading = Neo.label("New key", Neo.bold(20));
    private final JLabel expiry = Neo.label(" ", Neo.bold(12));
    private final JLabel count = Neo.label("", Neo.bold(14));
    private final JLabel status = Neo.label("Ready", Neo.bold(13));

    // The key last filled into the form, and what its expiry box showed then.
    private String loadedKey;
    private String loadedSeconds = "";
    private boolean refreshing; // true while the list is rebuilt, so that does not reload the form

    private Gui(AppendDB db) {
        this.db = db;
    }

    /** Usage: Gui [log file]. */
    public static void main(String[] args) {
        Path path = Path.of(args.length > 0 ? args[0] : "appenddb.log");
        SwingUtilities.invokeLater(() -> {
            try {
                AppendDB db = new AppendDB(path);
                show(db, path);
                if (db.discardedBytes() > 0) {
                    JOptionPane.showMessageDialog(null,
                            "Removed " + db.discardedBytes() + " damaged bytes from the end of " + path);
                }
            } catch (IOException | RuntimeException e) {
                JOptionPane.showMessageDialog(null, "Cannot open " + path + ": " + e.getMessage(),
                        "AppendDB", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    static JFrame show(AppendDB db, Path path) {
        Gui gui = new Gui(db);
        gui.build(path);
        return gui.frame;
    }

    private void build(Path path) {
        JPanel title = Neo.card(Neo.YELLOW, new BorderLayout(16, 0));
        JPanel name = stack(2, Neo.label("AppendDB", Neo.bold(28)), Neo.label(path.toAbsolutePath().toString(), Neo.mono(12)));
        title.add(name);
        count.setBorder(new EmptyBorder(0, 0, 0, 6));
        title.add(count, BorderLayout.EAST);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setBackground(Color.WHITE);
        list.setFixedCellHeight(42);
        list.setCellRenderer((owner, item, index, selected, focused) -> row(item, selected));
        list.addListSelectionListener(e -> {
            String selected = list.getSelectedValue();
            if (!refreshing && !e.getValueIsAdjusting() && selected != null) {
                load(selected);
                say(db.exists(selected) ? "Selected " + selected : selected + " has expired", Color.WHITE);
            }
        });
        JPanel browser = Neo.card(Neo.LILAC, new BorderLayout(0, 10));
        browser.add(stack(4, Neo.label("Search keys  (Ctrl+F)", Neo.bold(13)), search), BorderLayout.NORTH);
        browser.add(Neo.scroll(list));
        browser.setPreferredSize(new Dimension(300, 0));

        value.setLineWrap(true);
        // One line only: the console and the server print each value as one reply line.
        ((AbstractDocument) value.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void replace(FilterBypass bypass, int offset, int length, String text, AttributeSet attributes)
                    throws BadLocationException {
                super.replace(bypass, offset, length, text == null ? null : text.replaceAll("\\R", " "), attributes);
            }
        });
        // Tab moves on to the next box instead of typing a tab into the value.
        value.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        value.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);

        JPanel presets = row(FlowLayout.LEFT, seconds);
        for (String[] preset : new String[][] {{"Never", ""}, {"1 min", "60"}, {"1 hour", "3600"}, {"1 day", "86400"}}) {
            JButton chip = Neo.button(preset[0], Color.WHITE);
            chip.addActionListener(e -> seconds.setText(preset[1]));
            presets.add(chip);
        }

        JButton create = Neo.button("+ New", Neo.YELLOW);
        create.setToolTipText("Ctrl+N");
        create.addActionListener(e -> clear());
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(heading);
        top.add(create, BorderLayout.EAST);

        JScrollPane valueBox = Neo.scroll(value);
        value.setBorder(new EmptyBorder(8, 10, 8, 10));
        JPanel fields = new JPanel(new BorderLayout(0, 10));
        fields.setOpaque(false);
        fields.add(stack(4, Neo.label("Key (no spaces)", Neo.bold(13)), key), BorderLayout.NORTH);
        JPanel middle = new JPanel(new BorderLayout(0, 4));
        middle.setOpaque(false);
        middle.add(Neo.label("Value", Neo.bold(13)), BorderLayout.NORTH);
        middle.add(valueBox);
        fields.add(middle);
        fields.add(stack(4, Neo.label("Expires in (seconds, blank for never)", Neo.bold(13)), presets, expiry),
                BorderLayout.SOUTH);

        save.setToolTipText("Enter or Ctrl+S");
        delete.setToolTipText("Delete key, while the list is focused");
        JPanel actions = row(FlowLayout.LEFT, save, delete);
        JPanel editor = Neo.card(Color.WHITE, new BorderLayout(0, 12));
        editor.add(top, BorderLayout.NORTH);
        editor.add(fields);
        editor.add(actions, BorderLayout.SOUTH);

        JButton compact = Neo.button("Compact log", Neo.BLUE);
        compact.setToolTipText("Removes old records from the log file");
        JButton reload = Neo.button("Refresh", Color.WHITE);
        status.setOpaque(true);
        status.setBackground(Color.WHITE);
        status.setBorder(Neo.outline(8, 12));
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(status);
        footer.add(row(FlowLayout.RIGHT, reload, compact), BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(14, 14));
        content.setBackground(Neo.PAPER);
        content.setBorder(new EmptyBorder(18, 18, 18, 18));
        content.add(title, BorderLayout.NORTH);
        content.add(browser, BorderLayout.WEST);
        content.add(editor);
        content.add(footer, BorderLayout.SOUTH);

        save.addActionListener(e -> save());
        delete.addActionListener(e -> delete());
        compact.addActionListener(e -> {
            try {
                long freed = db.compact();
                refresh();
                say("Compacted, freed " + freed + " bytes", Neo.GREEN);
            } catch (UncheckedIOException ex) {
                say("Could not compact: " + ex.getMessage(), Neo.PINK);
            }
        });
        reload.addActionListener(e -> {
            refresh();
            say("List refreshed", Color.WHITE);
        });
        onChange(search, this::refresh);
        onChange(key, this::updateForm);

        bind(content, "control N", this::clear);
        bind(content, "control S", save::doClick);
        bind(content, "control F", search::requestFocusInWindow);
        press(list, KeyEvent.VK_DELETE, delete::doClick);
        press(value, KeyEvent.VK_ENTER, save::doClick);
        press(search, KeyEvent.VK_ESCAPE, () -> search.setText(""));
        press(search, KeyEvent.VK_ENTER, () -> { // opens the first match rather than saving the form
            if (!keys.isEmpty()) {
                list.setSelectedIndex(0);
                list.requestFocusInWindow();
            }
        });
        press(key, KeyEvent.VK_ENTER, save::doClick);
        press(seconds, KeyEvent.VK_ENTER, save::doClick);

        // Counts the badges down, and drops keys that expire while they are on screen.
        Timer timer = new Timer(1000, e -> {
            for (int i = list.getFirstVisibleIndex(); i >= 0 && i <= list.getLastVisibleIndex(); i++) {
                if (!db.exists(keys.get(i))) {
                    refresh();
                    break;
                }
            }
            list.repaint();
            updateForm();
        });
        timer.start();

        frame.setContentPane(content);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                timer.stop(); // before the database it reads is closed
                try {
                    db.close();
                } catch (IOException ex) {
                    System.err.println("ERROR closing the database: " + ex.getMessage());
                }
            }
        });
        refresh();
        updateForm();
        frame.setMinimumSize(new Dimension(860, 600));
        frame.setSize(960, 660);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        key.requestFocusInWindow();
    }

    private void load(String name) {
        String stored = db.get(name); // null if it expired since the list was filled
        Duration left = db.timeToLive(name);
        loadedKey = stored == null ? null : name;
        // Rounded up, so a key that still exists never shows 0.
        loadedSeconds = left == null ? "" : String.valueOf(roundedUp(left));
        key.setText(name);
        value.setText(stored == null ? "" : stored);
        seconds.setText(loadedSeconds);
        updateForm();
    }

    private void clear() {
        loadedKey = null;
        loadedSeconds = "";
        list.clearSelection();
        key.setText("");
        value.setText("");
        seconds.setText("");
        key.requestFocusInWindow();
        say("Type a key and a value, then press Enter", Color.WHITE);
    }

    private void save() {
        String name = key.getText();
        // An untouched expiry box means "leave the expiry alone".
        String shown = name.equals(loadedKey) ? loadedSeconds : "";
        boolean untouched = seconds.getText().equals(shown);
        boolean existed = db.exists(name);
        try {
            if (untouched && db.replaceValue(name, value.getText())) {
                // saved with the expiry it already had
            } else if (untouched && !shown.isEmpty()) {
                loadedKey = null;
                seconds.setText("");
                refresh();
                say(name + " expired before it was saved. Press Save again to create it anew.", Neo.PINK);
                return;
            } else if (seconds.getText().isBlank()) {
                db.set(name, value.getText());
            } else {
                db.set(name, value.getText(), Duration.ofSeconds(Long.parseLong(seconds.getText().trim())));
            }
            refresh();
            load(name);
            list.setSelectedValue(name, true);
            say((existed ? "Updated " : "Created ") + name, Neo.GREEN);
        } catch (IllegalArgumentException | ArithmeticException ex) {
            say("Expiry must be a positive, reasonable number of seconds", Neo.PINK);
        } catch (UncheckedIOException ex) {
            say("Could not save: " + ex.getMessage(), Neo.PINK);
        }
    }

    private void delete() {
        String name = key.getText();
        String stored = db.get(name);
        if (stored == null) {
            say("No such key", Neo.PINK);
            return;
        }
        if (!confirmDelete(name, stored)) {
            say("Kept " + name, Color.WHITE);
            return;
        }
        try {
            boolean deleted = db.delete(name);
            clear();
            refresh();
            say(deleted ? "Deleted " + name : "No such key", deleted ? Neo.GREEN : Neo.PINK);
        } catch (UncheckedIOException ex) {
            say("Could not delete: " + ex.getMessage(), Neo.PINK);
        }
    }

    /** Asks first, because a delete cannot be undone. Cancel has the focus, so Enter keeps the key. */
    private boolean confirmDelete(String name, String stored) {
        JDialog dialog = new JDialog(frame, "Delete confirmation", true);
        boolean[] confirmed = {false}; // closing the window leaves it false
        JButton cancel = Neo.button("Cancel", Color.WHITE);
        JButton yes = Neo.button("Delete", Neo.PINK);
        cancel.addActionListener(e -> dialog.dispose());
        yes.addActionListener(e -> {
            confirmed[0] = true;
            dialog.dispose();
        });
        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Neo.PAPER);
        content.setBorder(new EmptyBorder(20, 20, 20, 20));
        content.add(stack(8, Neo.label("Delete this key?", Neo.bold(20)),
                Neo.label("Key: " + shortened(name), Neo.mono(14)),
                Neo.label("Value: " + shortened(stored), Neo.mono(14)),
                Neo.label("This cannot be undone.", Neo.bold(13))));
        content.add(row(FlowLayout.RIGHT, cancel, yes), BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(cancel);
        bind(content, "ESCAPE", dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(frame);
        cancel.requestFocusInWindow();
        dialog.setVisible(true); // returns when the dialog closes
        return confirmed[0];
    }

    private void refresh() {
        String selected = list.getSelectedValue();
        String wanted = search.getText().toLowerCase(Locale.ROOT);
        List<String> all = List.copyOf(db.keys());
        refreshing = true;
        keys.clear();
        all.stream().filter(k -> k.toLowerCase(Locale.ROOT).contains(wanted)).forEach(keys::addElement);
        list.setSelectedValue(selected, false);
        refreshing = false;
        count.setText(all.size() == 1 ? "1 key" : all.size() + " keys");
        list.repaint();
    }

    /** Keeps the heading, the buttons and the expiry hint in step with the key box. */
    private void updateForm() {
        String name = key.getText();
        boolean valid = !name.isEmpty() && name.chars().noneMatch(Character::isWhitespace);
        boolean exists = valid && db.exists(name);
        Duration left = exists ? db.timeToLive(name) : null;
        save.setEnabled(valid);
        delete.setEnabled(exists);
        heading.setText(exists ? "Edit key" : "New key");
        if (!name.isEmpty() && !valid) {
            expiry.setText("Keys cannot contain spaces");
        } else if (left != null) {
            expiry.setText("Time left now: " + readable(left));
        } else {
            expiry.setText(exists ? "This key never expires" : " ");
        }
    }

    private JComponent row(String name, boolean selected) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setBackground(selected ? Neo.YELLOW : Color.WHITE);
        row.setBorder(javax.swing.BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 3, 0, Neo.INK), new EmptyBorder(0, 12, 0, 8)));
        row.add(Neo.label(name, selected ? Neo.bold(15) : Neo.mono(15)));
        Duration left = db.timeToLive(name);
        if (left != null) {
            JLabel badge = Neo.label(readable(left), Neo.bold(11));
            badge.setOpaque(true);
            badge.setBackground(Neo.BLUE);
            badge.setBorder(Neo.outline(1, 5));
            JPanel holder = new JPanel(new GridBagLayout()); // centres the badge
            holder.setOpaque(false);
            holder.add(badge);
            row.add(holder, BorderLayout.EAST);
        }
        return row;
    }

    private void say(String message, Color colour) {
        status.setText(message);
        status.setBackground(colour);
    }

    private static long roundedUp(Duration left) {
        return (left.toMillis() + 999) / 1000;
    }

    private static String readable(Duration left) {
        long s = roundedUp(left);
        if (s < 60) {
            return s + "s";
        }
        if (s < 3600) {
            return s / 60 + "m " + s % 60 + "s";
        }
        return s < 86400 ? s / 3600 + "h " + s % 3600 / 60 + "m" : s / 86400 + "d " + s % 86400 / 3600 + "h";
    }

    private static String shortened(String text) {
        String line = text.replaceAll("\\R", " ");
        return line.length() > 50 ? line.substring(0, 50) + "..." : line;
    }

    /** Components one under another, each as wide as the panel. */
    private static JPanel stack(int gap, JComponent... parts) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        GridBagConstraints at = new GridBagConstraints();
        at.gridx = 0;
        at.weightx = 1;
        at.fill = GridBagConstraints.HORIZONTAL;
        at.anchor = GridBagConstraints.WEST;
        for (JComponent part : parts) {
            panel.add(part, at);
            at.insets = new Insets(gap, 0, 0, 0);
        }
        return panel;
    }

    private static JPanel row(int alignment, JComponent... parts) {
        JPanel panel = new JPanel(new FlowLayout(alignment, 6, 0));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(0, -6, 0, -6)); // gaps between the parts only, not around them
        for (JComponent part : parts) {
            panel.add(part);
        }
        return panel;
    }

    private static void onChange(JTextComponent text, Runnable action) {
        text.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { action.run(); }
            public void removeUpdate(DocumentEvent e) { action.run(); }
            public void changedUpdate(DocumentEvent e) { action.run(); }
        });
    }

    /** A shortcut that works anywhere in the window. */
    private static void bind(JComponent root, String stroke, Runnable action) {
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke);
        root.getActionMap().put(stroke, action(action));
    }

    /** A key that works while this one component has the focus. */
    private static void press(JComponent component, int keyCode, Runnable action) {
        String name = "press" + keyCode;
        component.getInputMap().put(KeyStroke.getKeyStroke(keyCode, 0), name);
        component.getActionMap().put(name, action(action));
    }

    private static Action action(Runnable action) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        };
    }
}

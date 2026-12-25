package appenddb;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** A window onto one database: browse, search, save, delete and compact. */
public class Gui {
    /** Usage: Gui [log file]. */
    public static void main(String[] args) {
        Path path = Path.of(args.length > 0 ? args[0] : "appenddb.log");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | UnsupportedLookAndFeelException e) {
                // the default look works too
            }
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
        DefaultListModel<String> keys = new DefaultListModel<>();
        JList<String> list = new JList<>(keys);
        JTextField search = new JTextField();
        JTextField key = new JTextField();
        JTextField value = new JTextField();
        JTextField seconds = new JTextField();
        JButton save = new JButton("Save");
        JButton delete = new JButton("Delete");
        JButton compact = new JButton("Compact");
        JButton reload = new JButton("Refresh");
        JLabel status = new JLabel("Opened " + path.toAbsolutePath());

        Runnable refresh = () -> {
            keys.clear();
            db.keys().stream().filter(k -> k.contains(search.getText())).forEach(keys::addElement);
        };

        list.addListSelectionListener(e -> {
            String selected = list.getSelectedValue();
            if (selected != null) {
                String stored = db.get(selected); // null if it expired since the list was filled
                key.setText(selected);
                value.setText(stored == null ? "" : stored);
                seconds.setText("");
                status.setText(stored == null ? selected + " has expired" : "Selected " + selected);
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh.run(); }
            public void removeUpdate(DocumentEvent e) { refresh.run(); }
            public void changedUpdate(DocumentEvent e) { refresh.run(); }
        });
        save.addActionListener(e -> {
            String name = key.getText();
            // The same rule as the commands, so every key saved here can be read from the console.
            if (name.isEmpty() || name.chars().anyMatch(Character::isWhitespace)) {
                status.setText("A key is required and cannot contain spaces");
                return;
            }
            try {
                if (seconds.getText().isBlank()) {
                    db.set(name, value.getText());
                } else {
                    db.set(name, value.getText(), Duration.ofSeconds(Long.parseLong(seconds.getText().trim())));
                }
                status.setText("Saved " + name);
                refresh.run();
            } catch (IllegalArgumentException | ArithmeticException ex) {
                status.setText("Expiry must be a positive, reasonable number of seconds");
            } catch (UncheckedIOException ex) {
                status.setText("Could not save: " + ex.getMessage());
            }
        });
        delete.addActionListener(e -> {
            String name = key.getText();
            String stored = db.get(name);
            if (stored == null) {
                status.setText("No such key");
                return;
            }
            if (!confirmDelete(status.getTopLevelAncestor(), name, stored)) {
                status.setText("Kept " + name);
                return;
            }
            try {
                status.setText(db.delete(name) ? "Deleted " + name : "No such key");
                refresh.run();
            } catch (UncheckedIOException ex) {
                status.setText("Could not delete: " + ex.getMessage());
            }
        });
        compact.addActionListener(e -> {
            try {
                status.setText("Compacted, freed " + db.compact() + " bytes");
                refresh.run();
            } catch (UncheckedIOException ex) {
                status.setText("Could not compact: " + ex.getMessage());
            }
        });
        reload.addActionListener(e -> refresh.run()); // drops expired keys from the list

        JPanel left = new JPanel(new BorderLayout(0, 4));
        left.add(labelled("Search keys", search), BorderLayout.NORTH);
        left.add(new JScrollPane(list), BorderLayout.CENTER);

        JPanel buttons = new JPanel();
        for (JButton button : new JButton[] {save, delete, compact, reload}) {
            buttons.add(button);
        }
        JPanel form = new JPanel(new GridLayout(0, 1, 0, 8));
        form.add(labelled("Key", key));
        form.add(labelled("Value", value));
        form.add(labelled("Expires after (seconds, blank for never)", seconds));
        form.add(buttons);
        JPanel right = new JPanel(new BorderLayout());
        right.add(form, BorderLayout.NORTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setDividerLocation(220);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(split, BorderLayout.CENTER);
        content.add(status, BorderLayout.SOUTH);

        JFrame frame = new JFrame("AppendDB");
        frame.setContentPane(content);
        frame.getRootPane().setDefaultButton(save);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                try {
                    db.close();
                } catch (IOException ex) {
                    System.err.println("ERROR closing the database: " + ex.getMessage());
                }
            }
        });
        refresh.run();
        frame.setSize(760, 420);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        return frame;
    }

    /** Asks first, because a delete cannot be undone. Cancel is preselected, so Enter keeps the key. */
    private static boolean confirmDelete(Component parent, String key, String value) {
        String shown = value.length() > 80 ? value.substring(0, 80) + "..." : value;
        Object[] options = {"Delete", "Cancel"};
        int choice = JOptionPane.showOptionDialog(parent,
                "Are you sure you want to delete this key?\n\nKey: " + key + "\nValue: " + shown.replace('\n', ' '),
                "Delete confirmation", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[1]);
        return choice == 0; // closing the dialog counts as Cancel
    }

    private static JPanel labelled(String text, JTextField field) {
        JLabel label = new JLabel(text);
        label.setLabelFor(field);
        JPanel panel = new JPanel(new BorderLayout(0, 2));
        panel.add(label, BorderLayout.NORTH);
        panel.add(field, BorderLayout.CENTER);
        return panel;
    }
}

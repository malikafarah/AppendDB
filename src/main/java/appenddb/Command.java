package appenddb;

import java.io.PrintStream;
import java.util.Set;

/** The text commands, shared by the console (Main) and the network server (Server). */
class Command {

    /** Executes one line. Returns false when the user asked to leave. */
    static boolean execute(String line, PrintStream out, AppendDB db) {
        if (line.isEmpty()) {
            return true;
        }
        // Limit 3 keeps everything after the key together, so "SET city New Delhi" stores "New Delhi".
        String[] parts = line.split("\\s+", 3);
        String command = parts[0].toUpperCase();

        switch (command) {
            case "SET" -> {
                if (parts.length < 3) {
                    out.println("ERROR: usage: SET key value");
                } else {
                    db.set(parts[1], parts[2]);
                    out.println("OK");
                }
            }
            case "GET" -> {
                if (parts.length != 2) {
                    out.println("ERROR: usage: GET key");
                } else {
                    String value = db.get(parts[1]);
                    out.println(value == null ? "(not found)" : value);
                }
            }
            case "EXISTS" -> {
                if (parts.length != 2) {
                    out.println("ERROR: usage: EXISTS key");
                } else {
                    out.println(db.exists(parts[1]));
                }
            }
            case "KEYS" -> {
                if (parts.length != 1) {
                    out.println("ERROR: usage: KEYS");
                } else {
                    Set<String> keys = db.keys();
                    // One line, because the server sends one reply line per command.
                    out.println(keys.isEmpty() ? "(empty)" : String.join(" ", keys));
                }
            }
            case "DEL" -> {
                if (parts.length != 2) {
                    out.println("ERROR: usage: DEL key");
                } else {
                    out.println(db.delete(parts[1]) ? "OK" : "(not found)");
                }
            }
            case "COMPACT" -> {
                if (parts.length != 1) {
                    out.println("ERROR: usage: COMPACT");
                } else {
                    out.println("OK (freed " + db.compact() + " bytes)");
                }
            }
            case "EXIT" -> {
                out.println("Bye.");
                return false;
            }
            default -> out.println("ERROR: unknown command '" + parts[0] + "'. Use SET, GET, EXISTS, KEYS, DEL, COMPACT or EXIT.");
        }
        return true;
    }
}

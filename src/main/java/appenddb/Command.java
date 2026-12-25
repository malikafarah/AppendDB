package appenddb;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The text commands, shared by the console (Main) and the network server (Server). */
class Command {
    /** A value, then "EX" and a number of seconds at the very end of the line. */
    private static final Pattern EXPIRY = Pattern.compile("(.*?)\\s+EX\\s+(-?\\d+)", Pattern.CASE_INSENSITIVE);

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
                    out.println("ERROR: usage: SET key value [EX seconds]");
                } else {
                    Matcher expiry = EXPIRY.matcher(parts[2]);
                    if (expiry.matches()) {
                        try {
                            Duration timeToLive = Duration.ofSeconds(Long.parseLong(expiry.group(2)));
                            db.set(parts[1], expiry.group(1), timeToLive);
                        } catch (IllegalArgumentException | ArithmeticException e) { // zero, negative or huge
                            out.println("ERROR: EX needs a positive, reasonable number of seconds");
                            return true;
                        }
                    } else {
                        db.set(parts[1], parts[2]);
                    }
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

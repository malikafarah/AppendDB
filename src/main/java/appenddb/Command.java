package appenddb;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** command parsing, used by both the console and the server */
class Command {
    /** value EX seconds */
    private static final Pattern EXPIRY = Pattern.compile("(.*?)\\s+EX\\s+(-?\\d+)", Pattern.CASE_INSENSITIVE);

    /** false means exit */
    static boolean execute(String line, PrintStream out, AppendDB db) {
        if (line.isEmpty()) {
            return true;
        }
        // limit 3 so "SET city New Delhi" keeps the space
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
                        } catch (IllegalArgumentException | ArithmeticException e) { // 0, negative or way too big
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
                    // server replies are one line each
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

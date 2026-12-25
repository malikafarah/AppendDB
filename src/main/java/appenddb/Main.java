package appenddb;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Path;

/** Command-line front end: parses text and prints results. All data handling lives in AppendDB. */
public class Main {

    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        Path path = Path.of(args.length > 0 ? args[0] : "appenddb.log");
        try (AppendDB db = new AppendDB(path)) {
            if (db.discardedBytes() > 0) {
                System.err.println("WARNING: removed " + db.discardedBytes() + " damaged bytes from the end of " + path);
            }
            run(in, System.out, db);
        }
    }

    /** Reads one command per line until EXIT or end of input. Never throws on bad input. */
    static void run(BufferedReader in, PrintStream out, AppendDB db) throws IOException {
        out.println("AppendDB ready. Commands: SET key value | GET key | DEL key | COMPACT | EXIT");
        String line;
        while (true) {
            out.print("> ");
            out.flush();
            line = in.readLine();
            if (line == null) {          // end of input (Ctrl+Z / Ctrl+D / closed pipe)
                out.println();
                return;
            }
            try {
                if (!handle(line.trim(), out, db)) {
                    return;
                }
            } catch (RuntimeException e) {
                out.println("ERROR: " + e.getMessage());
            }
        }
    }

    /** Executes one line. Returns false when the program should exit. */
    private static boolean handle(String line, PrintStream out, AppendDB db) {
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
            default -> out.println("ERROR: unknown command '" + parts[0] + "'. Use SET, GET, DEL, COMPACT or EXIT.");
        }
        return true;
    }
}

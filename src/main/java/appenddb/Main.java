package appenddb;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Path;

/** Command-line front end: reads lines and hands them to Command. */
public class Main {

    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        Path path = Path.of(args.length > 0 ? args[0] : "appenddb.log");
        try (AppendDB db = new AppendDB(path)) {
            if (db.discardedBytes() > 0) {
                System.err.println("WARNING: removed " + db.discardedBytes() + " damaged bytes from the end of " + path);
            }
            run(in, System.out, db);
        } catch (IOException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Reads one command per line until EXIT or end of input. Never throws on bad input. */
    static void run(BufferedReader in, PrintStream out, AppendDB db) throws IOException {
        out.println("AppendDB ready. Commands: SET key value [EX seconds] | GET key | EXISTS key | KEYS | DEL key | COMPACT | EXIT");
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
                if (!Command.execute(line.trim(), out, db)) {
                    return;
                }
            } catch (RuntimeException e) {
                out.println("ERROR: " + e.getMessage());
            }
        }
    }
}

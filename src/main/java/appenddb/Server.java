package appenddb;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Serves one database over TCP: one command per line, UTF-8, one reply line per command.
 *
 * <p>There is no password, so it listens only on this computer (the loopback address). Each connected
 * client occupies one thread of a fixed pool; further clients wait until one leaves.
 */
public class Server implements Closeable {
    static final int MAX_LINE_BYTES = 1 << 20; // stops one client from using up all the memory
    private static final int THREADS = 16;

    private final AppendDB db;
    private final ServerSocket listener;
    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    private final Set<Socket> clients = new HashSet<>(); // guarded by itself
    private boolean closing; // guarded by clients

    /** Starts listening. Port 0 picks any free port. The caller still owns, and closes, the database. */
    Server(AppendDB db, int port) throws IOException {
        this.db = db;
        this.listener = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
    }

    int port() {
        return listener.getLocalPort();
    }

    /** Accepts clients until close() is called. */
    void serve() throws IOException {
        while (true) {
            Socket client;
            try {
                client = listener.accept();
            } catch (IOException e) {
                if (listener.isClosed()) {
                    return;
                }
                throw e;
            }
            synchronized (clients) {
                if (closing) {
                    client.close();
                } else {
                    clients.add(client);
                    pool.execute(() -> talk(client));
                }
            }
        }
    }

    private void talk(Socket client) {
        try (client) {
            InputStream in = new BufferedInputStream(client.getInputStream());
            PrintStream out = new PrintStream(client.getOutputStream(), false, StandardCharsets.UTF_8);
            String line;
            while ((line = readLine(in, out)) != null) {
                boolean stay = true;
                try {
                    stay = Command.execute(line.trim(), out, db);
                } catch (RuntimeException e) {
                    out.println("ERROR: " + e.getMessage());
                }
                // checkError flushes, and reports a client that is no longer there.
                if (out.checkError() || !stay) {
                    break;
                }
            }
        } catch (IOException e) {
            // The connection broke. Only this client is affected.
        } finally {
            synchronized (clients) {
                clients.remove(client);
            }
        }
    }

    /**
     * Returns the next complete line, or null when the client is done. A line counts only once its
     * newline arrives: if the client disconnects halfway through "SET city New Delhi", storing
     * "SET city New" would save a value nobody sent. (BufferedReader.readLine would return it.)
     */
    private static String readLine(InputStream in, PrintStream out) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                return line.toString(StandardCharsets.UTF_8); // a \r before it is trimmed later
            }
            if (line.size() == MAX_LINE_BYTES) {
                out.println("ERROR: line too long");
                out.flush();
                return null;
            }
            line.write(b);
        }
        return null;
    }

    /** Stops accepting, lets commands already running finish, and disconnects everyone. */
    @Override
    public void close() throws IOException {
        synchronized (clients) {
            closing = true;
            listener.close();
            for (Socket client : clients) {
                try {
                    client.shutdownInput(); // its next read returns end of input; replies still go out
                } catch (IOException e) {
                    // already disconnected
                }
            }
        }
        // Not shutdownNow: interrupting a thread in the middle of a file read closes the file.
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
                synchronized (clients) {
                    for (Socket client : clients) {
                        client.close(); // a client that is not reading its replies
                    }
                }
                pool.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Usage: Server [port] [log file]. Press Ctrl+C to stop. */
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 7070;
        Path path = Path.of(args.length > 1 ? args[1] : "appenddb.log");

        AppendDB db;
        try {
            db = new AppendDB(path);
        } catch (IOException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.exit(1);
            return;
        }
        Server server;
        try {
            server = new Server(db, port);
        } catch (IOException e) {
            db.close();
            throw e;
        }
        // Ctrl+C runs shutdown hooks and then ends the process, so the cleanup belongs in the hook.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (db; server) { // closed in reverse order: the server first, then the database
                System.out.println("Shutting down.");
            } catch (IOException e) {
                System.err.println("ERROR during shutdown: " + e.getMessage());
            }
        }));
        if (db.discardedBytes() > 0) {
            System.err.println("WARNING: removed " + db.discardedBytes() + " damaged bytes from the end of " + path);
        }
        System.out.println("AppendDB listening on localhost:" + server.port() + " using " + path);
        server.serve();
    }
}

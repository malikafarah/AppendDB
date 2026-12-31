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
 * Simple TCP server, one command per line, one reply per command.
 *
 * <p>No auth, so loopback only. One pool thread per client, the rest wait.
 */
public class Server implements Closeable {
    static final int MAX_LINE_BYTES = 1 << 20; // so one client can't eat all the memory
    private static final int THREADS = 16;

    private final AppendDB db;
    private final ServerSocket listener;
    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    private final Set<Socket> clients = new HashSet<>(); // lock on this set
    private boolean closing; // same lock

    /** port 0 = any free port. caller closes the db */
    Server(AppendDB db, int port) throws IOException {
        this.db = db;
        this.listener = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
    }

    int port() {
        return listener.getLocalPort();
    }

    /** accept loop */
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
                // checkError also flushes
                if (out.checkError() || !stay) {
                    break;
                }
            }
        } catch (IOException e) {
            // client dropped, ignore
        } finally {
            synchronized (clients) {
                clients.remove(client);
            }
        }
    }

    /**
     * next full line or null. we only accept it once the newline arrives, so a half sent
     * SET doesn't get saved (that's why not BufferedReader.readLine)
     */
    private static String readLine(InputStream in, PrintStream out) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                return line.toString(StandardCharsets.UTF_8); // \r gets trimmed later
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

    /** stop accepting, let running commands finish, kick clients */
    @Override
    public void close() throws IOException {
        synchronized (clients) {
            closing = true;
            listener.close();
            for (Socket client : clients) {
                try {
                    client.shutdownInput(); // they can still get replies
                } catch (IOException e) {
                    // already gone
                }
            }
        }
        // not shutdownNow, interrupting a file read closes the file
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
                synchronized (clients) {
                    for (Socket client : clients) {
                        client.close(); // client isn't reading
                    }
                }
                pool.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** usage: Server [port] [log file] */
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
        // ctrl+c only runs shutdown hooks, so clean up there
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (db; server) { // closes server first, then db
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

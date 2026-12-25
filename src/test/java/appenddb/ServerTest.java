package appenddb;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
public class ServerTest {

    @TempDir
    Path dir;
    private AppendDB db;
    private Server server;
    private Thread accepting;

    @BeforeEach
    void start() throws IOException {
        db = new AppendDB(dir.resolve("test.log"));
        server = new Server(db, 0);
        accepting = new Thread(() -> assertDoesNotThrow(server::serve));
        accepting.start();
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
        accepting.join();
        db.close();
    }

    private final class Client implements AutoCloseable {
        final Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port());
        final BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        final PrintStream out = new PrintStream(socket.getOutputStream(), true, StandardCharsets.UTF_8);

        Client() throws IOException {
        }

        String ask(String command) throws IOException {
            out.print(command + "\r\n"); // the line ending telnet sends
            out.flush();
            return in.readLine();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    @Test
    void twoClientsSeeTheSameData() throws IOException {
        try (Client a = new Client(); Client b = new Client()) {
            assertEquals("OK", a.ask("SET city नई दिल्ली"));
            assertEquals("नई दिल्ली", b.ask("GET city"));
            assertEquals("OK", b.ask("DEL city"));
            assertEquals("(not found)", a.ask("GET city"));
        }
    }

    @Test
    void halfACommandIsNotRun() throws IOException {
        try (Client a = new Client()) {
            a.out.print("SET kept yes\nSET city New");
            a.out.flush();
            a.socket.shutdownOutput(); // disconnect before the newline
            assertEquals("OK", a.in.readLine());
            assertNull(a.in.readLine()); // the server has finished with this client
        }
        assertEquals("yes", db.get("kept"));
        assertNull(db.get("city"));
    }

    @Test
    void exitEndsOnlyThatConnection() throws IOException {
        try (Client a = new Client(); Client b = new Client()) {
            assertEquals("Bye.", a.ask("EXIT"));
            assertNull(a.in.readLine());
            assertEquals("OK", b.ask("SET a 1"));
        }
    }

    @Test
    void overlongLineIsRefused() throws IOException {
        try (Client a = new Client()) {
            a.out.print("x".repeat(Server.MAX_LINE_BYTES + 1));
            a.out.flush();
            assertEquals("ERROR: line too long", a.in.readLine());
        }
    }

    @Test
    void closeDisconnectsIdleClientsAndStopsListening() throws Exception {
        try (Client a = new Client()) {
            assertEquals("OK", a.ask("SET a 1"));
            server.close();
            assertNull(a.in.readLine());
            accepting.join();
            assertThrows(IOException.class, Client::new);
        }
    }
}

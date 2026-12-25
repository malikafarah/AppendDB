package appenddb;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class ExistsAndKeysTest {
    @TempDir
    Path dir;
    private AppendDB db;

    @BeforeEach
    void open() throws IOException {
        db = new AppendDB(dir.resolve("test.log"));
    }

    @AfterEach
    void close() throws IOException {
        db.close();
    }

    private String run(String line) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Command.execute(line, new PrintStream(bytes), db);
        return bytes.toString().strip();
    }

    @Test
    void existsFollowsSetAndDelete() {
        assertFalse(db.exists("a"));
        db.set("a", "1");
        assertTrue(db.exists("a"));
        db.delete("a");
        assertFalse(db.exists("a"));
    }

    @Test
    void existsCommandRepliesAndWritesNothing() throws IOException {
        db.set("a", "1");
        long size = Files.size(dir.resolve("test.log"));
        assertEquals("true", run("EXISTS a"));
        assertEquals("false", run("exists b"));
        assertEquals("ERROR: usage: EXISTS key", run("EXISTS"));
        assertEquals(size, Files.size(dir.resolve("test.log")));
    }

    @Test
    void keysListsLiveKeys() {
        assertEquals(Set.of(), db.keys());
        db.set("a", "1");
        db.set("b", "2");
        db.set("a", "3");
        db.delete("b");
        assertEquals(Set.of("a"), db.keys());
    }

    @Test
    void changingTheReturnedSetDoesNotChangeTheDatabase() {
        db.set("a", "1");
        Set<String> keys = db.keys();
        keys.clear();
        assertTrue(db.exists("a"));
        db.set("b", "2");
        assertEquals(Set.of(), keys); // a snapshot, not a live view
    }

    @Test
    void keysComeInSortedOrder() {
        for (String key : List.of("pear", "apple", "Zebra", "fig10", "fig2", "banana")) {
            db.set(key, "v");
        }
        assertEquals(List.of("Zebra", "apple", "banana", "fig10", "fig2", "pear"), List.copyOf(db.keys()));
        assertEquals("Zebra apple banana fig10 fig2 pear", run("KEYS"));
    }

    @Test
    void keysCommandRepliesOnOneLine() {
        assertEquals("(empty)", run("KEYS"));
        db.set("a", "1");
        assertEquals("a", run("keys"));
        db.set("b", "2");
        assertEquals(Set.of("a", "b"), Set.of(run("KEYS").split(" ")));
        assertEquals("ERROR: usage: KEYS", run("KEYS a"));
    }
}

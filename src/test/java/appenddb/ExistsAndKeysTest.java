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
}

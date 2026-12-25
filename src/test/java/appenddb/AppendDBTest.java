package appenddb;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class AppendDBTest {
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

    @Test
    void setThenGetReturnsValue() {
        db.set("a", "1");
        assertEquals("1", db.get("a"));
    }

    @Test
    void getMissingKeyReturnsNull() {
        assertNull(db.get("missing"));
    }

    @Test
    void deleteReportsWhetherKeyExisted() {
        db.set("a", "1");
        assertTrue(db.delete("a"));
        assertFalse(db.delete("a"));
        assertNull(db.get("a"));
    }

    @Test
    void nullKeyIsRejected() {
        assertThrows(NullPointerException.class, () -> db.set(null, "x"));
        assertThrows(NullPointerException.class, () -> db.get(null));
        assertThrows(NullPointerException.class, () -> db.delete(null));
    }
}

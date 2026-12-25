package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/** "Restart" here means closing the database and opening the same log again. */
public class RecoveryTest {

    @TempDir
    Path dir;

    private Path log() {
        return dir.resolve("test.log");
    }

    @Test
    void dataSurvivesRestart() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            db.set("b", "2");
            db.set("a", "3");
        }
        try (AppendDB db = new AppendDB(log())) {
            assertEquals("3", db.get("a"));
            assertEquals("2", db.get("b"));
        }
    }

    @Test
    void deletedKeyStaysDeleted() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            db.delete("a");
        }
        try (AppendDB db = new AppendDB(log())) {
            assertNull(db.get("a"));
        }
    }

    @Test
    void nonAsciiCommasNewlinesAndEmptyStringsRoundTrip() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("café,city", "नई दिल्ली 🚀\nline two");
            db.set("", "");
        }
        try (AppendDB db = new AppendDB(log())) {
            assertEquals("नई दिल्ली 🚀\nline two", db.get("café,city"));
            assertEquals("", db.get(""));
        }
    }

    @Test
    void changesOnlyAppend() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
        }
        byte[] before = Files.readAllBytes(log());
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "2");
            db.delete("a");
        }
        byte[] after = Files.readAllBytes(log());
        assertTrue(after.length > before.length);
        assertArrayEquals(before, Arrays.copyOf(after, before.length));
    }

    @Test
    void incompleteRecordIsReportedAndLeftInPlace() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
        }
        Files.write(log(), new byte[] {1, 0, 0}, StandardOpenOption.APPEND);
        long size = Files.size(log());

        assertThrows(IOException.class, () -> new AppendDB(log()));
        assertEquals(size, Files.size(log()));
    }
}

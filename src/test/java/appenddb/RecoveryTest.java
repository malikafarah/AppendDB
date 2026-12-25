package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
    void writeAfterReadingAnOldValueGoesToTheEnd() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("café", "पहला 🚀");
            db.set("b", "second");
            assertEquals("पहला 🚀", db.get("café")); // leaves the file pointer near the start
            db.set("c", "third");
            assertEquals("second", db.get("b"));
            assertEquals("third", db.get("c"));
        }
        try (AppendDB db = new AppendDB(log())) {
            assertEquals(0, db.discardedBytes());
            assertEquals("पहला 🚀", db.get("café"));
            assertEquals("second", db.get("b"));
            assertEquals("third", db.get("c"));
        }
    }

    /** Writes a=1 then b=2 and returns the size of the log after the first record. */
    private int writeTwoRecords() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            int first = (int) Files.size(log());
            db.set("b", "2");
            return first;
        }
    }

    /** Opens the damaged log and checks that only a=1 is left. */
    private void assertOnlyFirstRecordSurvives(byte[] damaged, int first) throws IOException {
        Files.write(log(), damaged);
        try (AppendDB db = new AppendDB(log())) {
            assertEquals("1", db.get("a"));
            assertNull(db.get("b"));
            assertEquals(damaged.length - first, db.discardedBytes());
            assertEquals(first, Files.size(log()));
        }
    }

    @Test
    void truncationAnywhereInTheLastRecordStillOpens() throws IOException {
        int first = writeTwoRecords();
        byte[] whole = Files.readAllBytes(log());
        for (int size = first; size < whole.length; size++) {
            assertOnlyFirstRecordSurvives(Arrays.copyOf(whole, size), first);
        }
    }

    @Test
    void changingAnyByteOfTheLastRecordRejectsIt() throws IOException {
        int first = writeTwoRecords();
        byte[] whole = Files.readAllBytes(log());
        for (int i = first; i < whole.length; i++) {
            byte[] damaged = whole.clone();
            damaged[i] ^= (byte) 0xFF;
            assertOnlyFirstRecordSurvives(damaged, first);
        }
    }

    @Test
    void zeroFilledTailIsRemoved() throws IOException {
        int first = writeTwoRecords();
        byte[] whole = Files.readAllBytes(log());
        assertOnlyFirstRecordSurvives(Arrays.copyOf(Arrays.copyOf(whole, first), first + 64), first);
    }

    @Test
    void writesAfterRecoveryAreReadable() throws IOException {
        writeTwoRecords();
        byte[] whole = Files.readAllBytes(log());
        Files.write(log(), Arrays.copyOf(whole, whole.length - 3));
        try (AppendDB db = new AppendDB(log())) {
            db.set("c", "3");
        }
        try (AppendDB db = new AppendDB(log())) {
            assertEquals("1", db.get("a"));
            assertEquals("3", db.get("c"));
            assertEquals(0, db.discardedBytes());
        }
    }
}

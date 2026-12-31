package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;

/** min 10 records so tests stay small */
public class AutoCompactionTest {

    @TempDir
    Path dir;

    private Path log() {
        return dir.resolve("test.log");
    }

    private AppendDB open() throws IOException {
        return new AppendDB(log(), Clock.systemUTC(), 10);
    }

    private long size() throws IOException {
        return Files.size(log());
    }

    @Test
    void compactsOnceMoreThanHalfTheRecordsAreOutdated() throws IOException {
        try (AppendDB db = open()) {
            for (int i = 0; i < 5; i++) {
                db.set("k" + i, "v");
            }
            for (int i = 0; i < 5; i++) {
                db.set("k" + i, "w"); // 10 records, 5 dead, exactly half
            }
            long before = size();
            db.set("k0", "x"); // 11 records, 6 dead
            assertTrue(size() < before);
            assertEquals("x", db.get("k0"));
            assertEquals("w", db.get("k4"));
        }
    }

    @Test
    void deletesCountAsOutdated() throws IOException {
        try (AppendDB db = open()) {
            for (int i = 0; i < 7; i++) {
                db.set("k" + i, "v");
            }
            db.delete("k0");
            db.delete("k1");
            long before = size();
            db.delete("k2"); // 10 records, 4 live
            assertTrue(size() < before);
            assertFalse(db.exists("k2"));
            assertTrue(db.exists("k6"));
        }
    }

    @Test
    void doesNothingBelowTheMinimum() throws IOException {
        try (AppendDB db = open()) {
            long previous = size();
            for (int i = 0; i < 9; i++) {
                db.set("a", "v");
                assertTrue(size() > previous);
                previous = size();
            }
        }
    }

    @Test
    void countsRecordsAlreadyInTheLog() throws IOException {
        try (AppendDB db = open()) {
            for (int i = 0; i < 9; i++) {
                db.set("a", "v");
            }
        }
        try (AppendDB db = open()) {
            long before = size();
            db.set("a", "v");
            assertTrue(size() < before);
        }
    }

    @Test
    void aFailedAutomaticCompactionDoesNotFailTheWrite() throws IOException {
        try (AppendDB db = open()) {
            // a non-empty dir in the temp file's spot makes compaction fail
            Path blocker = Compactor.temporaryFor(log());
            Files.createDirectory(blocker);
            Files.createFile(blocker.resolve("x"));
            for (int i = 0; i < 25; i++) {
                String value = "v" + i;
                assertDoesNotThrow(() -> db.set("a", value));
            }
            assertEquals("v24", db.get("a"));
        }
    }
}

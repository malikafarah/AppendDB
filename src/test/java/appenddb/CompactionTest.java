package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class CompactionTest {

    @TempDir
    Path dir;

    private Path log() {
        return dir.resolve("test.log");
    }

    private static void assertContents(Map<String, String> expected, AppendDB db) {
        expected.forEach((key, value) -> assertEquals(value, db.get(key), key));
    }

    @Test
    void shrinksTheFileAndKeepsEveryValue() throws IOException {
        Map<String, String> expected = new HashMap<>();
        try (AppendDB db = new AppendDB(log())) {
            for (int i = 0; i < 100; i++) {
                String key = "key" + (i % 5);
                db.set(key, "मान " + i);
                expected.put(key, "मान " + i);
            }
            db.set("gone", "x");
            db.delete("gone");
            long before = Files.size(log());

            long freed = db.compact();

            assertEquals(before - Files.size(log()), freed);
            assertTrue(Files.size(log()) < before / 10);
            assertContents(expected, db);
            assertNull(db.get("gone"));
            assertFalse(Files.exists(Compactor.temporaryFor(log())));
        }
        try (AppendDB db = new AppendDB(log())) {
            assertContents(expected, db);
            assertNull(db.get("gone"));
            assertEquals(0, db.discardedBytes());
        }
    }

    @Test
    void writesAfterCompactionSurviveRestart() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            db.set("a", "2");
            db.compact();
            db.set("b", "3");
            db.compact();
            db.set("c", "4");
        }
        try (AppendDB db = new AppendDB(log())) {
            assertContents(Map.of("a", "2", "b", "3", "c", "4"), db);
        }
    }

    @Test
    void compactingAnEmptyDatabaseLeavesOnlyTheHeader() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            db.delete("a");
            db.compact();
            assertEquals(4, Files.size(log()));
        }
    }

    /** As if the power failed before the swap: the log is whole and a temporary file is lying around. */
    @Test
    void leftoverTemporaryFileIsDiscarded() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "old");
        }
        Files.copy(log(), Compactor.temporaryFor(log()));
        try (AppendDB db = new AppendDB(log())) {
            assertFalse(Files.exists(Compactor.temporaryFor(log())));
            db.delete("a");
            db.compact();
            assertNull(db.get("a"));
        }
    }

    @Test
    void failedCompactionLeavesTheDatabaseUsable() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            // A non-empty directory where the temporary file should go makes compaction fail.
            Path blocker = Compactor.temporaryFor(log());
            Files.createDirectory(blocker);
            Files.createFile(blocker.resolve("x"));

            assertThrows(RuntimeException.class, db::compact);

            db.set("b", "2");
            assertContents(Map.of("a", "1", "b", "2"), db);
        }
    }
}

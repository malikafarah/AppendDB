package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class LockTest {

    @TempDir
    Path dir;

    private Path log() {
        return dir.resolve("test.log");
    }

    @Test
    void secondOpenIsRefusedAndTouchesNothing() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            Path temporary = Files.createFile(Compactor.temporaryFor(log()));
            IOException refused = assertThrows(IOException.class, () -> new AppendDB(log()));
            assertTrue(refused.getMessage().contains("already in use"));
            assertTrue(Files.exists(temporary), "the owner's compaction file must survive");
        }
    }

    @Test
    void stillLockedAfterCompaction() throws IOException {
        try (AppendDB db = new AppendDB(log())) {
            db.set("a", "1");
            db.compact();
            assertThrows(IOException.class, () -> new AppendDB(log()));
        }
    }

    @Test
    void closingReleasesTheLock() throws IOException {
        new AppendDB(log()).close();
        new AppendDB(log()).close();
    }

    @Test
    void failedOpenReleasesTheLock() throws IOException {
        Files.writeString(log(), "not a log");
        assertThrows(IOException.class, () -> new AppendDB(log()));
        Files.delete(log());
        new AppendDB(log()).close();
    }
}

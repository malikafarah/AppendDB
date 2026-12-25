package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class ExpiryTest {
    private static final Duration MINUTE = Duration.ofSeconds(60);

    /** A clock that moves only when the test says so. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @TempDir
    Path dir;
    private final TestClock clock = new TestClock();

    private Path log() {
        return dir.resolve("test.log");
    }

    private AppendDB open() throws IOException {
        return new AppendDB(log(), clock);
    }

    private static String run(AppendDB db, String line) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Command.execute(line, new PrintStream(bytes), db);
        return bytes.toString().strip();
    }

    @Test
    void replacingAValueKeepsTheExpiry() throws IOException {
        try (AppendDB db = open()) {
            db.set("temp", "old", MINUTE);
            clock.advance(Duration.ofSeconds(20));
            assertTrue(db.replaceValue("temp", "new"));
            assertEquals(Duration.ofSeconds(40), db.timeToLive("temp"));
        }
        try (AppendDB db = open()) {
            assertEquals("new", db.get("temp"));
            assertEquals(Duration.ofSeconds(40), db.timeToLive("temp"));
        }
    }

    @Test
    void replacingAMissingOrExpiredKeyStoresNothing() throws IOException {
        try (AppendDB db = open()) {
            db.set("temp", "v", MINUTE);
            clock.advance(MINUTE);
            assertFalse(db.replaceValue("temp", "new"));
            assertFalse(db.replaceValue("absent", "new"));
            assertNull(db.get("temp"));
            assertNull(db.timeToLive("temp"));
        }
    }

    @Test
    void anExpiredKeyIsMissingEverywhere() throws IOException {
        try (AppendDB db = open()) {
            db.set("temp", "v", MINUTE);
            db.set("kept", "v");
            clock.advance(MINUTE.minusMillis(1));
            assertEquals("v", db.get("temp"));
            assertTrue(db.exists("temp"));
            assertEquals(Set.of("temp", "kept"), db.keys());

            clock.advance(Duration.ofMillis(1));
            assertNull(db.get("temp"));
            assertFalse(db.exists("temp"));
            assertEquals(Set.of("kept"), db.keys());
            assertFalse(db.delete("temp"));
        }
    }

    @Test
    void restartingDoesNotRestartTheCountdown() throws IOException {
        try (AppendDB db = open()) {
            db.set("temp", "v", MINUTE);
        }
        clock.advance(Duration.ofSeconds(59));
        try (AppendDB db = open()) {
            assertEquals("v", db.get("temp"));
        }
        clock.advance(Duration.ofSeconds(1));
        try (AppendDB db = open()) {
            assertNull(db.get("temp"));
        }
    }

    @Test
    void anExpiredValueDoesNotBringBackAnOlderOne() throws IOException {
        try (AppendDB db = open()) {
            db.set("a", "permanent");
            db.set("a", "temporary", MINUTE);
        }
        clock.advance(MINUTE);
        try (AppendDB db = open()) {
            assertNull(db.get("a"));
        }
    }

    @Test
    void aPlainSetRemovesTheExpiry() throws IOException {
        try (AppendDB db = open()) {
            db.set("a", "1", MINUTE);
            db.set("a", "2");
            clock.advance(MINUTE);
            assertEquals("2", db.get("a"));
        }
    }

    @Test
    void compactionDropsExpiredEntriesAndKeepsExpiryTimes() throws IOException {
        try (AppendDB db = open()) {
            db.set("gone", "v", MINUTE);
            db.set("later", "v", MINUTE.multipliedBy(2));
            clock.advance(MINUTE);
            db.compact();
            assertFalse(Files.readString(log(), java.nio.charset.StandardCharsets.ISO_8859_1).contains("gone"));
            assertEquals("v", db.get("later"));
        }
        clock.advance(MINUTE);
        try (AppendDB db = open()) {
            assertNull(db.get("later"));
        }
    }

    @Test
    void timeToLiveMustBePositive() throws IOException {
        try (AppendDB db = open()) {
            assertThrows(IllegalArgumentException.class, () -> db.set("a", "1", Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> db.set("a", "1", Duration.ofSeconds(-1)));
        }
    }

    @Test
    void setCommandAcceptsEx() throws IOException {
        try (AppendDB db = open()) {
            assertEquals("OK", run(db, "SET city New Delhi ex 60"));
            assertEquals("New Delhi", run(db, "GET city"));
            assertEquals("OK", run(db, "SET word EX 60")); // no value before it, so this is the value
            assertEquals("EX 60", run(db, "GET word"));
            assertEquals("OK", run(db, "SET note EX marks the spot"));
            assertEquals("EX marks the spot", run(db, "GET note"));
            assertTrue(run(db, "SET a 1 EX 0").startsWith("ERROR: "));
            assertTrue(run(db, "SET a 1 EX 99999999999999999999").startsWith("ERROR: "));
            assertTrue(run(db, "SET a 1 EX 9223372036854775807").startsWith("ERROR: "));
            assertFalse(db.exists("a"));
            clock.advance(MINUTE);
            assertEquals("(not found)", run(db, "GET city"));
        }
    }

    @Test
    void aLogWithoutTheVersionHeaderIsRefusedAndLeftAlone() throws IOException {
        byte[] oldLog = {0, 0, 0, 11, 1, 2, 3, 4, 1, 0, 0, 0, 1, 'a', 0, 0, 0, 1, '1'};
        Files.write(log(), oldLog);
        assertThrows(IOException.class, this::open);
        assertArrayEquals(oldLog, Files.readAllBytes(log()));
    }

    @Test
    void aHalfWrittenHeaderIsRewritten() throws IOException {
        Files.write(log(), new byte[] {'A', 'D'});
        try (AppendDB db = open()) {
            db.set("a", "1");
        }
        try (AppendDB db = open()) {
            assertEquals("1", db.get("a"));
        }
    }
}

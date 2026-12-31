package appenddb;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** file side of compaction */
class Compactor {

    /** same folder as the log, atomic move doesn't work across drives */
    static Path temporaryFor(Path log) {
        return log.resolveSibling(log.getFileName() + ".compact");
    }

    /**
     * copy just the live keys into the target and fsync.
     * tombstones can go too, there's no older file for them to hide
     */
    static void writeLive(Map<String, Entry> memTable, Path target, long now) throws IOException {
        // wipe any leftover, or deleted keys could come back
        Files.deleteIfExists(target);
        try (LogFile to = new LogFile(target)) {
            for (Map.Entry<String, Entry> pair : memTable.entrySet()) {
                Entry entry = pair.getValue();
                if (entry.liveAt(now)) {
                    to.appendWithoutSync(LogRecord.set(pair.getKey(), entry.value(), entry.expiresAt()));
                }
            }
            to.sync(); // sync once at the end, before the swap
        }
    }

    /** atomic swap, you get the old log or the new one */
    static void swap(Path temporary, Path log) throws IOException {
        Files.move(temporary, log, StandardCopyOption.ATOMIC_MOVE);
    }
}

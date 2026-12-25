package appenddb;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** The file work of compaction: copy the live records aside, then swap the copy in. */
class Compactor {

    /** The temporary file sits next to the log, because an atomic move cannot cross drives. */
    static Path temporaryFor(Path log) {
        return log.resolveSibling(log.getFileName() + ".compact");
    }

    /**
     * Writes one SET per live key to the target and syncs it. Old values, expired values and
     * tombstones are left behind: there is no older file in which a deleted key could reappear.
     */
    static void writeLive(Map<String, Entry> memTable, Path target, long now) throws IOException {
        // A leftover file would keep its old records, which could bring deleted keys back.
        Files.deleteIfExists(target);
        try (LogFile to = new LogFile(target)) {
            for (Map.Entry<String, Entry> pair : memTable.entrySet()) {
                Entry entry = pair.getValue();
                if (entry.liveAt(now)) {
                    to.appendWithoutSync(LogRecord.set(pair.getKey(), entry.value(), entry.expiresAt()));
                }
            }
            to.sync(); // once for the whole file, and always before it replaces the log
        }
    }

    /** Replaces the log in one step: its name refers to the old file or the new one, never a mix. */
    static void swap(Path temporary, Path log) throws IOException {
        Files.move(temporary, log, StandardCopyOption.ATOMIC_MOVE);
    }
}

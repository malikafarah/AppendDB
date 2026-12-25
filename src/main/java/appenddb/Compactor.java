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

    /** Writes one SET per live key to the target and syncs it. Deleted, old and expired values are left behind. */
    static void copyLive(Map<String, RecordPositions> index, LogFile from, Path target, long now)
            throws IOException {
        // A leftover file would keep its old records, which could bring deleted keys back.
        Files.deleteIfExists(target);
        try (LogFile to = new LogFile(target)) {
            for (Map.Entry<String, RecordPositions> entry : index.entrySet()) {
                RecordPositions where = entry.getValue();
                if (where.expiredAt(now)) {
                    continue;
                }
                String value = from.read(where); // one value in memory at a time
                to.appendWithoutSync(LogRecord.set(entry.getKey(), value, where.expiresAt()));
            }
            to.sync(); // once for the whole file, and always before it replaces the log
        }
    }

    /** Replaces the log in one step: its name refers to the old file or the new one, never a mix. */
    static void swap(Path temporary, Path log) throws IOException {
        Files.move(temporary, log, StandardCopyOption.ATOMIC_MOVE);
    }
}

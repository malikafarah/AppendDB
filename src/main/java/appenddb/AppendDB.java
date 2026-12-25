package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** A key-value store: values stay in an append-only log, and memory holds only where each one is. */
public class AppendDB implements Closeable {
    private final Map<String, RecordPositions> index = new HashMap<>();
    private final Path path;
    private LogFile log; // replaced by compact()
    private final long discardedBytes;

    /** Opens the log at the given path, creating it if needed, and rebuilds the index from it. */
    public AppendDB(Path path) throws IOException {
        this.path = path;
        // Left by an interrupted compaction. The swap never happened, so the log is still complete.
        Files.deleteIfExists(Compactor.temporaryFor(path));
        discardedBytes = open();
    }

    /** Opens the log and rebuilds the index. Returns the number of damaged bytes cut off. */
    private long open() throws IOException {
        log = new LogFile(path);
        index.clear();
        try {
            return log.replay(this::apply);
        } catch (IOException | RuntimeException e) {
            log.close();
            throw e;
        }
    }

    /**
     * Rewrites the log so that it holds only the live keys and their latest values.
     *
     * @return how many bytes smaller the log became
     */
    public long compact() {
        try {
            long before = log.size();
            Path temporary = Compactor.temporaryFor(path);
            try {
                Compactor.copyLive(index, log, temporary);
                log.close(); // Windows will not replace a file that is still open
                try {
                    Compactor.swap(temporary, path);
                } finally {
                    open(); // the new log if the swap worked, the old one if not
                }
            } finally {
                Files.deleteIfExists(temporary); // only still there if something failed
            }
            return before - log.size();
        } catch (IOException e) {
            throw new UncheckedIOException("compaction failed: " + e.getMessage(), e);
        }
    }

    /** How many damaged bytes were cut from the end of the log when it was opened. */
    public long discardedBytes() {
        return discardedBytes;
    }

    public void set(String key, String value){
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(value, "value must not be null");
        write(LogRecord.set(key, value));
    }

    public String get(String key){
        Objects.requireNonNull(key, "key must not be null");
        RecordPositions where = index.get(key);
        if (where == null) {
            return null;
        }
        try {
            return log.read(where);
        } catch (IOException e) {
            throw new UncheckedIOException("could not read from the log", e);
        }
    }

    public boolean delete(String key){
        Objects.requireNonNull(key, "key must not be null");
        if (!index.containsKey(key)) {
            return false; // nothing to remove, so nothing to log
        }
        write(LogRecord.delete(key));
        return true;
    }

    /** Log first, then memory: if the disk write fails, the index is left unchanged. */
    private void write(LogRecord record) {
        RecordPositions where;
        try {
            where = log.append(record);
        } catch (IOException e) {
            throw new UncheckedIOException("could not write to the log", e);
        }
        apply(record, where);
    }

    /** Used both for new changes and for replay, so the two cannot drift apart. */
    private void apply(LogRecord record, RecordPositions where) {
        switch (record.op()) {
            case SET -> index.put(record.key(), where);
            case DELETE -> index.remove(record.key());
        }
    }

    @Override
    public void close() throws IOException {
        log.close();
    }
}

package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** A key-value store: values stay in an append-only log, and memory holds only where each one is. */
public class AppendDB implements Closeable {
    private final Map<String, RecordPositions> index = new HashMap<>();
    private final LogFile log;
    private final long discardedBytes;

    /** Opens the log at the given path, creating it if needed, and rebuilds the index from it. */
    public AppendDB(Path path) throws IOException {
        log = new LogFile(path);
        try {
            discardedBytes = log.replay(this::apply);
        } catch (IOException | RuntimeException e) {
            log.close();
            throw e;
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

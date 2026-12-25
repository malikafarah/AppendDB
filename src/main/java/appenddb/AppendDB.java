package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A key-value store: values stay in an append-only log, and memory holds only where each one is.
 *
 * <p>Safe to share between threads. Reads run together under the read lock. Anything that changes the
 * index or the log takes the write lock and runs alone.
 */
public class AppendDB implements Closeable {
    private final Map<String, RecordPositions> index = new HashMap<>();
    private final Path path;
    private LogFile log; // replaced by compact()
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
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
        // Held throughout: no write can be missed by the copy, and no read can see the log closed.
        lock.writeLock().lock();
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
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** How many damaged bytes were cut from the end of the log when it was opened. */
    public long discardedBytes() {
        return discardedBytes;
    }

    public void set(String key, String value){
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(value, "value must not be null");
        lock.writeLock().lock();
        try {
            write(LogRecord.set(key, value));
        } finally {
            lock.writeLock().unlock();
        }
    }

    public String get(String key){
        Objects.requireNonNull(key, "key must not be null");
        // Held during the read too, so compaction cannot move the value after we look it up.
        lock.readLock().lock();
        try {
            RecordPositions where = index.get(key);
            return where == null ? null : log.read(where);
        } catch (IOException e) {
            throw new UncheckedIOException("could not read from the log", e);
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean exists(String key){
        Objects.requireNonNull(key, "key must not be null");
        lock.readLock().lock();
        try {
            return index.containsKey(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** A snapshot of the keys. It is a copy, so changing it does not change the database. */
    public Set<String> keys(){
        lock.readLock().lock();
        try {
            return new HashSet<>(index.keySet());
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean delete(String key){
        Objects.requireNonNull(key, "key must not be null");
        // One lock for check and write, or two threads could both report deleting the same key.
        lock.writeLock().lock();
        try {
            if (!index.containsKey(key)) {
                return false; // nothing to remove, so nothing to log
            }
            write(LogRecord.delete(key));
            return true;
        } finally {
            lock.writeLock().unlock();
        }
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
        lock.writeLock().lock();
        try {
            log.close();
        } finally {
            lock.writeLock().unlock();
        }
    }
}

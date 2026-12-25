package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A key-value store: values stay in an append-only log, and memory holds only where each one is.
 *
 * <p>Safe to share between threads. Reads run together under the read lock. Anything that changes the
 * index or the log takes the write lock and runs alone.
 */
public class AppendDB implements Closeable {
    /** Below this many records, rewriting the log is not worth it. */
    private static final int MIN_RECORDS_TO_COMPACT = 1000;

    private final Map<String, RecordPositions> index = new TreeMap<>(); // keeps keys sorted
    private final Path path;
    private final Clock clock;
    private LogFile log; // replaced by compact()
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final long discardedBytes;
    private final int minRecordsToCompact;
    private long records; // records in the log, live and outdated
    private long retryAt; // after a failed compaction, wait until the log has this many records

    /** Opens the log at the given path, creating it if needed, and rebuilds the index from it. */
    public AppendDB(Path path) throws IOException {
        this(path, Clock.systemUTC());
    }

    /** As above, reading the time for expiry from the given clock. */
    public AppendDB(Path path, Clock clock) throws IOException {
        this(path, clock, MIN_RECORDS_TO_COMPACT);
    }

    AppendDB(Path path, Clock clock, int minRecordsToCompact) throws IOException {
        this.minRecordsToCompact = minRecordsToCompact;
        this.path = path;
        this.clock = clock;
        // Left by an interrupted compaction. The swap never happened, so the log is still complete.
        Files.deleteIfExists(Compactor.temporaryFor(path));
        discardedBytes = open();
    }

    /** Opens the log and rebuilds the index. Returns the number of damaged bytes cut off. */
    private long open() throws IOException {
        log = new LogFile(path);
        index.clear();
        records = 0;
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
                Compactor.copyLive(index, log, temporary, clock.millis());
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
        store(key, value, LogRecord.NEVER);
    }

    /** Stores a value that stops existing once the given time has passed. */
    public void set(String key, String value, Duration timeToLive){
        if (timeToLive.isZero() || timeToLive.isNegative()) {
            throw new IllegalArgumentException("expiry time must be positive");
        }
        // The log gets the moment of expiry, not the duration, so a restart does not reset it.
        // The exact methods throw instead of wrapping around to a time in the past.
        store(key, value, Math.addExact(clock.millis(), timeToLive.toMillis()));
    }

    private void store(String key, String value, long expiresAt){
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(value, "value must not be null");
        lock.writeLock().lock();
        try {
            write(LogRecord.set(key, value, expiresAt));
        } finally {
            lock.writeLock().unlock();
        }
    }

    public String get(String key){
        Objects.requireNonNull(key, "key must not be null");
        // Held during the read too, so compaction cannot move the value after we look it up.
        lock.readLock().lock();
        try {
            RecordPositions where = live(key);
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
            return live(key) != null;
        } finally {
            lock.readLock().unlock();
        }
    }

    /** A snapshot of the keys, in sorted order. It is a copy, so changing it does not change the database. */
    public Set<String> keys(){
        lock.readLock().lock();
        try {
            long now = clock.millis();
            Set<String> keys = new LinkedHashSet<>(); // keeps the order they are added in
            index.forEach((key, where) -> {
                if (!where.expiredAt(now)) {
                    keys.add(key);
                }
            });
            return keys;
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean delete(String key){
        Objects.requireNonNull(key, "key must not be null");
        // One lock for check and write, or two threads could both report deleting the same key.
        lock.writeLock().lock();
        try {
            if (live(key) == null) {
                return false; // nothing to remove, so nothing to log
            }
            write(LogRecord.delete(key));
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** The entry for a key, or null if there is none or it has expired. Needs a lock. */
    private RecordPositions live(String key) {
        RecordPositions where = index.get(key);
        return where == null || where.expiredAt(clock.millis()) ? null : where;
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
        compactIfMostlyOutdated();
    }

    /** Runs under the write lock, which the caller of write already holds. */
    private void compactIfMostlyOutdated() {
        // Every record that is not some key's latest SET is outdated: overwritten values, deleted
        // values, and the DELETE records themselves.
        long outdated = records - index.size();
        if (records < minRecordsToCompact || records < retryAt || outdated * 2 <= records) {
            return;
        }
        try {
            compact();
            retryAt = 0;
        } catch (UncheckedIOException e) {
            // The change is already saved, so reporting an error for it would be wrong.
            System.err.println("WARNING: automatic " + e.getMessage());
            retryAt = records + minRecordsToCompact;
        }
    }

    /** Used both for new changes and for replay, so the two cannot drift apart. */
    private void apply(LogRecord record, RecordPositions where) {
        records++;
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

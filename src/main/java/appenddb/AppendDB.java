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
 * Key-value store. Writes go to the log first, then into a sorted map (the memtable) that serves reads.
 *
 * Thread safe: reads share the lock, anything that writes takes it alone.
 */
public class AppendDB implements Closeable {
    /** don't bother compacting tiny logs */
    private static final int MIN_RECORDS_TO_COMPACT = 1000;

    private final Map<String, Entry> memTable = new TreeMap<>(); // TreeMap so keys stay sorted
    private final Path path;
    private final Clock clock;
    private LogFile log; // compact() swaps this out
    private final LogLock fileLock; // held until close()
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final long discardedBytes;
    private final int minRecordsToCompact;
    private long records; // everything in the log, old stuff included
    private long liveEntries; // entries that aren't tombstones
    private long retryAt; // if compaction fails, don't retry until the log reaches this size

    /** opens (or creates) the log and replays it */
    public AppendDB(Path path) throws IOException {
        this(path, Clock.systemUTC());
    }

    /** same, but with our own clock (tests need this) */
    public AppendDB(Path path, Clock clock) throws IOException {
        this(path, clock, MIN_RECORDS_TO_COMPACT);
    }

    AppendDB(Path path, Clock clock, int minRecordsToCompact) throws IOException {
        this.minRecordsToCompact = minRecordsToCompact;
        this.path = path;
        this.clock = clock;
        // take the lock first, someone else might be using these files
        fileLock = new LogLock(path);
        boolean opened = false;
        try {
            // leftover from a compaction that died halfway. log is still fine
            Files.deleteIfExists(Compactor.temporaryFor(path));
            discardedBytes = open();
            opened = true;
        } finally {
            if (!opened) {
                fileLock.close();
            }
        }
    }

    /** replays the log, returns how many bad bytes got cut */
    private long open() throws IOException {
        log = new LogFile(path);
        memTable.clear();
        records = 0;
        liveEntries = 0;
        try {
            return log.replay(this::apply);
        } catch (IOException | RuntimeException e) {
            log.close();
            throw e;
        }
    }

    /**
     * rewrite the log with only the live keys
     * returns bytes saved
     */
    public long compact() {
        // hold it the whole time so no write slips past the copy
        lock.writeLock().lock();
        try {
            long before = log.size();
            Path temporary = Compactor.temporaryFor(path);
            try {
                Compactor.writeLive(memTable, temporary, clock.millis());
                log.close(); // windows won't replace an open file
                try {
                    Compactor.swap(temporary, path);
                } finally {
                    open(); // reopen whichever log is there now
                }
            } finally {
                Files.deleteIfExists(temporary); // only exists if something broke
            }
            return before - log.size();
        } catch (IOException e) {
            throw new UncheckedIOException("compaction failed: " + e.getMessage(), e);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** bad bytes chopped off the end on open */
    public long discardedBytes() {
        return discardedBytes;
    }

    public void set(String key, String value){
        store(key, value, LogRecord.NEVER);
    }

    /** set with a TTL */
    public void set(String key, String value, Duration timeToLive){
        if (timeToLive.isZero() || timeToLive.isNegative()) {
            throw new IllegalArgumentException("expiry time must be positive");
        }
        // log the actual expiry time, otherwise a restart resets the TTL
        // xxxExact so a huge TTL throws instead of overflowing
        store(key, value, Math.addExact(clock.millis(), timeToLive.toMillis()));
    }

    /**
     * update the value but keep the TTL
     * false if there's no such key
     */
    public boolean replaceValue(String key, String value){
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(value, "value must not be null");
        lock.writeLock().lock(); // one lock for both, so expiry can't change in between
        try {
            Entry entry = live(key);
            if (entry == null) {
                return false;
            }
            write(LogRecord.set(key, value, entry.expiresAt()));
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** time left, null if no expiry or no key */
    public Duration timeToLive(String key){
        Objects.requireNonNull(key, "key must not be null");
        lock.readLock().lock();
        try {
            Entry entry = live(key);
            return entry == null || entry.expiresAt() == LogRecord.NEVER
                    ? null : Duration.ofMillis(entry.expiresAt() - clock.millis());
        } finally {
            lock.readLock().unlock();
        }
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
        lock.readLock().lock();
        try {
            Entry entry = live(key);
            return entry == null ? null : entry.value();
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

    /** returns a copy of the keys, sorted */
    public Set<String> keys(){
        lock.readLock().lock();
        try {
            long now = clock.millis();
            Set<String> keys = new LinkedHashSet<>(); // keeps insertion order
            memTable.forEach((key, entry) -> {
                if (entry.liveAt(now)) {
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
        // check and delete under one lock, else two threads can both "delete" it
        lock.writeLock().lock();
        try {
            if (live(key) == null) {
                return false; // nothing to delete, don't log it
            }
            write(LogRecord.delete(key));
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** null if missing / deleted / expired. caller holds the lock */
    private Entry live(String key) {
        Entry entry = memTable.get(key);
        return entry != null && entry.liveAt(clock.millis()) ? entry : null;
    }

    /** log first! if the write fails the memtable stays as it was */
    private void write(LogRecord record) {
        try {
            log.append(record);
        } catch (IOException e) {
            throw new UncheckedIOException("could not write to the log", e);
        }
        apply(record);
        compactIfMostlyOutdated();
    }

    /** caller already holds the write lock */
    private void compactIfMostlyOutdated() {
        // outdated = overwritten values, deleted values and the DELETEs themselves
        long outdated = records - liveEntries;
        if (records < minRecordsToCompact || records < retryAt || outdated * 2 <= records) {
            return;
        }
        try {
            compact();
            retryAt = 0;
        } catch (UncheckedIOException e) {
            // data is already saved, so don't fail the write for this
            System.err.println("WARNING: automatic " + e.getMessage());
            retryAt = records + minRecordsToCompact;
        }
    }

    /** used by writes and replay, so they behave the same */
    private void apply(LogRecord record) {
        Entry entry = switch (record.op()) {
            case SET -> new Entry(record.value(), false, record.expiresAt());
            case DELETE -> new Entry(null, true, LogRecord.NEVER);
        };
        Entry previous = memTable.put(record.key(), entry);
        records++;
        if (previous != null && !previous.deleted()) {
            liveEntries--;
        }
        if (!entry.deleted()) {
            liveEntries++;
        }
    }

    @Override
    public void close() throws IOException {
        lock.writeLock().lock();
        try (fileLock) { // unlocks after the log closes
            log.close();
        } finally {
            lock.writeLock().unlock();
        }
    }
}

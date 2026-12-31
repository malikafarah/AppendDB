package appenddb;

/**
 * one memtable value. value == null means deleted (tombstone)
 * expiresAt is epoch millis, or LogRecord.NEVER
 */
record Entry(String value, boolean deleted, long expiresAt) {

    boolean liveAt(long now) {
        return !deleted && (expiresAt == LogRecord.NEVER || now < expiresAt);
    }
}

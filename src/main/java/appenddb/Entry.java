package appenddb;

/**
 * What the MemTable holds for a key. A deleted entry is a tombstone: it records that the key was
 * removed, which will matter once older values can sit in other files.
 *
 * @param value     the value, or null if deleted
 * @param expiresAt when the value stops existing, in milliseconds since 1970, or LogRecord.NEVER
 */
record Entry(String value, boolean deleted, long expiresAt) {

    /** True if a lookup at this time should find the value. */
    boolean liveAt(long now) {
        return !deleted && (expiresAt == LogRecord.NEVER || now < expiresAt);
    }
}

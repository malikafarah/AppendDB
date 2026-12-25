package appenddb;

/** Where a value sits in the log (first byte and number of bytes), and when it expires. */
record RecordPositions(long position, int length, long expiresAt) {

    boolean expiredAt(long now) {
        return expiresAt != LogRecord.NEVER && now >= expiresAt;
    }
}

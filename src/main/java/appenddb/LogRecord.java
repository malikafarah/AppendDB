package appenddb;

/**
 * One change to the database, as stored in the log. A DELETE has an empty value.
 *
 * @param expiresAt when the value stops existing, in milliseconds since 1970, or NEVER
 */
record LogRecord(Op op, String key, String value, long expiresAt) {
    static final long NEVER = 0;


    enum Op {
        SET(1), DELETE(2);

        /** The byte written to disk. Never change an existing code: old logs depend on it. */
        final int code;

        Op(int code) {
            this.code = code;
        }
    }

    static LogRecord set(String key, String value, long expiresAt) {
        return new LogRecord(Op.SET, key, value, expiresAt);
    }

    static LogRecord delete(String key) {
        return new LogRecord(Op.DELETE, key, "", NEVER);
    }
}

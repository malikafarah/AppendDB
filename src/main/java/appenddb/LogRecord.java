package appenddb;

/**
 * one log entry. DELETE has an empty value.
 * expiresAt: epoch millis or NEVER
 */
record LogRecord(Op op, String key, String value, long expiresAt) {
    static final long NEVER = 0;


    enum Op {
        SET(1), DELETE(2);

        /** written to disk, don't change these */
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

package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Append-only file of records. Each record is:
 *
 * <pre>
 * op (1 byte) | key length (4 bytes) | key | value length (4 bytes) | value
 * </pre>
 *
 * Lengths count UTF-8 bytes, not characters.
 */
class LogFile implements Closeable {
    private final RandomAccessFile file;

    LogFile(Path path) throws IOException {
        file = new RandomAccessFile(path.toFile(), "rw");
    }

    /** Adds one record at the end. Existing bytes are never changed. */
    void append(LogRecord record) throws IOException {
        byte[] key = record.key().getBytes(StandardCharsets.UTF_8);
        byte[] value = record.value().getBytes(StandardCharsets.UTF_8);

        long end = file.length();
        file.seek(end);
        try {
            file.writeByte(record.op().code);
            file.writeInt(key.length);
            file.write(key);
            file.writeInt(value.length);
            file.write(value);
        } catch (IOException e) {
            file.setLength(end); // drop the half-written record so later appends stay readable
            throw e;
        }
    }

    /** Passes every record to the consumer, oldest first. */
    void replay(Consumer<LogRecord> consumer) throws IOException {
        file.seek(0);
        while (file.getFilePointer() < file.length()) {
            long start = file.getFilePointer();
            int code = file.readByte();
            LogRecord.Op op = switch (code) {
                case 1 -> LogRecord.Op.SET;
                case 2 -> LogRecord.Op.DELETE;
                default -> throw corrupt(start);
            };
            String key = readString(start);
            String value = readString(start);
            consumer.accept(new LogRecord(op, key, value));
        }
    }

    private String readString(long recordStart) throws IOException {
        if (file.length() - file.getFilePointer() < Integer.BYTES) {
            throw corrupt(recordStart);
        }
        int length = file.readInt();
        // Check before allocating: a damaged length could be negative or gigabytes.
        if (length < 0 || length > file.length() - file.getFilePointer()) {
            throw corrupt(recordStart);
        }
        byte[] bytes = new byte[length];
        file.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static IOException corrupt(long offset) {
        return new IOException("corrupt or incomplete log record at byte " + offset);
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}

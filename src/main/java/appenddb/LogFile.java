package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.zip.CRC32;

/**
 * Append-only log. Starts with "ADB" + version byte, then records:
 *
 * <pre>
 * header: body length (4) , CRC32 of body (4)
 * body:   op (1) , key length (4) , key , expiry (8) , value length (4) , value
 * </pre>
 *
 * Lengths are in UTF-8 bytes, not chars.
 */
class LogFile implements Closeable {
    private static final byte[] FILE_HEADER = {'A', 'D', 'B', 2}; // v2 added expiry
    private static final int HEADER_BYTES = 2 * Integer.BYTES;
    private static final int MIN_BODY_BYTES = 1 + 2 * Integer.BYTES + Long.BYTES; // empty key and value

    private final RandomAccessFile file;

    LogFile(Path path) throws IOException {
        file = new RandomAccessFile(path.toFile(), "rw");
        try {
            checkFileHeader(path);
        } catch (IOException e) {
            file.close();
            throw e;
        }
    }

    /**
     * write the header on a new file, reject a wrong one.
     * otherwise an old format looks corrupt and gets wiped
     */
    private void checkFileHeader(Path path) throws IOException {
        byte[] found = new byte[(int) Math.min(file.length(), FILE_HEADER.length)];
        file.readFully(found);
        if (!Arrays.equals(found, 0, found.length, FILE_HEADER, 0, found.length)) {
            throw new IOException(path + " is not a version " + FILE_HEADER[3]
                    + " AppendDB log; it has been left unchanged");
        }
        if (found.length < FILE_HEADER.length) { // new file, or we died while creating it
            file.seek(0);
            file.write(FILE_HEADER);
            sync();
        }
    }

    /** append and fsync */
    void append(LogRecord record) throws IOException {
        write(record, true);
    }

    /** bulk copy, call sync() after */
    void appendWithoutSync(LogRecord record) throws IOException {
        write(record, false);
    }

    void sync() throws IOException {
        file.getFD().sync();
    }

    long size() throws IOException {
        return file.length();
    }

    private void write(LogRecord record, boolean syncNow) throws IOException {
        byte[] key = record.key().getBytes(StandardCharsets.UTF_8);
        byte[] value = record.value().getBytes(StandardCharsets.UTF_8);
        int bodyLength = MIN_BODY_BYTES + key.length + value.length;

        // build it first so it's a single write
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + bodyLength);
        buffer.position(HEADER_BYTES);
        buffer.put((byte) record.op().code);
        buffer.putInt(key.length).put(key);
        buffer.putLong(record.expiresAt());
        buffer.putInt(value.length).put(value);
        buffer.putInt(0, bodyLength);
        buffer.putInt(Integer.BYTES, checksum(buffer.array(), HEADER_BYTES, bodyLength));

        // always append
        long end = file.length();
        file.seek(end);
        try {
            file.write(buffer.array());
            if (syncNow) {
                sync(); // otherwise it might still be in the OS cache
            }
        } catch (IOException e) {
            file.setLength(end); // undo the half written record
            throw e;
        }
    }

    /**
     * replay oldest first. stops at the first bad record and truncates there.
     * returns bytes cut (0 = all good)
     */
    long replay(Consumer<LogRecord> consumer) throws IOException {
        long length = file.length();
        long good = FILE_HEADER.length;
        file.seek(good);
        while (length - good >= HEADER_BYTES) {
            int bodyLength = file.readInt();
            int expected = file.readInt();
            // check before allocating, length could be garbage
            if (bodyLength < MIN_BODY_BYTES || bodyLength > length - good - HEADER_BYTES) {
                break;
            }
            byte[] body = new byte[bodyLength];
            file.readFully(body);
            if (checksum(body, 0, bodyLength) != expected) {
                break;
            }
            LogRecord record = decode(body, good);
            good += HEADER_BYTES + bodyLength;
            consumer.accept(record);
        }
        if (good < length) {
            file.setLength(good);
            file.getFD().sync();
        }
        return length - good;
    }

    /** checksum was fine, so if this fails it isn't corruption. throw, don't truncate */
    private static LogRecord decode(byte[] body, long offset) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(body);
        try {
            int code = buffer.get();
            LogRecord.Op op = switch (code) {
                case 1 -> LogRecord.Op.SET;
                case 2 -> LogRecord.Op.DELETE;
                default -> throw unreadable(offset);
            };
            String key = readString(buffer);
            long expiresAt = buffer.getLong();
            String value = readString(buffer);
            if (buffer.hasRemaining()) {
                throw unreadable(offset);
            }
            return new LogRecord(op, key, value, expiresAt);
        } catch (BufferUnderflowException | IndexOutOfBoundsException e) {
            throw unreadable(offset);
        }
    }

    private static String readString(ByteBuffer buffer) {
        int length = buffer.getInt();
        String text = new String(buffer.array(), buffer.position(), length, StandardCharsets.UTF_8);
        buffer.position(buffer.position() + length);
        return text;
    }

    private static int checksum(byte[] bytes, int offset, int length) {
        CRC32 crc = new CRC32();
        crc.update(bytes, offset, length);
        return (int) crc.getValue();
    }

    private static IOException unreadable(long offset) {
        return new IOException("unreadable log record at byte " + offset);
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}

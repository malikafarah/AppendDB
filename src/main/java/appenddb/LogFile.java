package appenddb;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.zip.CRC32;

/**
 * Append-only file of records. The file starts with 4 bytes, "ADB" and a format version, and each
 * record after that is a header followed by a body:
 *
 * <pre>
 * header: body length (4 bytes) | CRC32 of the body (4 bytes)
 * body:   op (1 byte) | key length (4 bytes) | key | expiry (8 bytes) | value length (4 bytes) | value
 * </pre>
 *
 * Lengths count UTF-8 bytes, not characters.
 */
class LogFile implements Closeable {
    private static final byte[] FILE_HEADER = {'A', 'D', 'B', 2}; // 2 added the expiry time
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
     * Writes the header into a new file, and refuses a file that has a different one. Without this,
     * a log in another format would look damaged and be cut to nothing.
     */
    private void checkFileHeader(Path path) throws IOException {
        byte[] found = new byte[(int) Math.min(file.length(), FILE_HEADER.length)];
        file.readFully(found);
        if (!Arrays.equals(found, 0, found.length, FILE_HEADER, 0, found.length)) {
            throw new IOException(path + " is not a version " + FILE_HEADER[3]
                    + " AppendDB log; it has been left unchanged");
        }
        if (found.length < FILE_HEADER.length) { // new, or the program stopped while creating it
            file.seek(0);
            file.write(FILE_HEADER);
            sync();
        }
    }

    /**
     * Adds one record at the end and returns only once it has been synced to disk.
     *
     * @return where the record's value was written
     */
    RecordPositions append(LogRecord record) throws IOException {
        return write(record, true);
    }

    /** For bulk copying. Nothing is safe on disk until sync() is called. */
    RecordPositions appendWithoutSync(LogRecord record) throws IOException {
        return write(record, false);
    }

    void sync() throws IOException {
        file.getFD().sync();
    }

    long size() throws IOException {
        return file.length();
    }

    private RecordPositions write(LogRecord record, boolean syncNow) throws IOException {
        byte[] key = record.key().getBytes(StandardCharsets.UTF_8);
        byte[] value = record.value().getBytes(StandardCharsets.UTF_8);
        int bodyLength = MIN_BODY_BYTES + key.length + value.length;

        // Assemble the whole record in memory so it reaches the file in one write.
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + bodyLength);
        buffer.position(HEADER_BYTES);
        buffer.put((byte) record.op().code);
        buffer.putInt(key.length).put(key);
        buffer.putLong(record.expiresAt());
        buffer.putInt(value.length).put(value);
        buffer.putInt(0, bodyLength);
        buffer.putInt(Integer.BYTES, checksum(buffer.array(), HEADER_BYTES, bodyLength));

        // A read may have left the file pointer in the middle, so always seek to the end first.
        long end = file.length();
        file.seek(end);
        try {
            file.write(buffer.array());
            if (syncNow) {
                sync(); // without this the bytes may still be only in the OS cache
            }
        } catch (IOException e) {
            file.setLength(end); // drop the failed record so later appends stay readable
            throw e;
        }
        // The value is the last thing in the record.
        return new RecordPositions(end + buffer.capacity() - value.length, value.length, record.expiresAt());
    }

    /**
     * Reads one value. The position must come from append or replay.
     *
     * <p>Safe for several threads at once: each read names its own position instead of seeking the
     * file pointer they all share. It must still not overlap with a write or close.
     */
    String read(RecordPositions where) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(where.length());
        FileChannel channel = file.getChannel();
        while (buffer.hasRemaining()) { // one call may return only part of the value
            if (channel.read(buffer, where.position() + buffer.position()) < 0) {
                throw new EOFException("log ended inside a value at byte " + where.position());
            }
        }
        return new String(buffer.array(), StandardCharsets.UTF_8);
    }

    /**
     * Passes every good record to the consumer, oldest first. At the first incomplete or
     * mismatched record, cuts the file back to the end of the last good one.
     *
     * @return the number of bytes cut off, 0 for a healthy log
     */
    long replay(BiConsumer<LogRecord, RecordPositions> consumer) throws IOException {
        long length = file.length();
        long good = FILE_HEADER.length;
        file.seek(good);
        while (length - good >= HEADER_BYTES) {
            int bodyLength = file.readInt();
            int expected = file.readInt();
            // Check before allocating: a damaged length could be negative or gigabytes.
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
            int keyLength = ByteBuffer.wrap(body).getInt(1); // 1 skips the op byte
            int valueLength = bodyLength - MIN_BODY_BYTES - keyLength;
            consumer.accept(record, new RecordPositions(good - valueLength, valueLength, record.expiresAt()));
        }
        if (good < length) {
            file.setLength(good);
            file.getFD().sync();
        }
        return length - good;
    }

    /**
     * Reads a body whose checksum matched. If it still makes no sense, it was not damaged in
     * storage but written by different code, so fail instead of cutting it off.
     */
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

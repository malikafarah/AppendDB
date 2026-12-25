package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Keeps a second database from opening the same log. The lock is on a separate "name.lock" file,
 * because compaction closes and replaces the log, which would drop a lock held on the log itself.
 *
 * <p>The operating system releases the lock when the program ends, even after a crash. The empty
 * file stays behind: deleting it would let two programs each lock a different file of that name.
 */
class LogLock implements Closeable {
    private final FileChannel channel;

    LogLock(Path log) throws IOException {
        channel = FileChannel.open(log.resolveSibling(log.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        boolean locked = false;
        try {
            // null means another program holds it, the exception that this program already does
            locked = channel.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            // shortcut: on Linux and macOS, closing this second channel can drop the first one's
            // lock. Only a program that opens one log twice gets here.
        } finally {
            if (!locked) {
                channel.close();
            }
        }
        if (!locked) {
            throw new IOException(log + " is already in use by another program");
        }
    }

    /** Closing the channel releases the lock. */
    @Override
    public void close() throws IOException {
        channel.close();
    }
}

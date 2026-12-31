package appenddb;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Stops two processes opening the same log. Uses a separate .lock file since compaction replaces the log.
 *
 * <p>The OS drops the lock if we crash. Don't delete the file, two programs could end up locking different ones.
 */
class LogLock implements Closeable {
    private final FileChannel channel;

    LogLock(Path log) throws IOException {
        channel = FileChannel.open(log.resolveSibling(log.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        boolean locked = false;
        try {
            // null = another process has it, exception = we already do
            locked = channel.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            // close it here would be nice, but on linux/mac that can drop the first lock too
        } finally {
            if (!locked) {
                channel.close();
            }
        }
        if (!locked) {
            throw new IOException(log + " is already in use by another program");
        }
    }

    /** closing also unlocks */
    @Override
    public void close() throws IOException {
        channel.close();
    }
}

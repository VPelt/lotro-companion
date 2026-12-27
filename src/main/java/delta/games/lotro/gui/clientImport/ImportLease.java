package delta.games.lotro.gui.clientImport;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/** Single-flight import + forwarding lease shared by GUI and user-session worker.
 * The file is never removed: replacing it could create two independent locks.
 * OS releases the lock on process exit; no PID files or stale-lock expiry.
 */
final class ImportLease implements AutoCloseable {
  private final FileChannel channel;
  private final FileLock lock;

  private ImportLease(FileChannel channel,FileLock lock) {
    this.channel=channel;
    this.lock=lock;
  }

  static Path userPath() {
    return Path.of(System.getProperty("user.home"),".lotrocompanion","client-import.lock");
  }

  /** Empty means another invocation currently owns the lock; I/O failures fail closed. */
  static Optional<ImportLease> tryAcquire(Path path) throws IOException {
    Files.createDirectories(path.toAbsolutePath().getParent());
    FileChannel channel=FileChannel.open(path,StandardOpenOption.CREATE,StandardOpenOption.WRITE,
        LinkOption.NOFOLLOW_LINKS);
    boolean acquired=false;
    try {
      FileLock lock;
      try { lock=channel.tryLock(); }
      catch(OverlappingFileLockException busy) { return Optional.empty(); }
      if(lock==null) return Optional.empty();
      acquired=true;
      return Optional.of(new ImportLease(channel,lock));
    } finally {
      if(!acquired) channel.close();
    }
  }

  @Override public void close() throws IOException {
    try { lock.release(); }
    finally { channel.close(); }
  }
}

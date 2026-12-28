package delta.games.lotro.gui.clientImport;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single-flight import + forwarding lease shared by GUI and headless import.
 * The file is never removed: replacing it could create two independent locks.
 * OS releases the lock on process exit; no PID files or stale-lock expiry.
 */
final class ImportLease implements AutoCloseable {
  // Some operating systems release the process's locks when another channel
  // for the same file is closed. Refuse same-JVM overlap before opening it.
  private static final Set<Path> IN_PROCESS=new HashSet<>();
  private final Path path;
  private final AtomicBoolean closed=new AtomicBoolean();
  private final FileChannel channel;
  private final FileLock lock;

  private ImportLease(Path path,FileChannel channel,FileLock lock) {
    this.path=path;
    this.channel=channel;
    this.lock=lock;
  }

  static Path userPath() {
    return Paths.get(System.getProperty("user.home"),".lotrocompanion","client-import.lock");
  }

  /** Empty means another invocation currently owns the lock; I/O failures fail closed. */
  static Optional<ImportLease> tryAcquire(Path path) throws IOException {
    Path absolute=path.toAbsolutePath().normalize();
    Files.createDirectories(absolute.getParent());
    Path key=absolute.getParent().toRealPath().resolve(absolute.getFileName());
    synchronized(IN_PROCESS) {
      if(!IN_PROCESS.add(key)) return Optional.empty();
    }
    FileChannel channel=null;
    boolean acquired=false;
    try {
      channel=FileChannel.open(key,StandardOpenOption.CREATE,StandardOpenOption.WRITE,
          LinkOption.NOFOLLOW_LINKS);
      FileLock lock;
      try { lock=channel.tryLock(); }
      catch(OverlappingFileLockException busy) { return Optional.empty(); }
      if(lock==null) return Optional.empty();
      ImportLease lease=new ImportLease(key,channel,lock);
      acquired=true;
      return Optional.of(lease);
    } finally {
      if(!acquired) {
        try { if(channel!=null) channel.close(); }
        finally { synchronized(IN_PROCESS) { IN_PROCESS.remove(key); } }
      }
    }
  }

  @Override public void close() throws IOException {
    if(!closed.compareAndSet(false,true)) return;
    try {
      try { lock.release(); }
      finally { channel.close(); }
    } finally {
      synchronized(IN_PROCESS) { IN_PROCESS.remove(path); }
    }
  }
}

package delta.games.lotro.gui.clientImport;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Standalone cross-process check on the OS filesystem, without native game libraries. */
public final class ImportLeaseSelfTest {
  public static void main(String[] args) throws Exception {
    if(args.length==2) {
      Path path=Paths.get(args[1]);
      Optional<ImportLease> lease=ImportLease.tryAcquire(path);
      if("try".equals(args[0])) {
        if(lease.isPresent()) { lease.get().close(); System.exit(0); }
        System.exit(2);
      }
      if(!lease.isPresent()) System.exit(2);
      try(ImportLease held=lease.orElseThrow(IllegalStateException::new)) {
        System.out.println("LOCKED"); System.out.flush();
        Thread.sleep(30_000);
      }
      return;
    }
    Path dir=Files.createTempDirectory("companion-import-lease-test-");
    Path path=dir.resolve("client-import.lock");
    Process child=null;
    try {
      try(ImportLease held=ImportLease.tryAcquire(path).orElseThrow(IllegalStateException::new)) {
        if(ImportLease.tryAcquire(path).isPresent()) throw new AssertionError("same JVM overlap");
        child=spawn("try",path);
        if(!child.waitFor(10,TimeUnit.SECONDS)||child.exitValue()!=2)
          throw new AssertionError("second JVM not denied");
      }
      if(!Files.isRegularFile(path)) throw new AssertionError("persistent lock path missing");
      child=spawn("try",path);
      if(!child.waitFor(10,TimeUnit.SECONDS)||child.exitValue()!=0)
        throw new AssertionError("second JVM could not reacquire");
      child=spawn("hold",path);
      // The child acknowledges acquisition; only then verify denial and crash recovery.
      String line=new BufferedReader(new InputStreamReader(child.getInputStream(),StandardCharsets.UTF_8)).readLine();
      if(!"LOCKED".equals(line)) throw new AssertionError("child did not acquire");
      if(ImportLease.tryAcquire(path).isPresent()) throw new AssertionError("child lease ignored");
      child.destroyForcibly();
      if(!child.waitFor(10,TimeUnit.SECONDS)) throw new AssertionError("child did not exit");
      try(ImportLease held=ImportLease.tryAcquire(path).orElseThrow(IllegalStateException::new)) {}
      Files.createDirectory(dir.resolve("blocked"));
      try {
        ImportLease.tryAcquire(dir.resolve("blocked"));
        throw new AssertionError("directory lock path accepted");
      } catch(java.io.IOException expected) {}
      Files.delete(dir.resolve("blocked"));
      System.out.println("6 import lease scenarios passed");
    } finally {
      if(child!=null && child.isAlive()) child.destroyForcibly().waitFor(10,TimeUnit.SECONDS);
      Files.deleteIfExists(dir.resolve("blocked"));
      Files.deleteIfExists(path);
      Files.deleteIfExists(dir);
    }
  }

  private static Process spawn(String mode,Path path) throws Exception {
    return new ProcessBuilder(Paths.get(System.getProperty("java.home"),"bin","java").toString(),
        "-cp",System.getProperty("java.class.path"),ImportLeaseSelfTest.class.getName(),mode,path.toString())
        .redirectErrorStream(true).start();
  }
}

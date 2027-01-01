package delta.games.lotro.integration.mqtt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import com.sun.jna.Native;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;

/** Dedicated direct-JVM SCM service entry point, not the interactive Main.
 * SCM runs this executable against the explicitly selected Companion data home;
 * both ordinary and dedicated virtual-account installations restrict privileges
 * to SeChangeNotifyPrivilege.
 */
public final class WindowsServiceExport {
  private WindowsServiceExport() {}

  /** Standard Win32 current-process directory API; no process access or extra privilege. */
  public interface DirectoryAccess extends StdCallLibrary {
    boolean SetCurrentDirectoryW(WString directory);
    int GetCurrentDirectoryW(int capacity,char[] directory);
  }

  private static Path requiredDirectory(String property) throws IOException {
    String value=System.getProperty(property);
    if(value==null||value.trim().isEmpty()) throw new IOException("Required service directory unavailable");
    Path directory=Paths.get(value);
    if(!directory.isAbsolute()) throw new IOException("Service directory must be absolute");
    return directory.toRealPath();
  }

  private static void prepareRuntime() {
    try {
      Path runtime=requiredDirectory("lotro.service.runtime");
      Path expectedHome=requiredDirectory("lotro.service.expectedHome");
      Path home=Paths.get(System.getProperty("user.home")).toRealPath();
      if(!home.equals(expectedHome) || !Files.isDirectory(runtime.resolve("lib")) ||
          !Files.isDirectory(runtime.resolve("data")))
        throw new IOException("Service profile or runtime mismatch");
      if(!Paths.get(System.getProperty("user.dir")).toRealPath().equals(runtime))
        throw new IOException("Java runtime directory mismatch");
      // SCM starts services with a different OS current directory. Align BOTH
      // the JVM startup user.dir and the current process directory with the
      // ordinary Companion runtime. The launcher binds user.home to the build owner's
      // Companion data location; this does not change the process's Windows identity.
      DirectoryAccess nativeDirectory=Native.load("kernel32",DirectoryAccess.class);
      if(!nativeDirectory.SetCurrentDirectoryW(new WString(runtime.toString())))
        throw new IOException("Cannot set Companion service runtime directory");
      char[] buffer=new char[32768];
      int copied=nativeDirectory.GetCurrentDirectoryW(buffer.length,buffer);
      if(copied<=0 || copied>=buffer.length ||
          !Paths.get(new String(buffer,0,copied)).toRealPath().equals(runtime) ||
          !Paths.get("data").toAbsolutePath().normalize().equals(runtime.resolve("data")))
        throw new IOException("Companion service runtime directory was not confirmed");
    } catch(IOException | RuntimeException | LinkageError failure) {
      // No profile path/credentials in SCM diagnostics.
      throw new IllegalStateException("Companion service profile or runtime configuration unavailable");
    }
  }

  public static void main(String[] args) {
    if(args.length!=0) throw new IllegalArgumentException("The Companion service takes no arguments.");
    System.setProperty("java.awt.headless","true");
    NativeServiceExportCycle cycle=new NativeServiceExportCycle();
    try {
      new WindowsServiceHost(WindowsServiceControl.SERVICE_NAME,new SingleProcessServiceLoop(cycle),
          WindowsServiceExport::prepareRuntime).dispatch();
    } finally { cycle.close(); }
  }
}

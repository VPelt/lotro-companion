package delta.games.lotro.integration.mqtt;

/** Dedicated direct-JVM SCM service entry point, not the interactive Main.
 * SCM must start this executable in the same ordinary user's profile with
 * RequiredPrivileges restricted to SeChangeNotifyPrivilege.
 */
public final class WindowsServiceExport {
  private WindowsServiceExport() {}

  public static void main(String[] args) {
    if(args.length!=0) throw new IllegalArgumentException("The Companion service takes no arguments.");
    System.setProperty("java.awt.headless","true");
    NativeServiceExportCycle cycle=new NativeServiceExportCycle();
    try {
      new WindowsServiceHost(WindowsServiceControl.SERVICE_NAME,new SingleProcessServiceLoop(cycle)).dispatch();
    } finally { cycle.close(); }
  }
}

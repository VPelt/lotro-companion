package delta.games.lotro.integration.mqtt;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;

public final class WindowsServicePrivilegesSelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  private static WinNT.LUID luid(int low,int high) {
    WinNT.LUID value=new WinNT.LUID();
    value.LowPart=low; value.HighPart=high;
    return value;
  }
  private static WinNT.LUID_AND_ATTRIBUTES privilege(WinNT.LUID luid,int attributes) {
    return new WinNT.LUID_AND_ATTRIBUTES(luid,new WinDef.DWORD(attributes));
  }
  public static void main(String[] args) {
    WinNT.LUID traversal=luid(1,2), extra=luid(1,3);
    WinNT.LUID_AND_ATTRIBUTES[] none={};
    req(WindowsServicePrivileges.onlyTraversal(none,0,traversal)==WindowsServicePrivileges.State.PERMITTED,"no privileges");
    WinNT.LUID_AND_ATTRIBUTES[] one={privilege(traversal,0)};
    req(WindowsServicePrivileges.onlyTraversal(one,1,traversal)==WindowsServicePrivileges.State.PERMITTED,"traversal only");
    WinNT.LUID_AND_ATTRIBUTES[] two={privilege(traversal,2),privilege(extra,0)};
    req(WindowsServicePrivileges.onlyTraversal(two,2,traversal)==WindowsServicePrivileges.State.EXCESS_PRIVILEGE,"disabled extra is rejected");
    two[1]=privilege(extra,2);
    req(WindowsServicePrivileges.onlyTraversal(two,2,traversal)==WindowsServicePrivileges.State.EXCESS_PRIVILEGE,"enabled extra is rejected");
    req(WindowsServicePrivileges.onlyTraversal(two,3,traversal)==WindowsServicePrivileges.State.UNVERIFIED,"invalid count");
    req(WindowsServicePrivileges.onlyTraversal(two,1,null)==WindowsServicePrivileges.State.UNVERIFIED,"unknown allowed LUID");
    System.out.println("WindowsServicePrivileges: six synthetic assertions passed");
    if(Platform.isWindows()) {
      // Read-only observation of the test process token, NOT service acceptance.
      WindowsServicePrivileges.State observed=WindowsServicePrivileges.inspect();
      System.out.println("Test process token inspection: "+observed);
      req(observed!=WindowsServicePrivileges.State.UNVERIFIED,"read-only native token query");
    }
  }
}

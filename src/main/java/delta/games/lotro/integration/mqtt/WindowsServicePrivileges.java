package delta.games.lotro.integration.mqtt;

import com.sun.jna.Platform;
import com.sun.jna.Native;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;

/** Read-only verification of the dedicated SCM process token before native
 * LOTRO discovery/import. SCM RequiredPrivileges must contain only
 * SeChangeNotifyPrivilege. A disabled extra privilege is still dangerous:
 * reject if it is PRESENT, regardless of enabled attributes.
 */
final class WindowsServicePrivileges {
  enum State { PERMITTED, EXCESS_PRIVILEGE, ADMINISTRATOR, IMPERSONATING, UNVERIFIED }

  public interface AccountAccess extends StdCallLibrary {
    boolean CheckTokenMembership(WinNT.HANDLE token,WinNT.PSID sid,IntByReference member);
  }

  private WindowsServicePrivileges() {}

  static State inspect() {
    if(!Platform.isWindows()) return State.UNVERIFIED;
    try {
      Advapi32 security=Advapi32.INSTANCE;
      Kernel32 kernel=Kernel32.INSTANCE;
      WinNT.HANDLEByReference thread=new WinNT.HANDLEByReference();
      if(security.OpenThreadToken(kernel.GetCurrentThread(),WinNT.TOKEN_QUERY,true,thread)) {
        kernel.CloseHandle(thread.getValue());
        return State.IMPERSONATING; // never use a thread impersonation token
      }
      if(kernel.GetLastError()!=WinError.ERROR_NO_TOKEN) return State.UNVERIFIED;
      // RequiredPrivileges removes privileges, not enabled Administrators
      // membership. Reject an administrative service token as well.
      WinNT.PSID administrators=new WinNT.PSID(WinNT.SECURITY_MAX_SID_SIZE);
      IntByReference sidBytes=new IntByReference(WinNT.SECURITY_MAX_SID_SIZE);
      if(!security.CreateWellKnownSid(WinNT.WELL_KNOWN_SID_TYPE.WinBuiltinAdministratorsSid,null,
          administrators,sidBytes)) return State.UNVERIFIED;
      IntByReference admin=new IntByReference();
      if(!Native.load("advapi32",AccountAccess.class).CheckTokenMembership(null,administrators,admin))
        return State.UNVERIFIED;
      if(admin.getValue()!=0) return State.ADMINISTRATOR;
      WinNT.HANDLEByReference process=new WinNT.HANDLEByReference();
      if(!security.OpenProcessToken(kernel.GetCurrentProcess(),WinNT.TOKEN_QUERY,process))
        return State.UNVERIFIED;
      try {
        WinNT.LUID traversal=new WinNT.LUID();
        if(!security.LookupPrivilegeValue(null,WinNT.SE_CHANGE_NOTIFY_NAME,traversal))
          return State.UNVERIFIED;
        // A small fixed bound is sufficient for ordinary Windows privileges.
        // If GetTokenInformation cannot return the complete list, refuse startup.
        WinNT.TOKEN_PRIVILEGES held=new WinNT.TOKEN_PRIVILEGES(64);
        IntByReference bytes=new IntByReference();
        if(!security.GetTokenInformation(process.getValue(),WinNT.TOKEN_INFORMATION_CLASS.TokenPrivileges,
            held,held.size(),bytes)) return State.UNVERIFIED;
        int count=held.PrivilegeCount.intValue();
        int entrySize=new WinNT.LUID_AND_ATTRIBUTES().size();
        int headerSize=held.size()-held.Privileges.length*entrySize;
        if(count<0 || count>held.Privileges.length || bytes.getValue()<headerSize+count*entrySize ||
            bytes.getValue()>held.size()) return State.UNVERIFIED;
        return onlyTraversal(held.Privileges,count,traversal);
      } finally { kernel.CloseHandle(process.getValue()); }
    } catch(RuntimeException | LinkageError unavailable) {
      return State.UNVERIFIED;
    }
  }

  static State onlyTraversal(WinNT.LUID_AND_ATTRIBUTES[] held,int count,WinNT.LUID traversal) {
    if(held==null || traversal==null || count<0 || count>held.length) return State.UNVERIFIED;
    for(int i=0;i<count;i++) {
      if(held[i]==null || held[i].Luid==null) return State.UNVERIFIED;
      WinNT.LUID p=held[i].Luid;
      if(p.LowPart!=traversal.LowPart || p.HighPart!=traversal.HighPart)
        return State.EXCESS_PRIVILEGE;
    }
    return State.PERMITTED;
  }
}

package delta.games.lotro.integration.mqtt;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.Winsvc;

/**
 * Local SCM control for exactly the Companion export service. Uses only the
 * calling user's existing SCM/service rights. No wildcard service names, remote
 * host, installer, account/password, configuration change or command shell.
 * Reports ABSENT only for an actual nonexistent service (or non-Windows).
 */
final class WindowsServiceControl implements ServiceControl.NativeAccess {
  static final String SERVICE_NAME="LotroCompanionExport";

  @Override public ServiceControl.State query() {
    if(!Platform.isWindows()) return ServiceControl.State.ABSENT;
    try {
      Winsvc.SC_HANDLE manager=Advapi32.INSTANCE.OpenSCManager(null,null,Winsvc.SC_MANAGER_CONNECT);
      if(manager==null) return ServiceControl.State.UNAVAILABLE;
      try {
        Winsvc.SC_HANDLE service=Advapi32.INSTANCE.OpenService(manager,SERVICE_NAME,Winsvc.SERVICE_QUERY_STATUS);
        if(service==null) return Kernel32.INSTANCE.GetLastError()==WinError.ERROR_SERVICE_DOES_NOT_EXIST
            ? ServiceControl.State.ABSENT : ServiceControl.State.UNAVAILABLE;
        try { return query(service); }
        finally { Advapi32.INSTANCE.CloseServiceHandle(service); }
      } finally { Advapi32.INSTANCE.CloseServiceHandle(manager); }
    } catch(RuntimeException|LinkageError failure) {
      return ServiceControl.State.UNAVAILABLE;
    }
  }

  @Override public ServiceControl.Request request(ServiceControl.Action action) {
    if(action==null || !Platform.isWindows()) return ServiceControl.Request.UNAVAILABLE;
    try {
      Winsvc.SC_HANDLE manager=Advapi32.INSTANCE.OpenSCManager(null,null,Winsvc.SC_MANAGER_CONNECT);
      if(manager==null) return ServiceControl.Request.UNAVAILABLE;
      try {
        int rights=Winsvc.SERVICE_QUERY_STATUS|
            (action==ServiceControl.Action.START?Winsvc.SERVICE_START:Winsvc.SERVICE_STOP);
        Winsvc.SC_HANDLE service=Advapi32.INSTANCE.OpenService(manager,SERVICE_NAME,rights);
        if(service==null) return ServiceControl.Request.UNAVAILABLE;
        try {
          ServiceControl.Request decision=ServiceControl.decide(query(service),action);
          if(decision!=ServiceControl.Request.ACCEPTED) return decision;
          boolean submitted=action==ServiceControl.Action.START
              ? Advapi32.INSTANCE.StartService(service,0,null)
              : Advapi32.INSTANCE.ControlService(service,Winsvc.SERVICE_CONTROL_STOP,new Winsvc.SERVICE_STATUS());
          if(submitted) return ServiceControl.Request.ACCEPTED;
          // State may have changed since query; return only objectively observed
          // pending/already states. Never silently retry a denied request.
          ServiceControl.Request observed=ServiceControl.decide(query(service),action);
          return observed==ServiceControl.Request.ACCEPTED?ServiceControl.Request.UNAVAILABLE:observed;
        } finally { Advapi32.INSTANCE.CloseServiceHandle(service); }
      } finally { Advapi32.INSTANCE.CloseServiceHandle(manager); }
    } catch(RuntimeException|LinkageError failure) {
      return ServiceControl.Request.UNAVAILABLE;
    }
  }

  private static ServiceControl.State query(Winsvc.SC_HANDLE service) {
    Winsvc.SERVICE_STATUS status=new Winsvc.SERVICE_STATUS();
    if(!Advapi32.INSTANCE.QueryServiceStatus(service,status)) return ServiceControl.State.UNAVAILABLE;
    switch(status.dwCurrentState) {
      case Winsvc.SERVICE_STOPPED: return ServiceControl.State.STOPPED;
      case Winsvc.SERVICE_START_PENDING: return ServiceControl.State.START_PENDING;
      case Winsvc.SERVICE_RUNNING: return ServiceControl.State.RUNNING;
      case Winsvc.SERVICE_STOP_PENDING: return ServiceControl.State.STOP_PENDING;
      default: return ServiceControl.State.OTHER;
    }
  }
}

package delta.games.lotro.integration.mqtt;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.Winsvc;

/**
 * Native SCM host for a single Java process. No process creation, privilege
 * changes, GUI, installation command or game access. The caller must supply
 * the ordinary, verified headless cycle and approved service configuration.
 */
public final class WindowsServiceHost {
  private static final Logger LOG=Logger.getLogger(WindowsServiceHost.class.getName());
  private static final int STOP_WAIT_HINT_MS=60000;
  private final String serviceName;
  private final SingleProcessServiceLoop loop;
  private final Runnable startup;
  private final AtomicBoolean entered=new AtomicBoolean();
  private final Object statusLock=new Object();
  private final Winsvc.SERVICE_MAIN_FUNCTION serviceMain=this::serviceMain;
  private final Winsvc.HandlerEx handler=this::control;
  private Winsvc.SERVICE_STATUS_HANDLE statusHandle;
  private Winsvc.SERVICE_STATUS status;
  private volatile int failure;

  public WindowsServiceHost(String serviceName, SingleProcessServiceLoop loop) {
    this(serviceName,loop,()->{});
  }

  WindowsServiceHost(String serviceName,SingleProcessServiceLoop loop,Runnable startup) {
    if(serviceName==null || !serviceName.matches("[A-Za-z0-9._-]{1,128}"))
      throw new IllegalArgumentException("Invalid service name");
    this.serviceName=serviceName;
    this.loop=Objects.requireNonNull(loop);
    this.startup=Objects.requireNonNull(startup);
  }

  /** Called by the dedicated service-mode entry point; no console fallback. */
  public void dispatch() {
    if(!Platform.isWindows()) throw new UnsupportedOperationException("Windows SCM required");
    if(!entered.compareAndSet(false,true)) throw new IllegalStateException("SCM host already entered");
    Winsvc.SERVICE_TABLE_ENTRY[] table=(Winsvc.SERVICE_TABLE_ENTRY[])new Winsvc.SERVICE_TABLE_ENTRY().toArray(2);
    table[0].lpServiceName=serviceName;
    table[0].lpServiceProc=serviceMain;
    table[0].write();
    table[1].lpServiceName=null;
    table[1].lpServiceProc=null;
    table[1].write();
    if(!Advapi32.INSTANCE.StartServiceCtrlDispatcher(table))
      throw new IllegalStateException("SCM dispatcher unavailable, error "+Kernel32.INSTANCE.GetLastError());
    if(failure!=0) throw new IllegalStateException("SCM lifecycle failure, error "+failure);
  }

  private void serviceMain(int argc,Pointer argv) {
    try {
      synchronized(statusLock) {
        statusHandle=Advapi32.INSTANCE.RegisterServiceCtrlHandlerEx(serviceName,handler,null);
        if(statusHandle==null) {
          failure=Kernel32.INSTANCE.GetLastError();
          if(failure==0) failure=WinError.ERROR_GEN_FAILURE;
          loop.requestStop();
          return;
        }
        status=new Winsvc.SERVICE_STATUS();
        report(Winsvc.SERVICE_START_PENDING,0,10000,1,WinError.ERROR_SUCCESS);
        if(failure==0) {
          WindowsServicePrivileges.State privileges=WindowsServicePrivileges.inspect();
          if(privileges!=WindowsServicePrivileges.State.PERMITTED) {
            failure=WinError.ERROR_ACCESS_DENIED;
            LOG.warning("SCM service requires a verified ordinary token ("+privileges+")");
            loop.requestStop();
          }
        }
        if(failure==0 && loop.mayRun()) {
          startup.run();
          if(!loop.isStopping()) report(Winsvc.SERVICE_RUNNING,Winsvc.SERVICE_ACCEPT_STOP|Winsvc.SERVICE_ACCEPT_SHUTDOWN,0,0,WinError.ERROR_SUCCESS);
        }
      }
      if(!loop.isStopping() && failure==0) loop.run();
    } catch(RuntimeException|LinkageError failureInService) {
      failure=WinError.ERROR_GEN_FAILURE;
      LOG.warning("SCM service lifecycle failed ("+failureInService.getClass().getSimpleName()+")");
    } finally {
      loop.requestStop();
      synchronized(statusLock) {
        // Never announce STOPPED until the ordinary cycle/import lease has returned.
        if(statusHandle!=null && status!=null)
          report(Winsvc.SERVICE_STOPPED,0,0,0,failure);
      }
    }
  }

  private int control(int code,int eventType,Pointer data,Pointer context) {
    try {
      if(code==Winsvc.SERVICE_CONTROL_STOP || code==Winsvc.SERVICE_CONTROL_SHUTDOWN) {
        // Stop publication immediately, including while the import is still running.
        loop.requestStop();
        synchronized(statusLock) {
          if(statusHandle!=null && status!=null && status.dwCurrentState!=Winsvc.SERVICE_STOPPED)
            report(Winsvc.SERVICE_STOP_PENDING,0,STOP_WAIT_HINT_MS,1,WinError.ERROR_SUCCESS);
        }
        return WinError.ERROR_SUCCESS;
      }
      if(code==Winsvc.SERVICE_CONTROL_INTERROGATE) {
        synchronized(statusLock) {
          if(statusHandle!=null && status!=null && !Advapi32.INSTANCE.SetServiceStatus(statusHandle,status)) {
            failure=Kernel32.INSTANCE.GetLastError();
            if(failure==0) failure=WinError.ERROR_GEN_FAILURE;
            loop.requestStop();
            return failure;
          }
        }
        return WinError.ERROR_SUCCESS;
      }
      return WinError.ERROR_CALL_NOT_IMPLEMENTED;
    } catch(RuntimeException|LinkageError error) {
      failure=WinError.ERROR_GEN_FAILURE;
      loop.requestStop();
      return failure;
    }
  }

  /** Caller holds statusLock. No credentials or data in native status. */
  private void report(int state,int accepted,int waitHint,int checkpoint,int error) {
    status.dwServiceType=WinNT.SERVICE_WIN32_OWN_PROCESS;
    status.dwCurrentState=state;
    status.dwControlsAccepted=accepted;
    status.dwWin32ExitCode=error;
    status.dwServiceSpecificExitCode=0;
    status.dwCheckPoint=checkpoint;
    status.dwWaitHint=waitHint;
    if(!Advapi32.INSTANCE.SetServiceStatus(statusHandle,status)) {
      failure=Kernel32.INSTANCE.GetLastError();
      if(failure==0) failure=WinError.ERROR_GEN_FAILURE;
      loop.requestStop();
    }
  }
}

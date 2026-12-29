package delta.games.lotro.integration.mqtt;

import java.awt.Window;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JOptionPane;
import javax.swing.Timer;
import javax.swing.SwingWorker;
import java.util.concurrent.TimeUnit;

import delta.games.lotro.gui.clientImport.ClientImportRunner;
import delta.games.lotro.gui.clientImport.PeriodicImportSchedule;
import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;

/** GUI sync lifecycle and installed-service handoff. GUI state on EDT; native SCM I/O on a SwingWorker. */
final class PeriodicSyncService {
  private static final PeriodicSyncService INSTANCE=new PeriodicSyncService();
  private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss");
  private final PeriodicImportSchedule schedule=new PeriodicImportSchedule();
  private final List<Runnable> listeners=new ArrayList<>();
  private final Timer timer=new Timer(1000,e->tick());
  private MqttSettings settings=MqttSettings.defaults();
  private boolean initialized;
  private volatile long generation;
  private volatile String phase="Importing LOTRO…";
  private String lastOutcome="No synchronization yet.";

  private enum Owner { CHECKING, LOCAL, SERVICE, UNKNOWN }
  private Owner owner=Owner.CHECKING;
  private final ServiceLifecycle service=ServiceLifecycle.forInstalledWindowsService();
  private ServiceControl.State serviceState=ServiceControl.State.UNAVAILABLE;
  private boolean serviceWork,serviceChangePending,everService;
  private long ownerEpoch,lastServiceCheck;

  static PeriodicSyncService getInstance() { return INSTANCE; }
  private PeriodicSyncService() {}

  void initialize() {
    if(initialized) return;
    initialized=true;
    ownerEpoch++;
    owner=Owner.CHECKING;
    serviceState=ServiceControl.State.UNAVAILABLE;
    serviceWork=false;
    serviceChangePending=false;
    everService=false;
    try {
      settings=MqttSettings.load();
      if(settings.enabled) settings.validateSync();
      // Do not start a competing local timer before actual SCM absence is known.
      schedule.configure(false,settings.intervalMinutes,System.nanoTime());
    } catch(Exception ex) {
      settings=settings.withEnabled(false);
      lastOutcome="Settings could not be loaded or validated; open MQTT settings.";
    }
    timer.start();
    checkService();
  }

  void shutdown() {
    generation++;
    ownerEpoch++;
    timer.stop();
    schedule.stop();
    initialized=false;
    // Do NOT write disabled to disk: the user's selected running state survives application exit.
  }

  boolean isEnabled() { return owner==Owner.LOCAL?schedule.isArmed():owner==Owner.SERVICE&&settings.enabled; }
  boolean isBusy() { return owner==Owner.LOCAL?schedule.isBusy():serviceWork||serviceChangePending; }

  boolean isServiceOwned() { return owner==Owner.SERVICE; }
  private boolean serviceWantsStop() {
    if(serviceState==ServiceControl.State.RUNNING) return true;
    if(serviceState==ServiceControl.State.STOPPED) return false;
    return settings.enabled;
  }
  String toggleLabel() {
    if(owner==Owner.SERVICE) return serviceWantsStop()?"Stop service":"Start service";
    return isEnabled()?"Stop sync":"Start sync";
  }
  boolean canToggle() {
    if(owner==Owner.LOCAL) return isEnabled()||!schedule.isBusy();
    if(owner!=Owner.SERVICE||serviceWork||serviceChangePending) return false;
    // A persisted stop may still revoke the active import even if SCM is inaccessible.
    return serviceWantsStop()||serviceState==ServiceControl.State.STOPPED;
  }

  void addListener(Runnable listener) { listeners.add(listener); }
  void removeListener(Runnable listener) { listeners.remove(listener); }
  private void update() { for(Runnable listener:new ArrayList<>(listeners)) listener.run(); }

  /** Change the same persisted state used in the settings window and on restart. */
  void toggle(Window owner) {
    initialize();
    if(!canToggle()) return;
    boolean enable=this.owner==Owner.SERVICE?!serviceWantsStop():!isEnabled();
    if(enable) {
      try { settings.withEnabled(true).validateSync(); }
      catch(IllegalArgumentException ex) { MqttSettingsDialog.show(owner,true); return; }
    }
    try {
      MqttSettings replacement=settings.withEnabled(enable);
      replacement.save();
      settingsSaved(replacement);
    } catch(Exception ex) {
      JOptionPane.showMessageDialog(owner,"Could not save synchronization state. Previous state retained.",
          "MQTT synchronization",JOptionPane.ERROR_MESSAGE);
    }
  }

  /** Called after settings and session credentials have been successfully saved. */
  void settingsSaved(MqttSettings replacement) {
    initialize();
    generation++;
    settings=replacement;
    if(owner==Owner.LOCAL) {
      schedule.configure(settings.enabled,settings.intervalMinutes,System.nanoTime());
      lastOutcome=settings.enabled?"Waiting for next import.":"Synchronization stopped.";
    } else {
      schedule.configure(false,settings.intervalMinutes,System.nanoTime());
      serviceChangePending=true;
      checkService();
    }
    update();
  }

  /** Called on the Swing event thread before a manual import begins.
   *  A configured canonical sync forwards the same completed source as the timer.
   *  Legacy manual imports retain their existing local-only behavior.
   */
  java.util.function.Function<ClientImportRunner.Result,String> manualForwarder() {
    initialize();
    if(!settings.canonicalManualForwarding())
      return null;
    final MqttSettings snapshot=settings;
    final long revision=generation;
    return result -> forwardCompleted(result,snapshot,revision);
  }

  private String forwardCompleted(ClientImportRunner.Result result,MqttSettings snapshot,long revision) {
    HomeAssistantMqttExport.afterImport(result.character,result.world,result.startedAt,snapshot,
        ()->generation==revision);
    return HomeAssistantMqttExport.getSummary();
  }

  private void tick() {
    if(!initialized) return;
    if(owner!=Owner.LOCAL) {
      if(!serviceWork && ((owner==Owner.SERVICE&&serviceChangePending)||System.nanoTime()-lastServiceCheck>=TimeUnit.SECONDS.toNanos(3)))
        checkService();
      update();
      return;
    }
    if(schedule.isArmed()&&!schedule.isBusy()&&!ClientImportRunner.isBusy()&&
        schedule.beginIfDue(System.nanoTime())) {
      final MqttSettings snapshot=settings;
      final long revision=generation;
      phase="Importing LOTRO…";
      // Match the normal import's default scope; archive gear is deliberately never automatic.
      ImportConfiguration config=new ImportConfiguration();
      for(ExtractableElement element:ExtractableElement.values())
        config.setEnabled(element,element!=ExtractableElement.ARCHIVE_GEAR);
      boolean started=ClientImportRunner.start(null,config,null,result -> {
        phase="Forwarding "+result.character+" to MQTT…";
        return forwardCompleted(result,snapshot,revision);
      },(result,forwarded)-> {
        schedule.finish(System.nanoTime());
        if(generation==revision) {
          String time=LocalTime.now().format(CLOCK);
          lastOutcome=result.succeeded()?time+" "+result.character+" — "+
              (forwarded==null?"MQTT forwarding failed":forwarded):result.error;
        }
        if(initialized) update();
      });
      if(!started) {
        schedule.finish(System.nanoTime());
        lastOutcome="Import worker unavailable; retrying next interval.";
      }
    }
    update();
  }

  /** Fixed local service discovery/status or an explicit persisted GUI intent.
   * Native SCM and readback run off EDT. Merely opening the GUI never starts
   * or stops the service. Only proven absence at initial discovery permits
   * the ordinary interactive periodic timer.
   */
  private void checkService() {
    if(!initialized || owner==Owner.LOCAL || serviceWork) return;
    serviceWork=true;
    lastServiceCheck=System.nanoTime();
    final long epoch=ownerEpoch;
    final boolean apply=owner==Owner.SERVICE && serviceChangePending;
    final MqttSettings snapshot=settings;
    if(apply) serviceChangePending=false;
    new SwingWorker<ServiceLifecycle.Result,Void>() {
      @Override protected ServiceLifecycle.Result doInBackground() {
        return apply?service.applyPersisted(snapshot):service.observe();
      }
      @Override protected void done() {
        if(!initialized || ownerEpoch!=epoch) return;
        serviceWork=false;
        try {
          ServiceLifecycle.Result result=get();
          serviceState=result.observed;
          if(serviceState==ServiceControl.State.ABSENT && !everService) {
            owner=Owner.LOCAL;
            serviceChangePending=false;
            schedule.configure(settings.enabled,settings.intervalMinutes,System.nanoTime());
          } else if(serviceState==ServiceControl.State.ABSENT) {
            owner=Owner.UNKNOWN;
            lastOutcome="Windows service was removed. Reopen Companion to resume local synchronization.";
          } else if(serviceState==ServiceControl.State.UNAVAILABLE) {
            owner=everService?Owner.SERVICE:Owner.UNKNOWN;
            lastOutcome=apply?"Desired sync state saved; Windows service request/status unavailable.":"Windows service status unavailable.";
          } else {
            owner=Owner.SERVICE;
            everService=true;
            if(apply) {
              if(!result.persisted) lastOutcome="Settings changed before service request; review the desired sync state.";
              else if(result.confirmed()) lastOutcome="Windows service state confirmed.";
              else if(result.request==ServiceControl.Request.UNAVAILABLE) lastOutcome="Windows service request unavailable.";
              else lastOutcome="Service request submitted; waiting for actual status.";
            } else if(result.confirmed()) lastOutcome="Windows service state confirmed.";
          }
        } catch(Exception failure) {
          owner=everService?Owner.SERVICE:Owner.UNKNOWN;
          serviceState=ServiceControl.State.UNAVAILABLE;
          lastOutcome="Windows service status unavailable.";
        }
        if(owner==Owner.SERVICE && serviceChangePending) checkService();
        update();
      }
    }.execute();
  }

  String status() {
    if(owner==Owner.CHECKING) return "Checking Windows service…";
    if(owner==Owner.UNKNOWN) return lastOutcome;
    if(owner==Owner.SERVICE) {
      switch(serviceState) {
        case RUNNING: return settings.enabled?"Windows service running":"Windows service running · sync disabled";
        case STOPPED: return settings.enabled?"Windows service stopped · sync enabled":"Windows service stopped";
        case START_PENDING: return "Windows service starting…";
        case STOP_PENDING: return "Windows service stopping…";
        default: return "Windows service status unavailable";
      }
    }
    if(schedule.isBusy()) return schedule.isArmed()?phase:"Stopping — current import finishing…";
    if(!schedule.isArmed()) return "Stopped";
    long seconds=schedule.secondsUntilNext(System.nanoTime());
    if(seconds==0&&ClientImportRunner.isBusy()) return "Waiting for current manual import…";
    return lastOutcome+"  |  Next "+String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
  }

  String details() {
    if(owner!=Owner.LOCAL) return lastOutcome;
    return lastOutcome+" · "+HomeAssistantMqttExport.getLastResult();
  }
}

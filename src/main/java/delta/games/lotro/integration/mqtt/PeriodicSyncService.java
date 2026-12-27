package delta.games.lotro.integration.mqtt;

import java.awt.Window;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JOptionPane;
import javax.swing.Timer;

import delta.games.lotro.gui.clientImport.ClientImportRunner;
import delta.games.lotro.gui.clientImport.PeriodicImportSchedule;
import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;

/** Application-owned sync lifecycle; no dependency on the import dialog. All control operations run on Swing's EDT. */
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

  static PeriodicSyncService getInstance() { return INSTANCE; }
  private PeriodicSyncService() {}

  void initialize() {
    if(initialized) return;
    initialized=true;
    try {
      settings=MqttSettings.load();
      if(settings.enabled) settings.validateSync();
      schedule.configure(settings.enabled,settings.intervalMinutes,System.nanoTime());
    } catch(Exception ex) {
      settings=settings.withEnabled(false);
      lastOutcome="Settings could not be loaded or validated; open MQTT settings.";
    }
    timer.start();
  }

  void shutdown() {
    generation++;
    timer.stop();
    schedule.stop();
    initialized=false;
    // Do NOT write disabled to disk: the user's selected running state survives application exit.
  }

  boolean isEnabled() { return schedule.isArmed(); }
  boolean isBusy() { return schedule.isBusy(); }

  void addListener(Runnable listener) { listeners.add(listener); }
  void removeListener(Runnable listener) { listeners.remove(listener); }
  private void update() { for(Runnable listener:new ArrayList<>(listeners)) listener.run(); }

  /** Change the same persisted state used in the settings window and on restart. */
  void toggle(Window owner) {
    initialize();
    if(!isEnabled()) {
      try { settings.withEnabled(true).validateSync(); }
      catch(IllegalArgumentException ex) { MqttSettingsDialog.show(owner,true); return; }
    }
    try {
      MqttSettings replacement=settings.withEnabled(!isEnabled());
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
    schedule.configure(settings.enabled,settings.intervalMinutes,System.nanoTime());
    lastOutcome=settings.enabled?"Waiting for next import.":"Synchronization stopped.";
    update();
  }

  /** Called on the Swing event thread before a manual import begins.
   *  A configured canonical sync forwards the same completed source as the timer.
   *  Legacy manual imports retain their existing local-only behavior.
   */
  java.util.function.Function<ClientImportRunner.Result,String> manualForwarder() {
    initialize();
    if(!schedule.isArmed() || !settings.canonicalManualForwarding())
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

  String status() {
    if(schedule.isBusy()) return schedule.isArmed()?phase:"Stopping — current import finishing…";
    if(!schedule.isArmed()) return "Stopped";
    long seconds=schedule.secondsUntilNext(System.nanoTime());
    if(seconds==0&&ClientImportRunner.isBusy()) return "Waiting for current manual import…";
    return lastOutcome+"  |  Next "+String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
  }

  String details() {
    return lastOutcome+" · "+HomeAssistantMqttExport.getLastResult();
  }
}

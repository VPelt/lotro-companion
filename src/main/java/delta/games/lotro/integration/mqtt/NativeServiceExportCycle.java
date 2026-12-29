package delta.games.lotro.integration.mqtt;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

import delta.common.utils.l10n.LocalizedFormats;
import delta.games.lotro.LotroCore;
import delta.games.lotro.config.LotroCoreConfig;
import delta.games.lotro.dat.data.DataFacade;
import delta.games.lotro.dat.misc.Context;
import delta.games.lotro.gui.clientImport.ClientImportRunner;
import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.MemoryExtractionSession;
import delta.games.lotro.memory.extraction.extractors.MainExtractor;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;
import delta.games.lotro.memory.extraction.session.ImportSession;
import delta.games.lotro.memory.io.jna.LotroProcess;
import delta.games.lotro.memory.io.jna.WinInterface;
import delta.games.lotro.utils.cfg.ApplicationConfiguration;
import delta.games.lotro.utils.dat.DatInterface;

/** The real synchronous service-owned import/export entry, called only after
 * WindowsServiceHost verifies the restricted SCM token. Ordinary native
 * Companion APIs, existing export route and shared import lease.
 */
final class NativeServiceExportCycle implements SingleProcessServiceLoop.Cycle {
  private static final Logger LOG=Logger.getLogger(NativeServiceExportCycle.class.getName());
  private boolean contextInitialized;
  private volatile boolean coreInitialized;

  private void initializeContext() {
    if(contextInitialized) return;
    LocalizedFormats.init(ApplicationConfiguration.getInstance().getL10nConfiguration());
    Locale.setDefault(Locale.US);
    Context.init(LotroCoreConfig.getMode());
    contextInitialized=true;
  }

  private void initializeCore() {
    if(!coreInitialized) {
      // Standard Companion core initialization, under the same import lease.
      LotroCore.init();
      coreInitialized=true;
    }
  }

  void close() {
    if(coreInitialized) LotroCore.dispose();
  }

  private static final class Observed {
    final LotroProcess process;
    final NativeInWorldCharacter identity;
    Observed(LotroProcess process,NativeInWorldCharacter identity) {
      this.process=process; this.identity=identity;
    }
    boolean matches(Observed other) {
      return other!=null && process.getPID()==other.process.getPID() && identity.equals(other.identity);
    }
    boolean matches(ClientImportRunner.Result actual) {
      return actual!=null && actual.succeeded() &&
          identity.name.equals(actual.character) && identity.world.equals(actual.world);
    }
  }

  /** Count all discovered clients; never let a failed summary hide a second one. */
  private static Optional<Observed> current() {
    try { return discoverCurrent(); }
    catch(RuntimeException | LinkageError unavailable) { return Optional.empty(); }
  }

  private static Optional<Observed> discoverCurrent() {
    WinInterface discovery=new WinInterface();
    List<LotroProcess> candidates;
    try {
      candidates=discovery.findAllLotroProcesses();
    } finally { discovery.dispose(); }
    if(candidates==null || candidates.size()!=1) return Optional.empty();
    LotroProcess process=candidates.get(0);
    if(process==null) return Optional.empty();
    WinInterface memory=new WinInterface();
    try {
      if(!memory.start(process)) return Optional.empty();
      DataFacade facade=DatInterface.getInstance().getFacade();
      ImportSession summary=new ImportSession(new ImportConfiguration());
      new MainExtractor(new MemoryExtractionSession(memory,facade),summary).doItSummary();
      return NativeInWorldCharacter.fromFreshSummary(candidates.size(),summary.getData())
          .map(identity->new Observed(process,identity));
    } catch(Exception | LinkageError unavailable) {
      return Optional.empty();
    } finally { memory.dispose(); }
  }

  @Override public BackgroundExportCycle.Outcome run(BooleanSupplier active) {
    if(!active.getAsBoolean()) return BackgroundExportCycle.Outcome.STOPPED;
    try {
      MqttSettings settings=MqttSettings.load();
      if(!settings.enabled) return BackgroundExportCycle.Outcome.STOPPED;
      settings.validateSync();
      initializeContext();
      Optional<Observed> original=current();
      if(!active.getAsBoolean()) return BackgroundExportCycle.Outcome.STOPPED;
      if(!original.isPresent()) return BackgroundExportCycle.Outcome.NO_SESSION;
      Observed expected=original.get();

      // Once logout/change/ambiguity is observed this capture cannot revive.
      AtomicBoolean valid=new AtomicBoolean(true);
      BooleanSupplier stillCurrent=()->{
        if(!active.getAsBoolean() || !valid.get()) return false;
        boolean same=current().filter(expected::matches).isPresent();
        if(!same) valid.set(false);
        return same && active.getAsBoolean();
      };
      ImportConfiguration importConfig=new ImportConfiguration();
      for(ExtractableElement element:ExtractableElement.values())
        importConfig.setEnabled(element,element!=ExtractableElement.ARCHIVE_GEAR);
      AtomicReference<BackgroundExportCycle.Outcome> outcome=
          new AtomicReference<>(BackgroundExportCycle.Outcome.IMPORT_FAILED);
      ClientImportRunner.runHeadless(expected.process,importConfig,()->{
        if(!stillCurrent.getAsBoolean()) return false;
        initializeCore();
        return stillCurrent.getAsBoolean();
      },actual->{
        if(!active.getAsBoolean()) outcome.set(BackgroundExportCycle.Outcome.STOPPED);
        else if(!expected.matches(actual) || !stillCurrent.getAsBoolean())
          outcome.set(BackgroundExportCycle.Outcome.CHANGED_SESSION);
        else {
          // Existing import+export lease remains held here. No second capture,
          // offline queue or replay of an old/switching character.
          HomeAssistantMqttExport.Attempt attempt=HomeAssistantMqttExport.afterBackgroundImport(
              actual.character,actual.world,actual.startedAt,settings,stillCurrent);
          switch(attempt.outcome) {
            case PUBLISHED: outcome.set(BackgroundExportCycle.Outcome.PUBLISHED); break;
            case UNCHANGED: outcome.set(BackgroundExportCycle.Outcome.UNCHANGED); break;
            default:
              outcome.set(!active.getAsBoolean()?BackgroundExportCycle.Outcome.STOPPED:
                  !valid.get()?BackgroundExportCycle.Outcome.CHANGED_SESSION:BackgroundExportCycle.Outcome.MQTT_FAILED);
          }
        }
        return outcome.get().name();
      });
      if(!active.getAsBoolean() && outcome.get()!=BackgroundExportCycle.Outcome.PUBLISHED)
        return BackgroundExportCycle.Outcome.STOPPED;
      if(!valid.get() && outcome.get()==BackgroundExportCycle.Outcome.IMPORT_FAILED)
        return BackgroundExportCycle.Outcome.CHANGED_SESSION;
      return outcome.get();
    } catch(Exception | LinkageError failure) {
      LOG.warning("Background Companion cycle unavailable ("+failure.getClass().getSimpleName()+")");
      return BackgroundExportCycle.Outcome.IMPORT_FAILED;
    }
  }
}

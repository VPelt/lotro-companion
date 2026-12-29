package delta.games.lotro.gui.clientImport;

import java.io.File;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;

import delta.games.lotro.character.CharacterFile;
import delta.games.lotro.character.CharacterSummary;
import delta.games.lotro.character.io.xml.CharacterSummaryXMLParser;
import delta.games.lotro.dat.data.DataFacade;
import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.MemoryExtractionSession;
import delta.games.lotro.memory.extraction.extractors.MainExtractor;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;
import delta.games.lotro.memory.extraction.session.ImportSession;
import delta.games.lotro.memory.extraction.session.status.ExtractableElementStatus;
import delta.games.lotro.memory.extraction.session.status.ImportStatus;
import delta.games.lotro.memory.extraction.session.status.ImportStatusListener;
import delta.games.lotro.memory.io.LotroProcessesManager;
import delta.games.lotro.memory.io.jna.LotroProcess;
import delta.games.lotro.memory.io.jna.WinInterface;
import delta.games.lotro.utils.dat.DatInterface;

/** The ordinary Companion importer, shared by manual imports and background MQTT sync. */
public final class ClientImportRunner {
  private static final AtomicBoolean BUSY=new AtomicBoolean();
  private static final Logger LOG=Logger.getLogger(ClientImportRunner.class.getName());

  private ClientImportRunner() {}

  public static boolean isBusy() { return BUSY.get(); }

  public static final class Result {
    public final String character,world,error;
    public final long startedAt;
    // Internal diagnostic only; not part of any export or MQTT payload.
    final NativeImportEvidence nativeEvidence;
    private Result(String character,String world,long startedAt,String error,NativeImportEvidence nativeEvidence) {
      this.character=character;
      this.world=world;
      this.startedAt=startedAt;
      this.error=error;
      this.nativeEvidence=nativeEvidence;
    }
    public boolean succeeded() { return error==null; }
    static Result error(String message) { return new Result(null,null,0,message,null); }
  }

  /** A null selection requests fresh process discovery. Never guess between multiple clients. */
  static <T> T uniqueProcess(List<T> processes) {
    return processes!=null&&processes.size()==1?processes.get(0):null;
  }

  /**
   * Run everything (including optional forwarding) under the same application-wide lock.
   * Finish callbacks run on the Swing event thread, after releasing the native-import lock.
   */
  public static boolean start(LotroProcess selection,ImportConfiguration config,ImportStatusListener progress,
      Function<Result,String> afterImport,BiConsumer<Result,String> finished) {
    if(!BUSY.compareAndSet(false,true)) return false;
    Thread worker=new Thread(() -> {
      Result result=Result.error("Import failed.");
      String forwarded=null;
      try {
        Completed completed=runLocked(selection,config,progress,afterImport);
        result=completed.result;
        forwarded=completed.forwarded;
      } catch(Exception|LinkageError ex) {
        LOG.warning("Client import/sync failed ("+ex.getClass().getSimpleName()+")");
        if(result.succeeded()) forwarded="MQTT forwarding failed.";
        else result=Result.error("Cannot import the LOTRO client.");
      } finally {
        final Result completed=result;
        final String outcome=forwarded;
        BUSY.set(false);
        SwingUtilities.invokeLater(() -> finished.accept(completed,outcome));
      }
    },"LOTRO import worker");
    try { worker.start(); return true; }
    catch(RuntimeException|Error ex) {
      BUSY.set(false);
      LOG.warning("Could not start import worker ("+ex.getClass().getSimpleName()+")");
      return false;
    }
  }

  public static final class Completed {
    private final Result result;
    private final String forwarded;
    public Completed(Result result,String forwarded) {
      this.result=result;
      this.forwarded=forwarded;
    }
    public Result result() { return result; }
    public String forwarded() { return forwarded; }
  }

  /**
   * Headless entry point. Identical normal importer and forwarding callback, no event
   * thread and no GUI selection. Call only in the same ordinary user's context.
   * The returned result is never itself evidence of a still-active live session.
   */
  public static Completed runHeadless(ImportConfiguration config,Function<Result,String> afterImport) {
    return runHeadless(null,config,()->true,afterImport);
  }

  /** Service-owned selection and live identity guard, evaluated under the existing import lease. */
  public static Completed runHeadless(LotroProcess selection,ImportConfiguration config,
      java.util.function.BooleanSupplier beforeImport,Function<Result,String> afterImport) {
    java.util.Objects.requireNonNull(beforeImport);
    if(!BUSY.compareAndSet(false,true)) return new Completed(Result.error("Another import is active."),null);
    try {
      return runLocked(selection,config,null,beforeImport,afterImport);
    } catch(Exception|LinkageError ex) {
      LOG.warning("Headless import/sync failed ("+ex.getClass().getSimpleName()+")");
      return new Completed(Result.error("Cannot import or forward the LOTRO client."),null);
    } finally { BUSY.set(false); }
  }

  /** Retain the cross-process lease through optional forwarding; release before UI callback. */
  private static Completed runLocked(LotroProcess selection,ImportConfiguration config,
      ImportStatusListener progress,Function<Result,String> afterImport) throws Exception {
    return runLocked(selection,config,progress,()->true,afterImport);
  }

  private static Completed runLocked(LotroProcess selection,ImportConfiguration config,
      ImportStatusListener progress,java.util.function.BooleanSupplier beforeImport,
      Function<Result,String> afterImport) throws Exception {
    Optional<ImportLease> lease;
    try { lease=ImportLease.tryAcquire(ImportLease.userPath()); }
    catch(IOException ex) {
      LOG.warning("Cannot acquire the Companion import lease.");
      return new Completed(Result.error("Import lock unavailable."),null);
    }
    if(!lease.isPresent()) return new Completed(Result.error("Another Companion process is importing."),null);
    try(ImportLease held=lease.get()) {
      if(!beforeImport.getAsBoolean()) return new Completed(Result.error("Live character unavailable or synchronization stopped."),null);
      Result result=extract(selection,config,progress);
      String forwarded=null;
      if(result.succeeded()&&afterImport!=null) {
        try { forwarded=afterImport.apply(result); }
        catch(Exception|LinkageError ex) {
          LOG.warning("MQTT forwarding failed ("+ex.getClass().getSimpleName()+")");
          forwarded="MQTT forwarding failed.";
        }
      }
      return new Completed(result,forwarded);
    }
  }

  private static Result extract(LotroProcess selection,ImportConfiguration config,ImportStatusListener progress) throws Exception {
    DataFacade facade=DatInterface.getInstance().getFacade();
    LotroProcess process=selection;
    if(process==null) {
      List<LotroProcess> processes=new LotroProcessesManager(facade).fetchDetailedProcesses();
      if(processes==null||processes.isEmpty()) return Result.error("Waiting for LOTRO.");
      process=uniqueProcess(processes);
      if(process==null) return Result.error("Multiple LOTRO clients; waiting for one.");
    }
    WinInterface memory=new WinInterface();
    try {
      if(!memory.start(process)) return Result.error("Waiting for an accessible LOTRO client.");
      MemoryExtractionSession session=new MemoryExtractionSession(memory,facade);
      ImportSession importSession=new ImportSession(config);
      AtomicReference<String[]> completed=new AtomicReference<>();
      NativeImportEvidence.Collector evidence=new NativeImportEvidence.Collector();
      importSession.getStatus().setListener(data -> {
        if(data.getImportStatus()==ImportStatus.FINISHED)
          completed.set(new String[]{data.getCharacterName(),data.getServer()});
        else completed.set(null);
        // Snapshot the original callback statuses, without another import or memory access.
        // Diagnostic failures must never change the normal importer/export behavior.
        try {
          long observedAt=System.currentTimeMillis();
          Map<ExtractableElement,ExtractableElementStatus> groups=new EnumMap<>(ExtractableElement.class);
          for(ExtractableElement element : new ExtractableElement[] {
              ExtractableElement.QUESTS_STATUS,ExtractableElement.DEEDS_STATUS,
              ExtractableElement.BAGS,ExtractableElement.OWN_VAULT,ExtractableElement.SHARED_VAULT}) {
            groups.put(element,data.getExtractableElementStatus(element));
          }
          evidence.observe(data.getCharacterName(),data.getServer(),data.getImportStatus()==ImportStatus.FINISHED,
              observedAt,groups);
        } catch(RuntimeException|LinkageError diagnosticFailure) {
          evidence.invalidate();
        }
        if(progress!=null) progress.statusUpdate(data);
      });
      MainExtractor extractor=new MainExtractor(session,importSession);
      long startedAt=System.currentTimeMillis();
      evidence.started(startedAt);
      extractor.doIt();
      String[] identity=completed.get();
      if(identity==null||identity[0]==null||identity[0].trim().isEmpty()||
          identity[1]==null||identity[1].trim().isEmpty())
        return Result.error("No completed character import; waiting/retrying.");
      NativeImportEvidence nativeEvidence=null;
      try {
        // The completed normal import selected this exact toon. Consult only its existing
        // Companion summary (no new native extraction and no source XML changes).
        CharacterFile toon=importSession.getData().getCurrentToon();
        File summaryFile=toon!=null?new File(toon.getRootDir(),"summary.xml"):null;
        // CharacterFile.getSummary() can create a missing summary; use the upstream
        // read-only parser instead and require a summary refreshed by this import.
        CharacterSummary summary=summaryFile!=null && summaryFile.isFile() &&
            summaryFile.lastModified()>=startedAt
            ?new CharacterSummaryXMLParser().parseXML(summaryFile):null;
        if(summary!=null && summary.getId()!=null) {
          nativeEvidence=evidence.snapshot(identity[0],identity[1],importSession.getData().getServer(),
              summary.getName(),summary.getServer(),summary.getId().asPersistedString());
        }
      } catch(RuntimeException|LinkageError diagnosticFailure) {
        // Fail closed on missing/conflicting identity, without affecting the existing Result.
      }
      return new Result(identity[0],identity[1],startedAt,null,nativeEvidence);
    } finally { memory.dispose(); }
  }
}

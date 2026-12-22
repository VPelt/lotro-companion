package delta.games.lotro.gui.clientImport;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;

import delta.games.lotro.dat.data.DataFacade;
import delta.games.lotro.memory.extraction.MemoryExtractionSession;
import delta.games.lotro.memory.extraction.extractors.MainExtractor;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;
import delta.games.lotro.memory.extraction.session.ImportSession;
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
    private Result(String character,String world,long startedAt,String error) {
      this.character=character;
      this.world=world;
      this.startedAt=startedAt;
      this.error=error;
    }
    public boolean succeeded() { return error==null; }
    static Result error(String message) { return new Result(null,null,0,message); }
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
        result=extract(selection,config,progress);
        if(result.succeeded()&&afterImport!=null) forwarded=afterImport.apply(result);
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
    if(!memory.start(process)) return Result.error("Waiting for an accessible LOTRO client.");
    MemoryExtractionSession session=new MemoryExtractionSession(memory,facade);
    ImportSession importSession=new ImportSession(config);
    AtomicReference<String[]> completed=new AtomicReference<>();
    importSession.getStatus().setListener(data -> {
      if(data.getImportStatus()==ImportStatus.FINISHED)
        completed.set(new String[]{data.getCharacterName(),data.getServer()});
      else completed.set(null);
      if(progress!=null) progress.statusUpdate(data);
    });
    MainExtractor extractor=new MainExtractor(session,importSession);
    long startedAt=System.currentTimeMillis();
    extractor.doIt();
    String[] identity=completed.get();
    if(identity==null||identity[0]==null||identity[0].trim().isEmpty()||
        identity[1]==null||identity[1].trim().isEmpty())
      return Result.error("No completed character import; waiting/retrying.");
    return new Result(identity[0],identity[1],startedAt,null);
  }
}

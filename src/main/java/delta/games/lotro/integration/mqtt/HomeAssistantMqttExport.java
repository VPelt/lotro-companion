package delta.games.lotro.integration.mqtt;

import delta.games.lotro.character.CharactersManager;
import delta.games.lotro.character.CharacterFile;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.logging.Logger;

/** Optional, one-way export after the regular Companion import completes. */
public final class HomeAssistantMqttExport {
  private static final Logger LOG=Logger.getLogger(HomeAssistantMqttExport.class.getName());
  private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
  private static volatile ExportResult lastResult=new ExportResult("Not exported","No export attempted in this session.");

  private static final class ExportResult {
    final String summary,details;
    ExportResult(String summary,String details) { this.summary=summary; this.details=details; }
  }

  public enum Outcome { PUBLISHED, UNCHANGED, SKIPPED, FAILED }

  /** The result of forwarding one completed import. */
  public static final class Attempt {
    public final Outcome outcome;
    final boolean retryable;
    final boolean deferRemaining;
    private Attempt(Outcome outcome) { this(outcome,false,false); }
    private Attempt(Outcome outcome,boolean retryable,boolean deferRemaining) {
      this.outcome=outcome; this.retryable=retryable; this.deferRemaining=deferRemaining;
    }
  }

  private static Attempt failed(Outcome outcome) { return new Attempt(outcome); }
  private static Attempt failedPublication(Exception failure) {
    boolean retryable=MqttTransport.retryablePublicationFailure(failure);
    // Application confirmation is per observation. Do not let one unconfirmed
    // character prevent a separate saved character from getting its own ACK.
    return new Attempt(Outcome.FAILED,retryable,
        retryable&&!MqttTransport.applicationConfirmationFailure(failure));
  }

  private HomeAssistantMqttExport() {}

  /** Snapshot of the last attempt; a short-lived connection is not a permanent online status. */
  public static String getLastResult() { return lastResult.details; }
  public static String getSummary() { return lastResult.summary; }
  public static String getStatusTooltip() {
    return "<html>"+getLastResult().replace("&","&amp;").replace("<","&lt;")
        .replace(">","&gt;").replace("\n","<br>")+"</html>";
  }

  private static String formatGroupStatus(Map<String,String> groups) {
    StringBuilder text=new StringBuilder();
    for(Map.Entry<String,String> group:groups.entrySet())
      text.append("\n").append(group.getKey()).append(": ").append(group.getValue());
    return text.toString();
  }

  private static void report(String summary,String text) {
    lastResult=new ExportResult(summary,TIME.format(Instant.now())+" — "+text);
  }

  /** Existing manual import entry point; no new dialog or export format. */
  public static java.util.function.Function<delta.games.lotro.gui.clientImport.ClientImportRunner.Result,String>
      manualForwarder() {
    return PeriodicSyncService.getInstance().manualForwarder();
  }

  /** Forward only fresh files from the actual identity supplied by the normal importer. */
  static synchronized Attempt afterImport(String character,String world,long startedAt,MqttSettings expected,
                                           java.util.function.BooleanSupplier stillCurrent) {
    return afterImport(character,world,startedAt,expected,stillCurrent,MqttSessionCredentials::resolve,false,null);
  }

  /** Normal-user service only. The caller must supply a positively proven live session
   * guard that remains true for this completed import identity; no worker is enabled here.
   */
  static synchronized Attempt afterBackgroundImport(String character,String world,long startedAt,
      MqttSettings expected,java.util.function.BooleanSupplier stillCurrent) {
    return afterImport(character,world,startedAt,expected,
        ServiceRunIntent.captureGuard(expected,stillCurrent),MqttSessionCredentials::resolveBackground,true,null);
  }

  /** Persist an authentic local export under the successful native import lease, before MQTT I/O. */
  static synchronized boolean saveBackgroundImport(String character,String world,long startedAt,MqttSettings expected,
      java.util.function.BooleanSupplier stillCurrent,PendingCharacterExports queue) throws Exception {
    java.util.function.BooleanSupplier guard=ServiceRunIntent.captureGuard(expected,stillCurrent);
    if(!guard.getAsBoolean()||!MqttSettings.validIdentity(character,world))return false;
    CharacterFile toon=CharactersManager.getInstance().getToonById(world,character);
    if(toon==null||!character.equalsIgnoreCase(toon.getName())||!world.equalsIgnoreCase(toon.getServerName()))
      return false;
    Path root=toon.getRootDir().toPath().toRealPath();
    List<PendingCharacterExports.FileSnapshot> snapshots=new ArrayList<>();
    int baseCount=CompanionSnapshot.GROUPS.length;
    int total=baseCount+(expected.extended?CompanionSnapshot.EXTRA_GROUPS.length:0);
    for(int i=0;i<total;i++) {
      String group=i<baseCount?CompanionSnapshot.GROUPS[i]:CompanionSnapshot.EXTRA_GROUPS[i-baseCount];
      String filename=i<baseCount?CompanionSnapshot.FILES[i]:CompanionSnapshot.EXTRA_FILES[i-baseCount];
      try {
        Path file=root.resolve(filename);
        if(!Files.isRegularFile(file)||!file.toRealPath().getParent().equals(root))continue;
        FileTime modified=Files.getLastModifiedTime(file);
        if(modified.toMillis()<startedAt)continue;
        byte[] xml=readBounded(file);
        if(!modified.equals(Files.getLastModifiedTime(file)))
          throw new java.io.IOException("Fresh export changed during capture");
        snapshots.add(new PendingCharacterExports.FileSnapshot(group,modified.toInstant(),xml));
      } catch(Exception failure) {
        // This capture is incomplete. Do not replace an earlier pending set.
        throw new java.io.IOException("Cannot capture fresh "+group+" export",failure);
      }
    }
    if(snapshots.isEmpty()||!guard.getAsBoolean())return false;
    return queue.save(new PendingCharacterExports.Batch(world,character,PendingCharacterExports.route(expected),
        startedAt,Instant.now(),snapshots),guard);
  }

  /** Send previously captured exact files without live-character access.
   * Service run intent and unchanged destination are still required. */
  static synchronized Attempt sendPendingBackground(PendingCharacterExports.Batch batch,MqttSettings expected,
      java.util.function.BooleanSupplier active) {
    return afterImport(batch.character,batch.world,batch.startedAt,expected,
        ServiceRunIntent.captureGuard(expected,active),MqttSessionCredentials::resolveBackground,true,batch);
  }

  private static Attempt afterImport(String character,String world,long startedAt,MqttSettings expected,
      java.util.function.BooleanSupplier stillCurrent,
      java.util.function.Function<MqttSettings,char[]> resolvePassword,boolean background,
      PendingCharacterExports.Batch queued) {
    int[] published={0};
    Map<String,String> groupStatus=new LinkedHashMap<>();
    char[] password=new char[0];
    try {
      MqttSettings config=MqttSettings.load();
      if(!config.enabled||!config.sameConfiguration(expected)||!stillCurrent.getAsBoolean()) {
        report("Skipped","Synchronization was stopped or settings changed during import.");
        return failed(Outcome.SKIPPED);
      }
      config.validateSync();
      if(!MqttSettings.validIdentity(character,world)) {
        report("Skipped","Import did not identify a valid character and world.");
        return failed(Outcome.SKIPPED);
      }
      CharacterFile toon=null;
      if(queued!=null) {
        if(!PendingCharacterExports.route(config).equals(queued.route))return failed(Outcome.SKIPPED);
      } else {
        toon=CharactersManager.getInstance().getToonById(world,character);
        if(toon==null||!character.equalsIgnoreCase(toon.getName())||
            !world.equalsIgnoreCase(toon.getServerName())) {
          report("Skipped","Skipped: imported character not found.");
          LOG.warning("MQTT export skipped: imported character not found");
          return failed(Outcome.SKIPPED);
        }
      }

      boolean canonical=config.exportProfile.equals("canonical");
      if(canonical&&config.canonical.subject(world,character)==null) {
        report("Skipped","Character/world is not in the approved canonical identity crosswalk; no publication.");
        return failed(Outcome.SKIPPED);
      }
      Path root=queued==null?toon.getRootDir().toPath().toRealPath():null;
      Map<String,byte[]> payloads=new LinkedHashMap<>();
      List<CanonicalObservation> observations=new ArrayList<>();
      List<String> observationGroups=new ArrayList<>();
      Map<String,Integer> groupMessages=new LinkedHashMap<>(),groupConfirmed=new LinkedHashMap<>();
      Map<String,String> groupWarning=new LinkedHashMap<>();
      int[] canonicalConfirmed={0};
      int baseCount=CompanionSnapshot.GROUPS.length;
      int total=baseCount+(config.extended?CompanionSnapshot.EXTRA_GROUPS.length:0);
      for(int i=0;i<total;i++) {
        String group=i<baseCount?CompanionSnapshot.GROUPS[i]:CompanionSnapshot.EXTRA_GROUPS[i-baseCount];
        String filename=i<baseCount?CompanionSnapshot.FILES[i]:CompanionSnapshot.EXTRA_FILES[i-baseCount];
        try {
          FileTime modified;
          byte[] xml;
          if(queued!=null) {
            PendingCharacterExports.FileSnapshot saved=queued.snapshots.get(group);
            if(saved==null){groupStatus.put(group,"not captured");continue;}
            modified=FileTime.from(saved.modifiedAt);
            xml=saved.bytes();
          } else {
            Path file=root.resolve(filename);
            if(!Files.isRegularFile(file)||!file.toRealPath().getParent().equals(root)) {
              groupStatus.put(group,"missing or not local");
              continue;
            }
            modified=Files.getLastModifiedTime(file);
            if(modified.toMillis()<startedAt) {
              groupStatus.put(group,"not freshly imported");
              continue;
            }
            xml=readBounded(file);
            if(!modified.equals(Files.getLastModifiedTime(file))) throw new IllegalStateException("File changed during read");
          }
          ZoneId observedZone=queued==null?ZoneId.systemDefault():ZoneId.of(queued.zone);
          String date=modified.toInstant().atZone(observedZone).toLocalDate().toString();
          if(canonical) {
            Instant sentAt=Instant.now(),exportAt=queued==null?sentAt:queued.capturedAt;
            CanonicalObservation.Result result=CanonicalObservation.convert(config.canonical,group,xml,character,world,
                Instant.ofEpochMilli(startedAt),modified.toInstant(),exportAt,sentAt,observedZone);
            if(observations.size()+result.messages.size()>CanonicalObservation.MAX_MESSAGES)
              throw new IllegalArgumentException("Canonical batch exceeds limit");
            if(result.messages.isEmpty()) {
              groupStatus.put(group,"no safely mapped facts; "+result.withheld+" withheld");
              continue;
            }
            groupMessages.put(group,result.messages.size());
            groupConfirmed.put(group,0);
            if(result.withheld>0) groupWarning.put(group,result.withheld+" unmapped/unknown source rows withheld");
            observations.addAll(result.messages);
            for(int n=0;n<result.messages.size();n++) observationGroups.add(group);
          } else payloads.put(MqttSettings.topicRoot(character)+group,CompanionSnapshot.convert(group,xml,character,date));
          groupStatus.put(group,"ready");
        } catch(Exception e) {
          groupStatus.put(group,"invalid or over limit");
          LOG.warning("MQTT export skipped invalid "+group+" snapshot ("+e.getClass().getSimpleName()+")");
        }
      }
      // A truly invalid captured group must not disappear merely because the
      // remaining groups were accepted. Preserve this exact pending set until
      // a subsequent authentic capture replaces it. Normal withheld/unknown
      // rows are not conversion failures. Do not retry permanent conversion
      // errors on the short broker-recovery cadence.
      boolean incompletePending=queued!=null&&groupStatus.containsValue("invalid or over limit");
      if(payloads.isEmpty()&&observations.isEmpty()) {
        report(groupStatus.containsValue("invalid or over limit")?"No usable snapshots":"No changes",
            "No usable freshly written snapshots; previous MQTT state kept."+formatGroupStatus(groupStatus));
        LOG.info("MQTT export: no freshly written snapshots");
        return new Attempt(Outcome.UNCHANGED);
      }
      if(!stillCurrent.getAsBoolean()||!config.sameConfiguration(MqttSettings.load())) {
        report("Skipped","Synchronization stopped or settings changed; no publication.");
        return failed(Outcome.SKIPPED);
      }
      password=resolvePassword.apply(config);
      if(canonical) {
        report("Forwarding…","Waiting for canonical writer confirmations on "+observations.size()+" observation(s).");
        try {
          MqttTransport.sendCanonical(config,password,observations,stillCurrent,(index,status)-> {
            String group=observationGroups.get(index);
            if("accepted".equals(status)||"unchanged".equals(status)) {
              canonicalConfirmed[0]++;
              int count=groupConfirmed.merge(group,1,Integer::sum);
              if(count==groupMessages.get(group))
                groupStatus.put(group,"confirmed"+(groupWarning.containsKey(group)?"; "+groupWarning.get(group):""));
              else if(groupStatus.get(group).startsWith("ready")) groupStatus.put(group,"ready; partial acknowledgements");
            } else {
              groupStatus.put(group,"not confirmed ("+status+")");
            }
          },background);
        } catch(Exception e) {
          groupStatus.replaceAll((g,status)->status.startsWith("ready")?"not fully confirmed":status);
          report("Canonical forwarding incomplete","Confirmed "+canonicalConfirmed[0]+"/"+observations.size()+
              " observation(s). "+MqttTransport.describe(e)+formatGroupStatus(groupStatus));
          LOG.warning("Canonical MQTT export incomplete; normal import unaffected");
          return failedPublication(e);
        }
        boolean all=canonicalConfirmed[0]==observations.size()&&!incompletePending;
        report(all?"Canonical confirmed":"Canonical incomplete","Confirmed "+canonicalConfirmed[0]+"/"+observations.size()+
            " observation(s) by the canonical writer. Partial/withheld groups are not complete."+
            (incompletePending?" Pending set retained because a captured group could not be converted.":"")+formatGroupStatus(groupStatus));
        return failed(all?Outcome.PUBLISHED:Outcome.FAILED);
      }
      report("Publishing…","Publishing "+payloads.size()+" snapshot(s).");
      MqttTransport.send(config,password,payloads,stillCurrent,count->published[0]=count,background);
      int skipped=total-published[0];
      groupStatus.replaceAll((group,status)->"ready".equals(status)?"published":status);
      report(incompletePending?"Pending export incomplete":published[0]+"/"+total+" published","Published "+published[0]+"/"+total+
          " snapshot(s)"+(skipped>0?"; "+skipped+" unchanged/skipped.":".")+
          (incompletePending?" Pending set retained because a captured group could not be converted.":"")+formatGroupStatus(groupStatus));
      LOG.info("MQTT export: "+published[0]+" snapshot(s) published");
      return new Attempt(incompletePending?Outcome.FAILED:Outcome.PUBLISHED);
    } catch(Exception e) {
      // Do not log broker credentials, exception text or character data.
      int remaining=published[0];
      for(Map.Entry<String,String> entry:groupStatus.entrySet()) {
        if("ready".equals(entry.getValue())) {
          entry.setValue(remaining>0?"published":"not confirmed published");
          remaining--;
        }
      }
      report("Export failed","Export failed"+(published[0]>0?" after "+published[0]+" snapshot(s)":"")+". "+
          MqttTransport.describe(e)+formatGroupStatus(groupStatus));
      LOG.warning("MQTT export failed ("+e.getClass().getSimpleName()+"); normal import is unaffected");
      return failedPublication(e);
    } finally { Arrays.fill(password,'\0'); }
  }

  private static byte[] readBounded(Path file) throws Exception {
    try(InputStream in=Files.newInputStream(file); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
      byte[] buffer=new byte[8192];
      int len;
      while((len=in.read(buffer))!=-1) {
        if(out.size()+len>CompanionSnapshot.MAX_XML_BYTES) throw new IllegalArgumentException("XML too large");
        out.write(buffer,0,len);
      }
      return out.toByteArray();
    }
  }
}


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
    private Attempt(Outcome outcome) { this.outcome=outcome; }
  }

  private static Attempt failed(Outcome outcome) { return new Attempt(outcome); }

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
    return afterImport(character,world,startedAt,expected,stillCurrent,MqttSessionCredentials::resolve,false);
  }

  /** Normal-user service only. The caller must supply a positively proven live session
   * guard that remains true for this completed import identity; no worker is enabled here.
   */
  static synchronized Attempt afterBackgroundImport(String character,String world,long startedAt,
      MqttSettings expected,java.util.function.BooleanSupplier stillCurrent) {
    return afterImport(character,world,startedAt,expected,
        ServiceRunIntent.captureGuard(expected,stillCurrent),MqttSessionCredentials::resolveBackground,true);
  }

  private static Attempt afterImport(String character,String world,long startedAt,MqttSettings expected,
      java.util.function.BooleanSupplier stillCurrent,
      java.util.function.Function<MqttSettings,char[]> resolvePassword,boolean background) {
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
      CharacterFile toon=CharactersManager.getInstance().getToonById(world,character);
      if(toon==null||!character.equalsIgnoreCase(toon.getName())||
          !world.equalsIgnoreCase(toon.getServerName())) {
        report("Skipped","Skipped: imported character not found.");
        LOG.warning("MQTT export skipped: imported character not found");
        return failed(Outcome.SKIPPED);
      }

      boolean canonical=config.exportProfile.equals("canonical");
      if(canonical&&config.canonical.subject(world,character)==null) {
        report("Skipped","Character/world is not in the approved canonical identity crosswalk; no publication.");
        return failed(Outcome.SKIPPED);
      }
      Path root=toon.getRootDir().toPath().toRealPath();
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
        Path file=root.resolve(filename);
        try {
          if(!Files.isRegularFile(file)||!file.toRealPath().getParent().equals(root)) {
            groupStatus.put(group,"missing or not local");
            continue;
          }
          FileTime modified=Files.getLastModifiedTime(file);
          if(modified.toMillis()<startedAt) {
            groupStatus.put(group,"not freshly imported");
            continue;
          }
          byte[] xml=readBounded(file);
          if(!modified.equals(Files.getLastModifiedTime(file))) throw new IllegalStateException("File changed during read");
          String date=modified.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString();
          if(canonical) {
            CanonicalObservation.Result result=CanonicalObservation.convert(config.canonical,group,xml,character,world,
                Instant.ofEpochMilli(startedAt),modified.toInstant(),Instant.now(),ZoneId.systemDefault());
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
          return failed(Outcome.FAILED);
        }
        boolean all=canonicalConfirmed[0]==observations.size();
        report(all?"Canonical confirmed":"Canonical incomplete","Confirmed "+canonicalConfirmed[0]+"/"+observations.size()+
            " observation(s) by the canonical writer. Partial/withheld groups are not complete."+formatGroupStatus(groupStatus));
        return failed(all?Outcome.PUBLISHED:Outcome.FAILED);
      }
      report("Publishing…","Publishing "+payloads.size()+" snapshot(s).");
      MqttTransport.send(config,password,payloads,stillCurrent,count->published[0]=count,background);
      int skipped=total-published[0];
      groupStatus.replaceAll((group,status)->"ready".equals(status)?"published":status);
      report(published[0]+"/"+total+" published","Published "+published[0]+"/"+total+
          " snapshot(s)"+(skipped>0?"; "+skipped+" unchanged/skipped.":".")+formatGroupStatus(groupStatus));
      LOG.info("MQTT export: "+published[0]+" snapshot(s) published");
      return new Attempt(Outcome.PUBLISHED);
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
      return failed(Outcome.FAILED);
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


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
import java.util.Locale;
import java.util.Objects;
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

  /** Non-secret identity of the verified MQTT target. Intentionally not logged. */
  public static final class PeriodicTarget {
    private final String broker,username,character,world;
    private PeriodicTarget(MqttSettings settings) {
      broker=settings.broker;
      username=settings.username;
      character=settings.character.toLowerCase(Locale.ROOT);
      world=settings.world.toLowerCase(Locale.ROOT);
    }
    @Override public boolean equals(Object other) {
      if(!(other instanceof PeriodicTarget)) return false;
      PeriodicTarget target=(PeriodicTarget)other;
      return broker.equals(target.broker)&&username.equals(target.username)&&
          character.equals(target.character)&&world.equals(target.world);
    }
    @Override public int hashCode() { return Objects.hash(broker,username,character,world); }
  }

  public static final class Attempt {
    public final Outcome outcome;
    public final PeriodicTarget target;
    private Attempt(Outcome outcome,PeriodicTarget target) { this.outcome=outcome; this.target=target; }
    public boolean canContinue() { return outcome==Outcome.PUBLISHED||outcome==Outcome.UNCHANGED; }
  }

  private static Attempt failed(Outcome outcome) { return new Attempt(outcome,null); }

  /** Read the current enabled target without connecting or publishing. */
  public static PeriodicTarget currentTarget(String character,String world) {
    char[] password=new char[0];
    try {
      MqttSettings settings=MqttSettings.load();
      if(!settings.enabled||!settings.character.equalsIgnoreCase(character)||
          !settings.world.equalsIgnoreCase(world)) return null;
      settings.validateExport();
      password=MqttSessionCredentials.resolve(settings);
      if(!settings.username.isEmpty()&&password.length==0) return null;
      return new PeriodicTarget(settings);
    } catch(Exception ex) { return null; }
    finally { Arrays.fill(password,'\0'); }
  }

  private HomeAssistantMqttExport() {}

  /** Snapshot of the last attempt; a short-lived connection is not a permanent online status. */
  public static String getLastResult() { return lastResult.details; }
  public static String getSummary() { return lastResult.summary; }

  private static void report(String summary,String text) {
    lastResult=new ExportResult(summary,TIME.format(Instant.now())+" — "+text);
  }

  static void settingsSaved(boolean enabled) {
    report(enabled?"Awaiting import":"Disabled",enabled?"Settings saved; waiting for a matching import.":"Export disabled.");
  }

  /** Call after the normal extractor has returned and reported FINISHED. Never fails the game import. */
  public static Attempt afterImport(String character,String world,long startedAt) {
    return afterImport(character,world,startedAt,null);
  }

  /** Periodic calls must still match the configuration verified by a manual publication. */
  public static synchronized Attempt afterImport(String character,String world,long startedAt,PeriodicTarget expected) {
    int[] published={0};
    char[] password=new char[0];
    try {
      MqttSettings config=MqttSettings.load();
      if(!config.enabled) { report("Disabled","Export disabled."); return failed(Outcome.SKIPPED); }
      config.validateExport();
      if(!config.character.equalsIgnoreCase(character)||!config.world.equalsIgnoreCase(world)) {
        report("Skipped","Skipped: imported character/world does not match.");
        return failed(Outcome.SKIPPED);
      }
      PeriodicTarget target=new PeriodicTarget(config);
      if(expected!=null&&!expected.equals(target)) {
        report("Skipped","MQTT target changed; verify with another manual import.");
        return failed(Outcome.SKIPPED);
      }
      CharacterFile toon=CharactersManager.getInstance().getToonById(world,character);
      if(toon==null||!config.character.equalsIgnoreCase(toon.getName())||
          !config.world.equalsIgnoreCase(toon.getServerName())) {
        report("Skipped","Skipped: imported character not found.");
        LOG.warning("MQTT export skipped: imported character not found");
        return failed(Outcome.SKIPPED);
      }

      Path root=toon.getRootDir().toPath().toRealPath();
      Map<String,byte[]> payloads=new LinkedHashMap<>();
      for(int i=0;i<CompanionSnapshot.GROUPS.length;i++) {
        String group=CompanionSnapshot.GROUPS[i];
        Path file=root.resolve(CompanionSnapshot.FILES[i]);
        try {
          if(!Files.isRegularFile(file)||!file.toRealPath().getParent().equals(root)) continue;
          FileTime modified=Files.getLastModifiedTime(file);
          if(modified.toMillis()<startedAt) continue;
          byte[] xml=readBounded(file);
          if(!modified.equals(Files.getLastModifiedTime(file))) throw new IllegalStateException("File changed during read");
          String date=modified.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString();
          payloads.put(config.topicRoot()+group,CompanionSnapshot.convert(group,xml,config.character,date));
        } catch(Exception e) {
          LOG.warning("MQTT export skipped invalid "+group+" snapshot ("+e.getClass().getSimpleName()+")");
        }
      }
      if(payloads.isEmpty()) {
        report("No changes","No freshly written snapshots; previous MQTT state kept.");
        LOG.info("MQTT export: no freshly written snapshots");
        return new Attempt(Outcome.UNCHANGED,target);
      }
      if(expected!=null&&!expected.equals(currentTarget(character,world))) {
        report("Skipped","MQTT target changed during import; manual verification required.");
        return failed(Outcome.SKIPPED);
      }
      password=MqttSessionCredentials.resolve(config);
      report("Publishing…","Publishing "+payloads.size()+" snapshot(s).");
      MqttTransport.send(config,password,payloads,count->published[0]=count);
      int skipped=CompanionSnapshot.GROUPS.length-published[0];
      report(published[0]+"/"+CompanionSnapshot.GROUPS.length+" published","Published "+published[0]+"/"+CompanionSnapshot.GROUPS.length+
          " snapshot(s)"+(skipped>0?"; "+skipped+" unchanged/skipped.":"."));
      LOG.info("MQTT export: "+published[0]+" snapshot(s) published");
      return new Attempt(Outcome.PUBLISHED,target);
    } catch(Exception e) {
      // Do not log broker credentials, exception text or character data.
      report("Export failed","Export failed"+(published[0]>0?" after "+published[0]+" snapshot(s)":"")+". "+MqttTransport.describe(e));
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

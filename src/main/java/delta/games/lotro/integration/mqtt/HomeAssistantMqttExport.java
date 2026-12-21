package delta.games.lotro.integration.mqtt;

import delta.games.lotro.character.CharactersManager;
import delta.games.lotro.character.CharacterFile;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Logger;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

/** Optional, one-way export after the regular Companion import completes. */
public final class HomeAssistantMqttExport {
  private static final Logger LOG = Logger.getLogger(HomeAssistantMqttExport.class.getName());

  private HomeAssistantMqttExport() {}

  /** Call after the normal extractor has returned and reported FINISHED. Never fails the game import. */
  public static synchronized void afterImport(String character, String world, long startedAt) {
    try {
      Config config = Config.load();
      if (config == null || !config.character.equalsIgnoreCase(character) || !config.world.equalsIgnoreCase(world)) return;
      CharacterFile toon = CharactersManager.getInstance().getToonById(world,character);
      if (toon == null || !config.character.equalsIgnoreCase(toon.getName()) ||
          !config.world.equalsIgnoreCase(toon.getServerName())) {
        LOG.warning("MQTT export skipped: imported character not found");
        return;
      }

      Path root=toon.getRootDir().toPath().toRealPath();
      Map<String,byte[]> payloads=new LinkedHashMap<>();
      for(int i=0;i<CompanionSnapshot.GROUPS.length;i++) {
        String group=CompanionSnapshot.GROUPS[i];
        Path file=root.resolve(CompanionSnapshot.FILES[i]);
        try {
          if (!Files.isRegularFile(file) || !file.toRealPath().getParent().equals(root)) continue;
          FileTime modified=Files.getLastModifiedTime(file);
          if (modified.toMillis()<startedAt) continue; // Do not refresh stale/unchecked import groups.
          byte[] xml=readBounded(file);
          if(!modified.equals(Files.getLastModifiedTime(file))) throw new IllegalStateException("File changed during read");
          String date=modified.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString();
          payloads.put(config.topicRoot+group,CompanionSnapshot.convert(group,xml,config.character,date));
        } catch(Exception e) {
          LOG.warning("MQTT export skipped invalid " + group + " snapshot (" + e.getClass().getSimpleName() + ")");
        }
      }
      if(payloads.isEmpty()) {
        LOG.info("MQTT export: no freshly written snapshots");
        return;
      }
      publish(config,payloads);
      LOG.info("MQTT export: " + payloads.size() + " snapshot(s) published");
    } catch(Exception e) {
      // Never log broker credentials, exception text, or character file contents.
      LOG.warning("MQTT export failed (" + e.getClass().getSimpleName() + "); normal import is unaffected");
    }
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

  private static void publish(Config config, Map<String,byte[]> payloads) throws Exception {
    MqttConnectOptions options=new MqttConnectOptions();
    options.setCleanSession(true);
    options.setConnectionTimeout(5);
    options.setKeepAliveInterval(20);
    options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
    char[] password=null;
    if(config.username!=null) {
      String secret=System.getenv("LOTRO_MQTT_PASSWORD");
      if(secret==null || secret.isEmpty()) throw new IllegalStateException("MQTT password environment variable missing");
      password=secret.toCharArray();
      options.setUserName(config.username);
      options.setPassword(password);
    }
    MqttClient client=new MqttClient(config.broker,"lotro-"+UUID.randomUUID().toString().substring(0,12),new MemoryPersistence());
    try {
      client.setTimeToWait(10000);
      client.connect(options);
      for(Map.Entry<String,byte[]> entry:payloads.entrySet()) {
        client.publish(entry.getKey(),entry.getValue(),1,true);
      }
    } finally {
      try {
        if(client.isConnected()) client.disconnect();
      } finally {
        try { client.close(); }
        finally { if(password!=null) Arrays.fill(password,'\0'); }
      }
    }
  }

  private static final class Config {
    final String character, world, broker, username, topicRoot;

    private Config(Properties p) throws Exception {
      character=required(p,"character");
      world=required(p,"world");
      broker=required(p,"broker");
      username=p.getProperty("username");
      URI uri=new URI(broker);
      if(!("ssl".equals(uri.getScheme()) || "tcp".equals(uri.getScheme())) ||
          uri.getHost()==null || uri.getPort()<1 || uri.getPort()>65535 || uri.getUserInfo()!=null ||
          uri.getQuery()!=null || uri.getFragment()!=null || (uri.getPath()!=null && !uri.getPath().isEmpty()))
        throw new IllegalArgumentException("Invalid broker URI");
      if(!character.matches("[A-Za-z0-9]+")) throw new IllegalArgumentException("Invalid topic character");
      topicRoot="lotro/character_"+character.toLowerCase(Locale.ROOT)+"/companion/";
    }

    static Config load() throws Exception {
      Path file=Paths.get(System.getProperty("user.home"),".lotrocompanion","mqtt.properties");
      if(!Files.isRegularFile(file)) return null;
      Properties p=new Properties();
      try(InputStream input=Files.newInputStream(file)) { p.load(input); }
      if(!"true".equalsIgnoreCase(p.getProperty("enabled"))) return null;
      return new Config(p);
    }

    private static String required(Properties p,String key) {
      String value=p.getProperty(key,"").trim();
      if(value.isEmpty()) throw new IllegalArgumentException("Missing " + key);
      return value;
    }
  }
}

package delta.games.lotro.integration.mqtt;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;

/** Non-secret, local settings shared by the dialog and exporter. */
final class MqttSettings {
  final boolean enabled, extended;
  final String broker, username, character, world;

  MqttSettings(boolean enabled, String broker, String username, String character, String world) {
    this(enabled,broker,username,character,world,false);
  }

  MqttSettings(boolean enabled, String broker, String username, String character, String world, boolean extended) {
    this.enabled=enabled;
    this.extended=extended;
    this.broker=clean(broker);
    this.username=clean(username);
    this.character=clean(character);
    this.world=clean(world);
  }

  private static String clean(String value) { return value==null?"":value.trim(); }

  static Path settingsFile() {
    return Paths.get(System.getProperty("user.home"),".lotrocompanion","mqtt.properties");
  }

  static MqttSettings load() throws Exception { return load(settingsFile()); }

  static MqttSettings load(Path path) throws Exception {
    Properties p=new Properties();
    if(Files.exists(path)) {
      try(InputStream in=Files.newInputStream(path)) { p.load(in); }
    }
    return new MqttSettings("true".equalsIgnoreCase(p.getProperty("enabled")),p.getProperty("broker"),
        p.getProperty("username"),p.getProperty("character"),p.getProperty("world"),
        "true".equalsIgnoreCase(p.getProperty("extended")));
  }

  void validateConnection() {
    URI uri;
    try { uri=URI.create(broker); }
    catch(IllegalArgumentException ex) { throw new IllegalArgumentException("Enter a valid MQTT broker URI."); }
    if(!("ssl".equals(uri.getScheme())||"tcp".equals(uri.getScheme()))||uri.getHost()==null||
        uri.getPort()<1||uri.getPort()>65535||uri.getUserInfo()!=null||uri.getQuery()!=null||
        uri.getFragment()!=null||(uri.getPath()!=null&&!uri.getPath().isEmpty()))
      throw new IllegalArgumentException("Use ssl://host:8883 or tcp://host:1883, without credentials or a path.");
  }

  void validateExport() {
    validateConnection();
    if(!character.matches("[A-Za-z0-9]+"))
      throw new IllegalArgumentException("Select or enter a character name (letters and numbers).");
    if(world.isEmpty()) throw new IllegalArgumentException("Select or enter the exact game world.");
  }

  String topicRoot() {
    return character.matches("[A-Za-z0-9]+")?
      "lotro/character_"+character.toLowerCase(Locale.ROOT)+"/companion/":"";
  }

  void save() throws Exception { save(settingsFile()); }

  void save(Path path) throws Exception {
    if(enabled) validateExport();
    else if(!broker.isEmpty()) validateConnection();
    Properties p=new Properties();
    p.setProperty("enabled",Boolean.toString(enabled));
    p.setProperty("extended",Boolean.toString(extended));
    p.setProperty("broker",broker);
    if(!username.isEmpty()) p.setProperty("username",username);
    p.setProperty("character",character);
    p.setProperty("world",world);
    Path parent=path.toAbsolutePath().getParent();
    Files.createDirectories(parent);
    Path tmp=Files.createTempFile(parent,"mqtt-",".tmp");
    try {
      try(OutputStream out=Files.newOutputStream(tmp)) { p.store(out,"LOTRO Companion / Home Assistant (no passwords)"); }
      try { Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
      catch(AtomicMoveNotSupportedException ex) { Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING); }
    } finally { Files.deleteIfExists(tmp); }
  }
}

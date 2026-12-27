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

/** The single persistent configuration for periodic import and MQTT forwarding. */
final class MqttSettings {
  static final int[] INTERVALS={5,10,15,30,60};
  static final int DEFAULT_INTERVAL=10;
  final boolean enabled,extended;
  final String broker,username,exportProfile;
  final CanonicalProfile canonical;
  final int intervalMinutes;

  MqttSettings(boolean enabled,String broker,String username,boolean extended,int intervalMinutes) {
    this(enabled,broker,username,extended,intervalMinutes,"legacy",null);
  }

  MqttSettings(boolean enabled,String broker,String username,boolean extended,int intervalMinutes,
      String exportProfile,CanonicalProfile canonical) {
    this.exportProfile=exportProfile;
    this.canonical=canonical;
    this.enabled=enabled;
    this.broker=clean(broker);
    this.username=clean(username);
    this.extended=extended;
    this.intervalMinutes=intervalMinutes;
  }

  static MqttSettings defaults() { return new MqttSettings(false,"","",false,DEFAULT_INTERVAL); }
  MqttSettings withEnabled(boolean value) {
    return new MqttSettings(value,broker,username,extended,intervalMinutes,exportProfile,canonical);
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
    // Old "enabled" only authorized export after a manual import, not background imports of all characters.
    boolean enabled="true".equalsIgnoreCase(p.getProperty("periodicEnabled"));
    int minutes=DEFAULT_INTERVAL;
    try { minutes=Integer.parseInt(p.getProperty("intervalMinutes",Integer.toString(DEFAULT_INTERVAL))); }
    catch(NumberFormatException ex) { enabled=false; }
    if(!validInterval(minutes)) { minutes=DEFAULT_INTERVAL; enabled=false; }
    String profile=p.getProperty("exportProfile","legacy");
    if(!profile.equals("legacy")&&!profile.equals("canonical")) throw new IllegalArgumentException("Invalid export profile");
    CanonicalProfile canonical=profile.equals("canonical")?CanonicalProfile.load(path.resolveSibling("canonical-mqtt.properties")):null;
    return new MqttSettings(enabled,p.getProperty("broker"),p.getProperty("username"),
        "true".equalsIgnoreCase(p.getProperty("extended")),minutes,profile,canonical);
  }

  static boolean validInterval(int minutes) {
    for(int value:INTERVALS) if(value==minutes) return true;
    return false;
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

  void validateSync() {
    validateConnection();
    if(!validInterval(intervalMinutes)) throw new IllegalArgumentException("Select a valid synchronization interval.");
    if(!exportProfile.equals("legacy")&&(!exportProfile.equals("canonical")||canonical==null))
      throw new IllegalArgumentException("Canonical profile needs a valid approved crosswalk.");
  }

  /** A manual import may forward only when the canonical route was explicitly enabled. */
  boolean canonicalManualForwarding() {
    return enabled && "canonical".equals(exportProfile) && canonical!=null;
  }

  static boolean validIdentity(String character,String world) {
    return character!=null&&character.matches("[A-Za-z0-9]+")&&world!=null&&!world.trim().isEmpty();
  }

  static String topicRoot(String character) {
    if(character==null||!character.matches("[A-Za-z0-9]+"))
      throw new IllegalArgumentException("Invalid imported character name.");
    return "lotro/character_"+character.toLowerCase(Locale.ROOT)+"/companion/";
  }

  boolean sameConfiguration(MqttSettings other) {
    return other!=null&&enabled==other.enabled&&extended==other.extended&&
        intervalMinutes==other.intervalMinutes&&broker.equals(other.broker)&&username.equals(other.username)&&
        exportProfile.equals(other.exportProfile)&&java.util.Objects.equals(canonical,other.canonical);
  }

  void save() throws Exception { save(settingsFile()); }

  void save(Path path) throws Exception {
    if(enabled) validateSync();
    else {
      if(!broker.isEmpty()) validateConnection();
      if(!validInterval(intervalMinutes)) throw new IllegalArgumentException("Select a valid synchronization interval.");
    }
    Properties p=new Properties();
    p.setProperty("periodicEnabled",Boolean.toString(enabled));
    p.setProperty("exportProfile",exportProfile);
    p.setProperty("intervalMinutes",Integer.toString(intervalMinutes));
    p.setProperty("extended",Boolean.toString(extended));
    p.setProperty("broker",broker);
    if(!username.isEmpty()) p.setProperty("username",username);
    Path parent=path.toAbsolutePath().getParent();
    Files.createDirectories(parent);
    Path tmp=Files.createTempFile(parent,"mqtt-",".tmp");
    try {
      try(OutputStream out=Files.newOutputStream(tmp)) { p.store(out,"LOTRO Companion / Home Assistant sync (no passwords)"); }
      try { Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
      catch(AtomicMoveNotSupportedException ex) { Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING); }
    } finally { Files.deleteIfExists(tmp); }
  }
}

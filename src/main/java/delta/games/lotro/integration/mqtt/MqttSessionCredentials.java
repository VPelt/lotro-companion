package delta.games.lotro.integration.mqtt;

import java.util.Arrays;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.io.IOException;

/** Optional session password, scoped to the exact broker and username. Never written to disk. */
final class MqttSessionCredentials {
  private static String broker="",username="";
  private static char[] password;

  private MqttSessionCredentials() {}

  static synchronized boolean hasSession(MqttSettings settings) {
    return password!=null&&settings.broker.equals(broker)&&settings.username.equals(username);
  }

  static synchronized char[] resolve(MqttSettings settings) {
    if(settings.username.isEmpty()) return new char[0];
    if(hasSession(settings)) return password.clone();
    String env=System.getenv("LOTRO_MQTT_PASSWORD");
    return env==null?new char[0]:env.toCharArray();
  }

  /** Service uses normal-user environment first, then the same existing .env.local
   * selected by RunFromSource. Never copy a credential or use GUI session memory. */
  static char[] resolveBackground(MqttSettings settings) {
    return resolveBackground(settings,()->System.getenv("LOTRO_MQTT_PASSWORD"),MqttSessionCredentials::existingLocalPassword);
  }

  static char[] resolveBackground(MqttSettings settings,java.util.function.Supplier<String> environment) {
    return resolveBackground(settings,environment,()->null);
  }

  static char[] resolveBackground(MqttSettings settings,java.util.function.Supplier<String> environment,
      java.util.function.Supplier<String> existingLocal) {
    if(settings.username.isEmpty()) return new char[0];
    String env=environment.get();
    // An explicitly empty environment value takes precedence too, as in the GUI launcher.
    String value=env==null?existingLocal.get():env;
    return value==null?new char[0]:value.toCharArray();
  }

  private static String existingLocalPassword() {
    String path=System.getProperty("lotro.service.envFile");
    if(path==null||path.trim().isEmpty()) return null;
    try {
      Path file=Paths.get(path);
      if(!file.isAbsolute()||!".env.local".equals(file.getFileName().toString()))
        throw new IOException("Invalid existing MQTT configuration path");
      if(!Files.exists(file)) return null;
      if(!Files.isRegularFile(file)) throw new IOException("Existing MQTT configuration is not a file");
      return parseExistingLocalPassword(Files.readAllLines(file,StandardCharsets.UTF_8));
    } catch(IOException | RuntimeException invalid) {
      // Do not expose paths, credentials or file contents in diagnostics.
      throw new IllegalStateException("Existing MQTT environment configuration unavailable");
    }
  }

  /** Same literal KEY=value contract as the ordinary GUI launcher. */
  static String parseExistingLocalPassword(List<String> lines) throws IOException {
    String value=null;
    for(String line:lines) {
      String trimmed=line.trim();
      if(trimmed.isEmpty()||trimmed.startsWith("#")) continue;
      int equals=line.indexOf('=');
      if(equals<0||!line.substring(0,equals).trim().equals("LOTRO_MQTT_PASSWORD")||value!=null)
        throw new IOException("Invalid existing MQTT environment configuration");
      value=line.substring(equals+1);
    }
    return value;
  }

  static synchronized void remember(MqttSettings settings,char[] candidate) {
    if(settings.username.isEmpty()) { forget(); return; }
    if(candidate.length==0&&hasSession(settings)) return;
    forget();
    if(candidate.length>0) {
      broker=settings.broker;
      username=settings.username;
      password=candidate.clone();
    }
  }

  static synchronized void forget() {
    if(password!=null) Arrays.fill(password,'\0');
    password=null;
    broker="";
    username="";
  }
}

package delta.games.lotro.integration.mqtt;

import java.util.Arrays;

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

  /** Background JVM uses only the existing normal-user environment. Never GUI session memory. */
  static char[] resolveBackground(MqttSettings settings) {
    return resolveBackground(settings,()->System.getenv("LOTRO_MQTT_PASSWORD"));
  }

  static char[] resolveBackground(MqttSettings settings,java.util.function.Supplier<String> environment) {
    if(settings.username.isEmpty()) return new char[0];
    String env=environment.get();
    return env==null?new char[0]:env.toCharArray();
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

package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Standalone configuration/credential tests; no MQTT broker or Companion installation needed. */
public final class MqttSettingsSelfTest {
  public static void main(String[] args) throws Exception {
    Path dir=Files.createTempDirectory("companion-mqtt-settings-test");
    Path path=dir.resolve("mqtt.properties");
    try {
      check(!MqttSettings.load(path).enabled,"missing file must disable export");
      check(!MqttSettings.load(path).extended,"extra data requires opt-in");
      Files.write(path,"enabled=true\nbroker=tcp://host:1883\ncharacter=Example\nworld=World\n".getBytes(StandardCharsets.ISO_8859_1));
      check(!MqttSettings.load(path).extended,"old configurations keep base scope");
      new MqttSettings(true,"tcp://host:1883","","Example","World",true).save(path);
      check(MqttSettings.load(path).extended,"extended scope roundtrip");
      MqttSettings disabled=new MqttSettings(false,"","","","");
      disabled.save(path);
      check(!MqttSettings.load(path).enabled,"disabled settings roundtrip");
      MqttSettings settings=new MqttSettings(true,"ssl://example.invalid:8883","local-test","TestToon","TestWorld");
      settings.save(path);
      MqttSettings loaded=MqttSettings.load(path);
      check(!loaded.extended,"base scope roundtrip");
      check(loaded.enabled&&loaded.broker.equals(settings.broker)&&loaded.username.equals(settings.username),"connection settings roundtrip");
      check(loaded.character.equals(settings.character)&&loaded.world.equals(settings.world),"character settings roundtrip");
      check("lotro/character_testtoon/companion/".equals(loaded.topicRoot()),"existing HA topic contract");
      for(String broker:new String[]{"mqtt://host:1883","tcp://host","tcp://user:pass@host:1883","tcp://host:1883/path","ssl://host:65536","ssl://host:8883?test"}) {
        reject(new MqttSettings(true,broker,"","TestToon","World"));
      }
      reject(new MqttSettings(true,"tcp://host:1883","","Test/Toon","World"));
      reject(new MqttSettings(true,"tcp://host:1883","","TestToon",""));
      char[] secret="synthetic-test-secret".toCharArray();
      MqttSessionCredentials.remember(settings,secret);
      check(MqttSessionCredentials.hasSession(settings),"session stored");
      char[] resolved=MqttSessionCredentials.resolve(settings);
      check(Arrays.equals(secret,resolved),"session resolves");
      Arrays.fill(resolved,'\0');
      MqttSettings other=new MqttSettings(true,"ssl://other.invalid:8883","local-test","TestToon","TestWorld");
      check(!MqttSessionCredentials.hasSession(other),"session scoped to broker");
      MqttSessionCredentials.remember(other,new char[0]);
      check(!MqttSessionCredentials.hasSession(settings),"changing broker forgets old credential");
      MqttSessionCredentials.remember(settings,secret);
      MqttSessionCredentials.remember(settings,new char[0]);
      check(MqttSessionCredentials.hasSession(settings),"empty password does not replace unchanged session");
      settings.save(path);
      String file=new String(Files.readAllBytes(path),StandardCharsets.ISO_8859_1);
      check(!file.contains("synthetic-test-secret")&&!file.contains("password="),"no password written");
      Arrays.fill(secret,'\0');
      MqttSessionCredentials.forget();
      check(!MqttSessionCredentials.hasSession(settings),"forget clears session");
      System.out.println("MqttSettingsSelfTest passed");
    } finally {
      MqttSessionCredentials.forget();
      Files.deleteIfExists(path);
      Files.deleteIfExists(dir);
    }
  }

  private static void reject(MqttSettings settings) {
    try { settings.validateExport(); }
    catch(IllegalArgumentException ex) { return; }
    throw new AssertionError("Invalid settings accepted");
  }

  private static void check(boolean value,String label) {
    if(!value) throw new AssertionError(label);
  }
}

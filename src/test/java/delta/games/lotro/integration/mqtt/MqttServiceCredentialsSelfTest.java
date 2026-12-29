package delta.games.lotro.integration.mqtt;

import java.util.Arrays;

public final class MqttServiceCredentialsSelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  public static void main(String[] args) throws Exception {
    MqttSettings authenticated=new MqttSettings(true,"tcp://example.invalid:1883","example",false,15);
    MqttSettings anonymous=new MqttSettings(true,"tcp://example.invalid:1883","",false,15);
    req(Arrays.equals(MqttSessionCredentials.resolveBackground(authenticated,()->"environment",()->{throw new AssertionError("file read");}),"environment".toCharArray()),"env precedence");
    req(MqttSessionCredentials.resolveBackground(authenticated,()->"",()->{throw new AssertionError("file read");}).length==0,"empty env precedence");
    req(Arrays.equals(MqttSessionCredentials.resolveBackground(authenticated,()->null,()->"file"),"file".toCharArray()),"existing local fallback");
    req(MqttSessionCredentials.resolveBackground(anonymous,()->{throw new AssertionError("env read");},()->{throw new AssertionError("file read");}).length==0,"anonymous no credential read");
    req("a=b  ".equals(MqttSessionCredentials.parseExistingLocalPassword(Arrays.asList("# comment","", "LOTRO_MQTT_PASSWORD=a=b  "))),"literal value contract");
    try {
      MqttSessionCredentials.parseExistingLocalPassword(Arrays.asList("LOTRO_MQTT_PASSWORD=a","LOTRO_MQTT_PASSWORD=b"));
      throw new AssertionError("duplicate key accepted");
    } catch(java.io.IOException expected) {}
    System.out.println("MqttServiceCredentials: six credential-source assertions passed");
  }
}

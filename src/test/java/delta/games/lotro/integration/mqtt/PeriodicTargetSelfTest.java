package delta.games.lotro.integration.mqtt;

import java.nio.file.Files;
import java.nio.file.Path;

/** The periodic target must be pinned to the successful manual export, with no network calls. */
public final class PeriodicTargetSelfTest {
  public static void main(String[] args) throws Exception {
    Path home=Files.createTempDirectory("companion-periodic-target");
    String oldHome=System.getProperty("user.home");
    System.setProperty("user.home",home.toString());
    try {
      check(HomeAssistantMqttExport.currentTarget("Example","World")==null,"disabled by default");
      new MqttSettings(true,"ssl://example.invalid:8883","","Example","World").save();
      HomeAssistantMqttExport.PeriodicTarget verified=HomeAssistantMqttExport.currentTarget("Example","World");
      check(verified!=null,"valid enabled target");
      check(verified.equals(HomeAssistantMqttExport.currentTarget("example","world")),"case-insensitive identity");
      check(HomeAssistantMqttExport.currentTarget("Other","World")==null,"other character");
      check(HomeAssistantMqttExport.currentTarget("Example","Other")==null,"other world");
      new MqttSettings(true,"ssl://example.invalid:8883","","Example","World",true).save();
      check(!verified.equals(HomeAssistantMqttExport.currentTarget("Example","World")),"scope change invalidates anchor");
      check(HomeAssistantMqttExport.afterImport("Example","World",0,verified).outcome==HomeAssistantMqttExport.Outcome.SKIPPED,
          "extra scope requires a new manual verification");
      new MqttSettings(true,"ssl://changed.invalid:8883","","Example","World").save();
      check(!verified.equals(HomeAssistantMqttExport.currentTarget("Example","World")),"broker change invalidates anchor");
      HomeAssistantMqttExport.Attempt changed=HomeAssistantMqttExport.afterImport("Example","World",0,verified);
      check(changed.outcome==HomeAssistantMqttExport.Outcome.SKIPPED,"changed target fails closed before touching character files");
      new MqttSettings(false,"","","","").save();
      check(HomeAssistantMqttExport.currentTarget("Example","World")==null,"disabled target");
      System.out.println("PeriodicTargetSelfTest passed");
    } finally {
      if(oldHome!=null) System.setProperty("user.home",oldHome); else System.clearProperty("user.home");
      Files.deleteIfExists(home.resolve(".lotrocompanion/mqtt.properties"));
      Files.deleteIfExists(home.resolve(".lotrocompanion"));
      Files.deleteIfExists(home);
    }
  }

  private static void check(boolean value,String label) {
    if(!value) throw new AssertionError(label);
  }
}

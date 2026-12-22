package delta.games.lotro.integration.mqtt;

import java.nio.file.Files;
import java.nio.file.Path;

/** No pinned character: verify dynamic routing and fail-closed setting changes before any data access. */
public final class PeriodicTargetSelfTest {
  public static void main(String[] args) throws Exception {
    Path home=Files.createTempDirectory("companion-periodic-target");
    String oldHome=System.getProperty("user.home");
    System.setProperty("user.home",home.toString());
    try {
      MqttSettings settings=new MqttSettings(true,"ssl://example.invalid:8883","",false,10);
      settings.save();
      check(MqttSettings.validIdentity("Dwarrin","World"),"current imported character");
      check(MqttSettings.validIdentity("Dwarrark","Other World"),"switch character without settings change");
      check(!MqttSettings.validIdentity("","World"),"no logged-in identity");
      check(!MqttSettings.validIdentity("Dwarrin",null),"missing world");
      check(!MqttSettings.validIdentity("Test/Toon","World"),"reject topic injection");
      check("lotro/character_dwarrin/companion/".equals(MqttSettings.topicRoot("Dwarrin")),"existing character topic");
      check("lotro/character_dwarrark/companion/".equals(MqttSettings.topicRoot("Dwarrark")),"other character topic");
      check(HomeAssistantMqttExport.afterImport("Dwarrin","World",0,settings,()->false).outcome==
          HomeAssistantMqttExport.Outcome.SKIPPED,"stop during import suppresses forwarding");
      check(HomeAssistantMqttExport.afterImport(null,null,0,settings,()->true).outcome==
          HomeAssistantMqttExport.Outcome.SKIPPED,"no data access without identity");
      new MqttSettings(true,"ssl://example.invalid:8883","",true,10).save();
      check(HomeAssistantMqttExport.afterImport("Dwarrin","World",0,settings,()->true).outcome==
          HomeAssistantMqttExport.Outcome.SKIPPED,"changed scope suppresses stale job");
      new MqttSettings(true,"ssl://changed.invalid:8883","",false,10).save();
      check(HomeAssistantMqttExport.afterImport("Dwarrark","World",0,settings,()->true).outcome==
          HomeAssistantMqttExport.Outcome.SKIPPED,"changed broker suppresses stale job");
      settings.withEnabled(false).save();
      check(HomeAssistantMqttExport.afterImport("Dwarrark","World",0,settings,()->true).outcome==
          HomeAssistantMqttExport.Outcome.SKIPPED,"disabled synchronization");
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

package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Properties;

/** Test the exact existing canonical wire route and manual sync configuration, using no real character data. */
public final class CharacterUploadRouteSelfTest {
  private static void check(boolean value, String what) {
    if(!value) throw new AssertionError(what);
  }
  private static CanonicalObservation.Result observation(CanonicalProfile p,String name,String world) throws Exception {
    Instant now=Instant.now();
    return CanonicalObservation.convert(p,"quests",
        "<questsStatus><questStatus key='1' name='Example quest' state='COMPLETED'/></questsStatus>".getBytes(StandardCharsets.UTF_8),
        name,world,now.minusSeconds(30),now.minusSeconds(10),now,ZoneId.of("UTC"));
  }
  public static void main(String[] args) throws Exception {
    Properties props=new Properties();
    props.setProperty("producer","companion-fixture");
    props.setProperty("alias.example|alpha","character-alpha");
    props.setProperty("alias.example|beta","character-beta");
    props.setProperty("alias.example|gamma","character-gamma");
    props.setProperty("alias.other|alpha","character-other");
    CanonicalProfile profile=CanonicalProfile.fromProperties(props);
    String[] names={"Alpha","Beta","Gamma","Alpha"};
    String[] worlds={"Example","Example","Example","Other"};
    String[] subjects={"character-alpha","character-beta","character-gamma","character-other"};
    for(int i=0;i<names.length;i++) {
      CanonicalObservation m=observation(profile,names[i],worlds[i]).messages.get(0);
      check(m.topic.equals("lotro/observations/companion-fixture/progress/"+subjects[i]+"/quests"),"correct endpoint");
      String payload=new String(m.payload,StandardCharsets.UTF_8);
      check(payload.contains("\"subjectId\":\""+subjects[i]+"\""),"envelope and fact identity");
      check(!payload.contains(names[i])&&!payload.contains(worlds[i]),"no display identity added to wire");
      if(args.length>0) Files.write(Path.of(args[0],subjects[i]+".json"),m.payload);
    }
    for(String[] invalid:new String[][]{{"Unknown","Example"},{"Gamma","Other"},{"Alpha","Unknown"}}) {
      try { observation(profile,invalid[0],invalid[1]); throw new AssertionError("unapproved route must reject"); }
      catch(IllegalArgumentException expected) {}
    }
    check(new MqttSettings(true,"tcp://example:1883","",true,15,"canonical",profile).canonicalManualForwarding(),"manual enabled");
    check(!new MqttSettings(false,"tcp://example:1883","",true,15,"canonical",profile).canonicalManualForwarding(),"disabled");
    check(!new MqttSettings(true,"tcp://example:1883","",true,15).canonicalManualForwarding(),"legacy unchanged");
    check(!new MqttSettings(true,"tcp://example:1883","",true,15,"canonical",null).canonicalManualForwarding(),"missing approved crosswalk");
    System.out.println("CharacterUploadRouteSelfTest passed: 4 exact scoped routes, 3 rejected identities, 4 configuration guards");
  }
}

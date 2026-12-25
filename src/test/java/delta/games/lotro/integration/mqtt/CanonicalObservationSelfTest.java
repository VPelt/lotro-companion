package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** Synthetic fixtures only. Optional output directory and loopback port exercise actual Java MQTT sender. */
public final class CanonicalObservationSelfTest {
  private static final Instant START=Instant.parse("2026-03-01T10:00:00Z");
  private static final Instant WRITTEN=START.plusSeconds(12), EXPORTED=WRITTEN.plusSeconds(1);
  private static final ZoneId ZONE=ZoneId.of("Europe/Amsterdam");
  private static Properties props() {
    Properties p=new Properties();
    p.setProperty("producer","synthetic-companion");
    p.setProperty("alias.world|one","character-one");
    p.setProperty("alias.other world|one","character-two");
    p.setProperty("rank.00000010.1","example-rank|100|200");
    p.setProperty("tier.COOK.1","example-cooking-tier");
    p.setProperty("guild.00000010","sample-guild");
    p.setProperty("wallet.000000FF","currency");
    return p;
  }
  private static CanonicalObservation.Result convert(CanonicalProfile p,String world,String group,String xml) throws Exception {
    return CanonicalObservation.convert(p,group,xml.getBytes(StandardCharsets.UTF_8),"One",world,START,WRITTEN,EXPORTED,ZONE);
  }
  private static String body(CanonicalObservation.Result r) { return new String(r.messages.get(0).payload,StandardCharsets.UTF_8); }
  private static void has(String s,String fragment) { check(s.contains(fragment),"missing "+fragment); }
  private static void check(boolean b,String label) { if(!b) throw new AssertionError(label); }
  private static void rejects(Runnable r,String label) {
    try { r.run(); } catch(RuntimeException expected) { return; }
    throw new AssertionError(label);
  }
  private static CanonicalObservation.Result add(List<CanonicalObservation> all,CanonicalProfile profile,String world,String group,String xml) throws Exception {
    CanonicalObservation.Result r=convert(profile,world,group,xml); all.addAll(r.messages); return r;
  }

  public static void main(String[] args) throws Exception {
    Properties p=props(); CanonicalProfile profile=CanonicalProfile.fromProperties(p);
    List<CanonicalObservation> all=new ArrayList<>();
    String virtue="<virtues><virtueStatus identifier='1' name='Example' xp='0' tier='0'/></virtues>";
    CanonicalObservation.Result a=add(all,profile,"World","virtues",virtue);
    CanonicalObservation.Result b=add(all,profile,"Other World","virtues",virtue);
    check(a.messages.get(0).topic.equals("lotro/observations/synthetic-companion/progress/character-one/virtues"),"first scope");
    check(b.messages.get(0).topic.endsWith("/character-two/virtues"),"same name different world");
    check(!a.messages.get(0).id.equals(b.messages.get(0).id),"scope-specific message ID");
    check(Arrays.equals(a.messages.get(0).payload,convert(profile,"World","virtues",virtue).messages.get(0).payload),"deterministic replay");
    has(body(a),"\"observedAt\":null"); has(body(a),"\"observationDate\":\"2026-03-01\"");
    has(body(a),"\"value\":0");
    has(body(a),"\"state\":\"partial\"");
    check(!body(a).contains("World")&&!body(a).contains("\"One\""),"no character display identity in payload");
    try { convert(profile,"Unexpected World","virtues",virtue); throw new AssertionError("unapproved identity"); }
    catch(IllegalArgumentException expected) { /* expected */ }
    p.setProperty("alias.third|one","character-one");
    rejects(()->CanonicalProfile.fromProperties(p),"duplicate stable identity alias");
    p.remove("alias.third|one");
    CanonicalObservation.Result quests=add(all,profile,"World","quests","<questsStatus><questStatus key='1' name='A' state='UNDERWAY' completionCount='2'/><questStatus key='2' name='B' state='UNDERWAY' completionCount='0'/></questsStatus>");
    has(body(quests),"\"value\":\"in_progress\"");
    has(body(quests),"\"field\":\"completionCount\",\"status\":\"known\",\"value\":0");
    CanonicalObservation.Result deeds=add(all,profile,"World","deeds","<deedsStatus><deedStatus key='3' name='A' state='COMPLETED'/></deedsStatus>");
    has(body(deeds),"\"value\":\"completed\"");
    CanonicalObservation.Result rep=add(all,profile,"World","reputation","<reputation><faction id='16' currentTier='1' currentReputation='125'/><faction id='17' currentTier='2' currentReputation='125'/><faction id='18'/></reputation>");
    has(body(rep),"\"value\":25"); has(body(rep),"\"value\":100"); has(body(rep),"example-rank");
    check(rep.withheld==2,"ambiguous/unreported reputation withheld");
    CanonicalObservation.Result ca=add(all,profile,"World","crafting","<crafting name='One'><profession id='COOK'><level tier='1'><proficiency xp='12' completed='false'/><mastery xp='0' completed='false'/></level><knownRecipe id='3'/></profession><guild profession='COOK'><faction id='16' currentTier='1' currentReputation='125'/></guild></crafting>");
    has(body(ca),"example-cooking-tier"); has(body(ca),"\"field\":\"masteryPoints\",\"status\":\"known\",\"value\":0");
    has(body(ca),"sample-guild");
    CanonicalObservation.Result wallet=add(all,profile,"World","wallet","<wallet><item id='255' quantity='0'/><item id='17' quantity='99'/></wallet>");
    has(body(wallet),"\"type\":\"currency\""); has(body(wallet),"\"value\":0");
    check(wallet.withheld==1&&!body(wallet).contains("00000011"),"unmapped wallet absent");
    add(all,profile,"World","skills","<skillsStatus><skill id='7' available='true'/><skill id='8' available='false'/></skillsStatus>");
    add(all,profile,"World","titles","<titlesStatus><title id='321'/></titlesStatus>");
    add(all,profile,"World","emotes","<emotesStatus><emote id='4' available='true'/></emotesStatus>");
    add(all,profile,"World","travel_destinations","<discoveredDestinations><destination id='6'/></discoveredDestinations>");
    add(all,profile,"World","birds","<birdsStatus><bird id='11'/></birdsStatus>");
    check(convert(profile,"World","birds","<birdsStatus/>").messages.isEmpty(),"empty unreliable list does not erase");
    StringBuilder many=new StringBuilder("<skillsStatus>");
    for(int i=1;i<=1000;i++) many.append("<skill id='").append(i).append("' available='true'/>");
    many.append("</skillsStatus>");
    CanonicalObservation.Result batch=convert(profile,"World","skills",many.toString());
    check(batch.messages.size()>1&&batch.messages.stream().mapToInt(m->m.facts).sum()==1000,"all observations partitioned");
    check(batch.messages.stream().allMatch(m->m.payload.length<=CanonicalObservation.MAX_MESSAGE_BYTES),"bounded transport");
    check("accepted".equals(MqttTransport.validAck(a.messages.get(0).id,("{\"status\":\"accepted\",\"messageId\":\""+a.messages.get(0).id+"\",\"revision\":1,\"wireRevision\":1}").getBytes(StandardCharsets.UTF_8))),"application ACK");
    check(MqttTransport.validAck(a.messages.get(0).id,"{\"messageId\":\"wrong\",\"wireRevision\":1,\"revision\":1,\"status\":\"accepted\"}".getBytes(StandardCharsets.UTF_8))==null,"wrong ACK cannot confirm");
    p.setProperty("observationPrecision","interval");
    p.setProperty("intervalEvidenceGroups","virtues");
    CanonicalProfile interval=CanonicalProfile.fromProperties(p);
    CanonicalObservation.Result ia=convert(interval,"World","virtues",virtue);
    has(body(ia),"\"schemaRevision\":3"); has(body(ia),"\"observationNotBefore\":\"2026-03-01T10:00:00Z\"");
    has(body(ia),"\"observationTimeZone\":\"Europe/Amsterdam\"");
    Path settingsDir=Files.createTempDirectory("canonical-profile-test");
    try {
      Path settingsPath=settingsDir.resolve("mqtt.properties");
      Path crosswalk=settingsDir.resolve("canonical-mqtt.properties");
      try(java.io.OutputStream out=Files.newOutputStream(crosswalk)) { p.store(out,"synthetic"); }
      MqttSettings configured=new MqttSettings(true,"tcp://127.0.0.1:1883","",true,10,"canonical",interval);
      configured.save(settingsPath);
      check(configured.sameConfiguration(MqttSettings.load(settingsPath)),"canonical profile persisted with full crosswalk");
      p.setProperty("wallet.000000FF","item");
      try(java.io.OutputStream out=Files.newOutputStream(crosswalk)) { p.store(out,"synthetic"); }
      check(!configured.sameConfiguration(MqttSettings.load(settingsPath)),"changed crosswalk invalidates pending import");
    } finally {
      Files.deleteIfExists(settingsDir.resolve("mqtt.properties"));
      Files.deleteIfExists(settingsDir.resolve("canonical-mqtt.properties"));
      Files.deleteIfExists(settingsDir);
    }
    if(args.length>0) {
      Path dir=Path.of(args[0]); Files.createDirectories(dir);
      for(int i=0;i<all.size();i++) Files.write(dir.resolve("observation-"+i+".json"),all.get(i).payload);
      Files.write(dir.resolve("interval.json"),ia.messages.get(0).payload);
    }
    if(args.length>1) {
      int port=Integer.parseInt(args[1]);
      MqttSettings settings=new MqttSettings(true,"tcp://127.0.0.1:"+port,"",true,10,"canonical",profile);
      int[] confirmed={0};
      MqttTransport.sendCanonical(settings,new char[0],all,()->true,(i,status)->{
        check(status.equals("accepted")||status.equals("unchanged"),"writer disposition: "+status);
        confirmed[0]++;
      });
      check(confirmed[0]==all.size(),"all real broker observations confirmed");
      MqttTransport.sendCanonical(settings,new char[0],all,()->true,(i,status)->check(status.equals("accepted")||status.equals("unchanged"),"exact repeat ACK"));
      if(args.length>2&&args[2].equals("interval")) {
        MqttSettings iv=new MqttSettings(true,"tcp://127.0.0.1:"+port,"",true,10,"canonical",interval);
        MqttTransport.sendCanonical(iv,new char[0],ia.messages,()->true,(i,status)->check(status.equals("accepted")||status.equals("unchanged"),"writer v3 disposition"));
      }
    }
    System.out.println("CanonicalObservationSelfTest passed ("+all.size()+" synthetic scoped messages)");
  }
}

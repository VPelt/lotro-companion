package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

final class CanonicalTransmissionSelfTest {
  private static void check(boolean b,String why) { if(!b) throw new AssertionError(why); }
  private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
  public static void main(String[] args) throws Exception {
    Instant start=Instant.parse("2026-01-01T10:00:00Z");
    Instant end=start.plusSeconds(5);
    ZoneId zone=ZoneId.of("UTC");
    Properties props=new Properties();
    props.setProperty("producer","test-producer");
    props.setProperty("alias.world|toon","character:1");
    CanonicalProfile profile=CanonicalProfile.fromProperties(props);
    byte[] quest=utf8("<questsStatus><questStatus key='123' state='UNDERWAY' name='Example'/></questsStatus>");
    CanonicalObservation one=CanonicalObservation.convert(profile,"quests",quest,"toon","world",start,end,end.plusSeconds(1),zone).messages.get(0);
    CanonicalTransmission single=CanonicalTransmission.single(one);
    check(one.id.equals(single.id)&&single.packets().size()==1,"existing quest id/one packet");
    check(one.topic.equals(single.packets().get(0).topic)&&Arrays.equals(one.payload,single.packets().get(0).payload()),"legacy canonical bytes");

    StringBuilder xml=new StringBuilder("<bags max='500'>");
    for(int i=1;i<=200;i++)xml.append("<slot index='").append(i).append("' count='2'><item key='").append(123+i).append("'/></slot>");
    byte[] input=utf8(xml.append("</bags>").toString());
    InventorySourceEvidence.Owner owner=new InventorySourceEvidence.Owner("character:1","world:1",null,"container:bags");
    InventorySourceEvidence.CaptureProof capture=new InventorySourceEvidence.CaptureProof("bags",owner.characterId(),owner.worldId(),null,CompanionSnapshot.hash(input),start,end,true,false,false,"synthetic");
    Map<String,Object> absent=InventorySourceEvidence.draftExplicitPartial(java.util.Collections.singleton("bags"),"bags",owner,input,null,end.plusSeconds(1),zone,16384);
    check(absent.get("fact")==null,"no attestation no inventory publication");
    InventorySourceEvidence.ExplicitPartialProof proof=new InventorySourceEvidence.ExplicitPartialProof(capture,true,"5.30","24.12");
    Map<String,Object> draft=InventorySourceEvidence.draftExplicitPartial(java.util.Collections.singleton("bags"),"bags",owner,input,proof,end.plusSeconds(1),zone,16384);
    check("partial".equals(draft.get("status")),"synthetic partial capture");
    InventoryMultipart.Framed frame=InventoryMultipart.frame(draft,"test-producer","batch:1",end.plusSeconds(1),16384);
    CanonicalTransmission batch=CanonicalTransmission.inventory(frame,"test-producer");
    check(batch.id.equals("batch:1")&&batch.packets().size()>1,"one logical id, multiple packets");
    List<String> sent=new ArrayList<>();
    List<byte[]> bodies=new ArrayList<>();
    CanonicalTransmission.PacketPublisher publisher=(topic,body,qos,retained)->{
      check(qos==1&&!retained,"canonical QoS1 nonretained");
      sent.add(topic);bodies.add(body);
    };
    batch.publish(()->true,publisher);
    int parts=batch.packets().size();
    check(sent.size()==parts,"all parts go before ACK wait");
    for(int i=0;i<parts;i++) {
      check(sent.get(i).equals("lotro/ingest/inventory/test-producer/batch:1/"+i),"ordered route");
      check(Arrays.equals(bodies.get(i),frame.packets().get(i).payload()),"exact frame bytes");
    }
    batch.publish(()->true,publisher);
    for(int i=0;i<parts;i++)check(Arrays.equals(bodies.get(i),bodies.get(i+parts)),"exact retry");
    bodies.clear();sent.clear();
    try {batch.publish(()->sent.isEmpty(),publisher);throw new AssertionError("cancellation");}
    catch(IllegalStateException expected){check(sent.size()==1,"stop between parts");}
    try { CanonicalTransmission.inventory(frame,"wrong");throw new AssertionError("wrong producer"); }
    catch(IllegalArgumentException expected) {}
    byte[] copy=batch.packets().get(0).payload();copy[0]=0;
    check(Arrays.equals(batch.packets().get(0).payload(),frame.packets().get(0).payload()),"immutable retry bytes");
    check("accepted".equals(MqttTransport.validAck(batch.id,utf8("{\"wireRevision\":1,\"messageId\":\"batch:1\",\"status\":\"accepted\",\"revision\":1}"))),"batch ACK");
    check(MqttTransport.validAck(batch.id,utf8("{\"wireRevision\":1,\"messageId\":\"batch:1:0\",\"status\":\"accepted\",\"revision\":1}"))==null,"part ACK not business proof");
    System.out.println("CanonicalTransmissionSelfTest OK ("+parts+" parts)");
  }
}

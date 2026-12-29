package delta.games.lotro.integration.mqtt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One logical normal canonical observation. Multipart inventory still expects
 * exactly one business ACK on the original message id, never one per MQTT part.
 * No game data, proof, or new MQTT topic is produced here.
 */
final class CanonicalTransmission {
  static final class Packet {
    final String topic;
    private final byte[] payload;
    private Packet(String topic,byte[] payload) {
      this.topic=topic;
      this.payload=payload.clone();
    }
    byte[] payload() { return payload.clone(); }
  }

  final String id;
  private final List<Packet> packets;
  private CanonicalTransmission(String id,List<Packet> packets) {
    this.id=CanonicalProfile.segment(id);
    this.packets=Collections.unmodifiableList(new ArrayList<>(packets));
  }
  List<Packet> packets() { return packets; }

  interface PacketPublisher {
    void publish(String topic,byte[] payload,int qos,boolean retained) throws Exception;
  }

  void publish(java.util.function.BooleanSupplier stillCurrent,PacketPublisher publisher) throws Exception {
    for(Packet packet:packets) {
      if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
      publisher.publish(packet.topic,packet.payload(),1,false);
    }
  }

  static CanonicalTransmission single(CanonicalObservation observation) {
    return new CanonicalTransmission(observation.id,Collections.singletonList(
        new Packet(observation.topic,observation.payload)));
  }

  /** Accept only an already proof-gated framer result. Actual writer enforces
   * the registered inventory scope and exact container binding. */
  static CanonicalTransmission inventory(InventoryMultipart.Framed framed,String producer) {
    CanonicalProfile.segment(producer);
    String id=CanonicalProfile.segment(framed.messageId());
    List<InventoryMultipart.Packet> input=framed.packets();
    if(input==null||input.isEmpty()||input.size()>InventoryMultipart.MAX_PARTS)
      throw new IllegalArgumentException("Invalid logical inventory packet count");
    List<Packet> result=new ArrayList<>(input.size());
    String prefix="lotro/ingest/inventory/"+producer+"/"+id+"/";
    for(int i=0;i<input.size();i++) {
      InventoryMultipart.Packet packet=input.get(i);
      if(packet==null||packet.topic()==null||packet.payload()==null||
          packet.payload().length<1||packet.payload().length>CanonicalObservation.MAX_MESSAGE_BYTES)
        throw new IllegalArgumentException("Invalid inventory packet");
      String topic=packet.topic();
      boolean single=input.size()==1&&topic.matches("lotro/observations/"+
          java.util.regex.Pattern.quote(producer)+"/(progress|account)/[A-Za-z0-9._:-]{1,128}/inventory");
      if(!single&&!topic.equals(prefix+i))
        throw new IllegalArgumentException("Wrong inventory packet route/order");
      result.add(new Packet(topic,packet.payload()));
    }
    return new CanonicalTransmission(id,result);
  }
}

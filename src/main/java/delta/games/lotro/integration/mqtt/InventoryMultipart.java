package delta.games.lotro.integration.mqtt;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.object;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.json;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.hash;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Staged B2 inventory packet builder. No MQTT connection, no native proof,
 * no producer activation. Every packet is nonretained, one logical capture
 * and acknowledgement; writer owns retained header/part generation.
 */
final class InventoryMultipart {
  static final int MAX_BATCH=2*1024*1024,MAX_PART=48*1024,MAX_PARTS=128;
  record Packet(String topic, byte[] payload) {}
  record Framed(String messageId,String bodySha256,List<Packet> packets) {}
  private InventoryMultipart(){}
  private static void need(boolean b,String m){if(!b)throw new IllegalArgumentException(m);}
  // Match canonical writer sorted UTF-8 compact JSON for manifest body hash.
  // Source schema withholds control characters; all numeric values integral.
  static Object canonical(Object v) {
    if(v instanceof Map<?,?> m) {
      Map<String,Object> sorted=new TreeMap<>();
      for(var e:m.entrySet()) {
        need(e.getKey() instanceof String,"nonstring inventory key");
        sorted.put((String)e.getKey(),canonical(e.getValue()));
      }
      return sorted;
    }
    if(v instanceof List<?> list) {
      List<Object> out=new ArrayList<>(list.size());for(Object i:list)out.add(canonical(i));return out;
    }
    if(v instanceof String x)need(x.chars().noneMatch(c->c<32),"control in inventory string");
    return v;
  }
  static byte[] encode(Object v){return json(canonical(v)).getBytes(StandardCharsets.UTF_8);}
  @SuppressWarnings("unchecked")
  static Framed frame(Map<String,Object> draft,String producer,String messageId,Instant sentAt,int maxBytes) throws Exception {
    CanonicalProfile.segment(producer);CanonicalProfile.segment(messageId);
    need(sentAt!=null&&maxBytes>=16384&&maxBytes<=1048576,"invalid inventory transport");
    need("inventory".equals(draft.get("dataset"))&&Boolean.FALSE.equals(draft.get("operational"))&&draft.get("fact") instanceof Map<?,?>,"not a bound staged capture");
    String kind=(String)draft.get("kind"),subject=CanonicalProfile.segment((String)draft.get("subjectId"));
    need("progress".equals(kind)||"account".equals(kind),"inventory kind");
    Map<String,Object> fact=(Map<String,Object>)draft.get("fact");
    need(InventorySourceEvidence.FIELD.equals(fact.get("field"))&&subject.equals(fact.get("subjectId"))&&fact.get("reference") instanceof Map<?,?>,"inventory parent scope");
    var ref=(Map<String,Object>)fact.get("reference");String container=CanonicalProfile.segment((String)ref.get("id"));
    need("inventoryContainer".equals(ref.get("type")),"inventory parent type");
    var body=object("wireRevision",1,"kind",kind,"subjectId",subject,"dataset","inventory","messageId",messageId,"producer",producer,"sentAt",sentAt.toString(),"payload",
        object("schemaRevision",3,"kind",kind,"coverage",object("state","partial"),"data",List.of(fact)));
    byte[] raw=encode(body);need(raw.length<=MAX_BATCH,"inventory message exceeds bound");
    String fullHash=hash(raw);
    if(raw.length<=maxBytes)return new Framed(messageId,fullHash,List.of(new Packet("lotro/observations/"+producer+"/"+kind+"/"+subject+"/inventory",raw)));
    int partSize=Math.min(MAX_PART,(maxBytes-2048)*3/4),n=(raw.length+partSize-1)/partSize;
    need(n>=1&&n<=MAX_PARTS,"inventory multipart count");
    String expiry=sentAt.plusSeconds(240).toString();List<Packet> out=new ArrayList<>();
    for(int i=0;i<n;i++) {
      byte[] part=Arrays.copyOfRange(raw,i*partSize,Math.min(raw.length,(i+1)*partSize));
      var wrapper=object("wireRevision",1,"producer",producer,"batchId",messageId,"kind",kind,"subjectId",subject,"dataset","inventory","containerId",container,
          "partIndex",i,"partCount",n,"totalBytes",raw.length,"totalSha256",fullHash,"partSha256",hash(part),"expiresAt",expiry,"data",Base64.getEncoder().encodeToString(part));
      byte[] bytes=encode(wrapper);need(bytes.length<=maxBytes,"inventory encoded packet bound");
      out.add(new Packet("lotro/ingest/inventory/"+producer+"/"+messageId+"/"+i,bytes));
    }
    return new Framed(messageId,fullHash,List.copyOf(out));
  }
}

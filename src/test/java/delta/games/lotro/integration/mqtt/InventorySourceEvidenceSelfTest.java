package delta.games.lotro.integration.mqtt;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;

public final class InventorySourceEvidenceSelfTest {
  private static final Instant START=Instant.parse("2026-03-01T10:00:00Z");
  private static final Set<String> ENABLED=InventorySourceEvidence.GROUPS;
  private static final String BAGS="<bags max='10'><status time='100'/><setup bagIndex='1' bagSize='10' bagWidth='5'>"
    +"<slotSetup slotIndex='0' itemIndex='12'/><slotSetup slotIndex='3' itemIndex='13'/></setup>"
    +"<slot index='12' count='17'><item key='100' instanceId='0000000000000001' boundTo='000000000000002A'><essences><essence id='9'/></essences></item></slot>"
    +"<slot index='13'><item key='100' instanceId='0000000000000002'/></slot></bags>";
  private static final String VAULT="<vault max='60' used='2'><status time='100'/><chest id='1' name='Ignored'>"
    +"<slot count='3'><item key='100' instanceId='0000000000000011'/></slot><slot><item key='200' instanceId='0000000000000012'/></slot></chest></vault>";
  private static final String EMPTY="<vault max='60' used='0'><status time='100'/></vault>";
  private static final String DEFAULT="<vault max='0' used='0'/>";
  private static void check(boolean b,String label) { if(!b)throw new AssertionError(label); }
  private static byte[] bytes(String x){return x.getBytes(StandardCharsets.UTF_8);}
  private static InventorySourceEvidence.Owner owner(String c,String group,String account) {
    return new InventorySourceEvidence.Owner(c,"world-one",account,group.equals("shared_bank")?"shared-world-one":group+"-"+c);
  }
  private static InventorySourceEvidence.CaptureProof proof(String c,String group,String x,String account,boolean loaded,boolean positive,boolean complete) throws Exception {
    return new InventorySourceEvidence.CaptureProof(group,c,"world-one",account,CompanionSnapshot.hash(bytes(x)),START,START.plusSeconds(5),
        loaded,positive,complete,"synthetic-native-proof");
  }
  private static Map<String,Object> draft(String group,InventorySourceEvidence.Owner owner,String xml,InventorySourceEvidence.CaptureProof p,int page) throws Exception {
    return InventorySourceEvidence.draft(ENABLED,group,owner,bytes(xml),p,START.plusSeconds(6),ZoneId.of("Europe/Amsterdam"),page);
  }
  private static String body(Map<String,Object> d){return CompanionSnapshot.json(d);}
  public static void main(String[] args) throws Exception {
    var a=owner("char-a","bags","account-one");
    var b=owner("char-b","bags","account-one");
    var pa=proof("char-a","bags",BAGS,"account-one",true,true,true);
    var pb=proof("char-b","bags",BAGS,"account-one",true,true,true);
    String raw=body(InventorySourceEvidence.parse("bags",bytes(BAGS)));
    check(raw.contains("\"quantity\":null")&&raw.contains("\"serializedQuantity\":17"),"raw source values not native known");
    check(raw.contains("\"serializedQuantityKind\":\"core_default_one\""),"actual source omitted count convention");
    var disabled=InventorySourceEvidence.draft(Set.of(),"bags",a,bytes(BAGS),pa,START.plusSeconds(6),ZoneId.of("UTC"),16384);
    check(disabled.get("status").equals("unknown")&&disabled.get("fact")==null,"default off");
    var da=draft("bags",a,BAGS,pa,16384);var db=draft("bags",b,BAGS,pb,16384);
    String payload=body(da);
    check(da.get("status").equals("complete")&&payload.contains("\"quantity\":17")&&payload.contains("\"quantity\":1"),"native attested count including source one");
    check(payload.contains("\"itemId\":\"00000064\"")&&!payload.contains("\"itemId\":\"00000009\""),"template ID only, ignore nested essence");
    check(payload.contains("\"itemIndex\":12,\"bagIndex\":1,\"slotIndex\":0"),"actual layout join");
    check(payload.contains("\"boundToSourceId\":\"000000000000002A\",\"bindingStatus\":\"unknown\""),"raw binding not transferability");
    check(body(db).contains("\"subjectId\":\"char-b\"")&&!body(db).contains("char-a"),"separate char bags");
    check(payload.contains("\"observedAt\":null")&&payload.contains("\"observationNotBefore\":\"2026-03-01T10:00:00Z\""),"actual capture interval");
    var own=draft("personal_bank",owner("char-a","personal_bank","account-one"),VAULT,proof("char-a","personal_bank",VAULT,"account-one",true,true,true),16384);
    check(body(own).contains("\"scope\":\"character\"")&&body(own).contains("\"slotIndex\":null,\"chestId\":1,\"serializedOrdinal\":0"),"vault chest actual, physical slot unknown");
    var sharedA=draft("shared_bank",owner("char-a","shared_bank","account-one"),VAULT,proof("char-a","shared_bank",VAULT,"account-one",true,true,true),16384);
    var sharedB=draft("shared_bank",owner("char-b","shared_bank","account-one"),VAULT,proof("char-b","shared_bank",VAULT,"account-one",true,true,true),16384);
    check(body(sharedA).equals(body(sharedB))&&body(sharedA).contains("\"scope\":\"account\"")&&body(sharedA).contains("\"subjectId\":\"account-one\""),"shared account world bank exact one draft, no character copy");
    var mismatch=draft("shared_bank",owner("char-a","shared_bank","account-one"),VAULT,proof("char-a","shared_bank",VAULT,"other-account",true,true,true),16384);
    check(mismatch.get("fact")==null,"account mismatch withheld");
    var empty=draft("personal_bank",owner("char-a","personal_bank","account-one"),EMPTY,proof("char-a","personal_bank",EMPTY,"account-one",true,true,true),16384);
    check(empty.get("status").equals("complete")&&body(empty).contains("\"occupiedSlots\":0"),"proved empty positive capacity");
    for(String x:new String[]{EMPTY,DEFAULT}){
      var unknown=draft("personal_bank",owner("char-a","personal_bank","account-one"),x,proof("char-a","personal_bank",x,"account-one",false,false,false),16384);
      check(unknown.get("fact")==null,"unloaded never empty");
    }
    var defaultFile=draft("personal_bank",owner("char-a","personal_bank","account-one"),DEFAULT,proof("char-a","personal_bank",DEFAULT,"account-one",true,true,true),16384);
    check(defaultFile.get("fact")==null,"default generated 0 capacity not proven empty");
    var partial=draft("personal_bank",owner("char-a","personal_bank","account-one"),VAULT,proof("char-a","personal_bank",VAULT,"account-one",true,true,false),16384);
    check(partial.get("status").equals("partial")&&body(partial).contains("\"occupiedSlots\":null"),"partial positive items, total unknown");
    var unproved=draft("bags",a,BAGS,null,16384);check(unproved.get("fact")==null,"fresh file alone not proof");
    var big=draft("bags",a,BAGS,pa,2048);check(big.get("fact")!=null&&Boolean.TRUE.equals(big.get("requiresCanonicalFragments"))&&big.get("dataset").equals("inventory"),"logical large capture retained, canonical writer fragments");
    var direct=InventoryMultipart.frame(da,"companion-fixture","test-a",START.plusSeconds(6),16384);
    check(direct.packets().size()==1&&direct.packets().get(0).topic().equals("lotro/observations/companion-fixture/progress/char-a/inventory"),"canonical inventory routing");
    check(sharedA.get("dataset").equals("inventory"),"shared account route matches the same stable dataset name");
    StringBuilder many=new StringBuilder("<vault max='2048' used='2048'><chest id='1'>");
    for(int j=0;j<2048;j++) many.append("<slot count='3'><item key='100'/></slot>");
    many.append("</chest></vault>");
    var full=draft("shared_bank",owner("char-a","shared_bank","account-one"),many.toString(),proof("char-a","shared_bank",many.toString(),"account-one",true,true,true),16384);
    var fragments=InventoryMultipart.frame(full,"companion-fixture","test-big",Instant.now(),131072);
    check(fragments.packets().size()>1&&fragments.packets().stream().allMatch(x->x.payload().length<=131072&&x.topic().startsWith("lotro/ingest/inventory/companion-fixture/test-big/")),"2048 slots framed bounded, no truncation");
    // Write only synthetic packets for cross-language TCP fixture.
    if(args.length==1){java.nio.file.Path dir=java.nio.file.Path.of(args[0]);java.nio.file.Files.createDirectories(dir);
      for(int j=0;j<fragments.packets().size();j++)java.nio.file.Files.write(dir.resolve(String.format("%03d.json",j)),fragments.packets().get(j).payload());}

    try {draft("bags",a,BAGS.replace("count='17'","count='99'"),pa,16384);throw new AssertionError("digest mismatch accepted");}catch(IllegalArgumentException expected){}
    try {InventorySourceEvidence.parse("bags",bytes(BAGS.replace("index='13'","index='12'")));throw new AssertionError("duplicate bag slot accepted");}catch(IllegalArgumentException expected){}
    try {InventorySourceEvidence.parse("bags",bytes(BAGS.replace("0000000000000002","0000000000000001")));throw new AssertionError("duplicate instance accepted");}catch(IllegalArgumentException expected){}
    System.out.println("Inventory source evidence self-test passed.");
  }
}

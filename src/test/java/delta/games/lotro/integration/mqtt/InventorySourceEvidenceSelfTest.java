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
    InventorySourceEvidence.Owner a=owner("char-a","bags","account-one");
    InventorySourceEvidence.Owner b=owner("char-b","bags","account-one");
    InventorySourceEvidence.CaptureProof pa=proof("char-a","bags",BAGS,"account-one",true,true,true);
    InventorySourceEvidence.CaptureProof pb=proof("char-b","bags",BAGS,"account-one",true,true,true);
    String raw=body(InventorySourceEvidence.parse("bags",bytes(BAGS)));
    check(raw.contains("\"quantity\":null")&&raw.contains("\"serializedQuantity\":17"),"raw source values not native known");
    check(raw.contains("\"serializedQuantityKind\":\"core_default_one\""),"actual source omitted count convention");
    Map<String,Object> disabled=InventorySourceEvidence.draft(java.util.Collections.emptySet(),"bags",a,bytes(BAGS),pa,START.plusSeconds(6),ZoneId.of("UTC"),16384);
    check(disabled.get("status").equals("unknown")&&disabled.get("fact")==null,"default off");
    Map<String,Object> da=draft("bags",a,BAGS,pa,16384);Map<String,Object> db=draft("bags",b,BAGS,pb,16384);
    String payload=body(da);
    check(da.get("status").equals("complete")&&payload.contains("\"quantity\":17")&&payload.contains("\"quantity\":1"),"native attested count including source one");
    check(payload.contains("\"itemId\":\"00000064\"")&&!payload.contains("\"itemId\":\"00000009\""),"template ID only, ignore nested essence");
    check(payload.contains("\"itemIndex\":12,\"bagIndex\":1,\"slotIndex\":0"),"actual layout join");
    check(payload.contains("\"boundToSourceId\":\"000000000000002A\",\"bindingStatus\":\"unknown\""),"raw binding not transferability");
    check(body(db).contains("\"subjectId\":\"char-b\"")&&!body(db).contains("char-a"),"separate char bags");
    check(payload.contains("\"observedAt\":null")&&payload.contains("\"observationNotBefore\":\"2026-03-01T10:00:00Z\""),"actual capture interval");
    Map<String,Object> own=draft("personal_bank",owner("char-a","personal_bank","account-one"),VAULT,proof("char-a","personal_bank",VAULT,"account-one",true,true,true),16384);
    check(body(own).contains("\"scope\":\"character\"")&&body(own).contains("\"slotIndex\":null,\"chestId\":1,\"serializedOrdinal\":0"),"vault chest actual, physical slot unknown");
    Map<String,Object> sharedA=draft("shared_bank",owner("char-a","shared_bank","account-one"),VAULT,proof("char-a","shared_bank",VAULT,"account-one",true,true,true),16384);
    Map<String,Object> sharedB=draft("shared_bank",owner("char-b","shared_bank","account-one"),VAULT,proof("char-b","shared_bank",VAULT,"account-one",true,true,true),16384);
    check(body(sharedA).equals(body(sharedB))&&body(sharedA).contains("\"scope\":\"account\"")&&body(sharedA).contains("\"subjectId\":\"account-one\""),"shared account world bank exact one draft, no character copy");
    Map<String,Object> mismatch=draft("shared_bank",owner("char-a","shared_bank","account-one"),VAULT,proof("char-a","shared_bank",VAULT,"other-account",true,true,true),16384);
    check(mismatch.get("fact")==null,"account mismatch withheld");
    Map<String,Object> empty=draft("personal_bank",owner("char-a","personal_bank","account-one"),EMPTY,proof("char-a","personal_bank",EMPTY,"account-one",true,true,true),16384);
    check(empty.get("status").equals("complete")&&body(empty).contains("\"occupiedSlots\":0"),"proved empty positive capacity");
    for(String x:new String[]{EMPTY,DEFAULT}){
      Map<String,Object> unknown=draft("personal_bank",owner("char-a","personal_bank","account-one"),x,proof("char-a","personal_bank",x,"account-one",false,false,false),16384);
      check(unknown.get("fact")==null,"unloaded never empty");
    }
    Map<String,Object> defaultFile=draft("personal_bank",owner("char-a","personal_bank","account-one"),DEFAULT,proof("char-a","personal_bank",DEFAULT,"account-one",true,true,true),16384);
    check(defaultFile.get("fact")==null,"default generated 0 capacity not proven empty");
    Map<String,Object> partial=draft("personal_bank",owner("char-a","personal_bank","account-one"),VAULT,proof("char-a","personal_bank",VAULT,"account-one",true,true,false),16384);
    check(partial.get("status").equals("partial")&&body(partial).contains("\"occupiedSlots\":null"),"partial positive items, total unknown");
    Map<String,Object> unproved=draft("bags",a,BAGS,null,16384);check(unproved.get("fact")==null,"fresh file alone not proof");
    Map<String,Object> big=draft("bags",a,BAGS,pa,2048);check(big.get("fact")!=null&&Boolean.TRUE.equals(big.get("requiresCanonicalFragments"))&&big.get("dataset").equals("inventory"),"logical large capture retained, canonical writer fragments");
    InventoryMultipart.Framed direct=InventoryMultipart.frame(da,"companion-fixture","test-a",START.plusSeconds(6),16384);
    check(direct.packets().size()==1&&direct.packets().get(0).topic().equals("lotro/observations/companion-fixture/progress/char-a/inventory"),"canonical inventory routing");
    check(sharedA.get("dataset").equals("inventory"),"shared account route matches the same stable dataset name");
    StringBuilder many=new StringBuilder("<vault max='2048' used='2048'><chest id='1'>");
    for(int j=0;j<2048;j++) many.append("<slot count='3'><item key='100'/></slot>");
    many.append("</chest></vault>");
    Map<String,Object> full=draft("shared_bank",owner("char-a","shared_bank","account-one"),many.toString(),proof("char-a","shared_bank",many.toString(),"account-one",true,true,true),16384);
    InventoryMultipart.Framed fragments=InventoryMultipart.frame(full,"companion-fixture","test-big",Instant.now(),131072);
    check(fragments.packets().size()>1&&fragments.packets().stream().allMatch(x->x.payload().length<=131072&&x.topic().startsWith("lotro/ingest/inventory/companion-fixture/test-big/")),"2048 slots framed bounded, no truncation");
    // Write only synthetic packets for cross-language TCP fixture.
    if(args.length==1){java.nio.file.Path dir=java.nio.file.Paths.get(args[0]);java.nio.file.Files.createDirectories(dir);
      for(int j=0;j<fragments.packets().size();j++)java.nio.file.Files.write(dir.resolve(String.format("%03d.json",j)),fragments.packets().get(j).payload());}

    try {draft("bags",a,BAGS.replace("count='17'","count='99'"),pa,16384);throw new AssertionError("digest mismatch accepted");}catch(IllegalArgumentException expected){}
    try {InventorySourceEvidence.parse("bags",bytes(BAGS.replace("index='13'","index='12'")));throw new AssertionError("duplicate bag slot accepted");}catch(IllegalArgumentException expected){}
    try {InventorySourceEvidence.parse("bags",bytes(BAGS.replace("0000000000000002","0000000000000001")));throw new AssertionError("duplicate instance accepted");}catch(IllegalArgumentException expected){}
    // Source-only count>1 exception: exact same-session save and pinned extractors,
    // but no independent singleton/all-recorded/complete proof.
    InventorySourceEvidence.CaptureProof pPartial=proof("char-a","bags",BAGS,"account-one",true,false,false);
    InventorySourceEvidence.ExplicitPartialProof pinned=new InventorySourceEvidence.ExplicitPartialProof(pPartial,true,"5.30","24.12");
    Map<String,Object> explicit=InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",a,bytes(BAGS),pinned,START.plusSeconds(6),ZoneId.of("UTC"),16384);
    check(explicit.get("status").equals("partial")&&body(explicit).contains("\"quantity\":17")
        &&!body(explicit).contains("\"quantity\":1,")&&!body(explicit).contains("0000000000000002")
        &&body(explicit).contains("\"occupiedSlots\":null")&&body(explicit).contains("\"serializationConsistent\":false"),"explicit positive subset only");
    check(draft("bags",a,BAGS,pPartial,16384).get("fact")==null,"normal gate still requires all recorded stacks");
    InventorySourceEvidence.ExplicitPartialProof wrongVersion=new InventorySourceEvidence.ExplicitPartialProof(pPartial,true,"5.31","24.12");
    InventorySourceEvidence.ExplicitPartialProof failedSave=new InventorySourceEvidence.ExplicitPartialProof(pPartial,false,"5.30","24.12");
    for(InventorySourceEvidence.ExplicitPartialProof evidence:new InventorySourceEvidence.ExplicitPartialProof[]{wrongVersion,failedSave,null}) {
      check(InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",a,bytes(BAGS),evidence,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,"missing/wrong version or failed save withheld");
    }
    check(InventorySourceEvidence.draftExplicitPartial(java.util.Collections.emptySet(),"bags",a,bytes(BAGS),pinned,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,"explicit path still disabled by default");
    try{InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",b,bytes(BAGS),pinned,START.plusSeconds(6),ZoneId.of("UTC"),16384);throw new AssertionError("owner mismatch accepted");}catch(IllegalArgumentException expected){}
    try{InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",a,bytes(BAGS.replace("count='17'","count='99'")),pinned,START.plusSeconds(6),ZoneId.of("UTC"),16384);throw new AssertionError("digest mismatch accepted");}catch(IllegalArgumentException expected){}
    String single=BAGS.replace("count='17'","count='1'");
    InventorySourceEvidence.ExplicitPartialProof onePinned=new InventorySourceEvidence.ExplicitPartialProof(proof("char-a","bags",single,"account-one",true,false,false),true,"5.30","24.12");
    check(InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",a,bytes(single),onePinned,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,"explicit or omitted singleton never an actual stack");
    String mismatched=VAULT.replace("used='2'","used='4'");
    InventorySourceEvidence.ExplicitPartialProof bankPinned=new InventorySourceEvidence.ExplicitPartialProof(proof("char-a","shared_bank",mismatched,"account-one",true,false,true),true,"5.30","24.12");
    Map<String,Object> sharedPartial=InventorySourceEvidence.draftExplicitPartial(ENABLED,"shared_bank",owner("char-a","shared_bank","account-one"),bytes(mismatched),bankPinned,START.plusSeconds(6),ZoneId.of("UTC"),16384);
    check(sharedPartial.get("status").equals("partial")&&body(sharedPartial).contains("\"quantity\":3")
        &&body(sharedPartial).contains("\"scope\":\"account\"")&&body(sharedPartial).contains("\"serializedOccupiedSlots\":4")
        &&body(sharedPartial).contains("\"chestId\":1,\"serializedOrdinal\":0")&&body(sharedPartial).contains("\"capacity\":null")
        &&!body(sharedPartial).contains("0000000000000012"),"mismatched shared bank remains partial and preserves provenance");
    check(InventorySourceEvidence.draftExplicitPartial(ENABLED,"shared_bank",owner("char-a","shared_bank","other-account"),bytes(mismatched),bankPinned,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,"wrong account withheld");
    InventorySourceEvidence.ExplicitPartialProof emptyPinned=new InventorySourceEvidence.ExplicitPartialProof(proof("char-a","personal_bank",EMPTY,"account-one",true,false,true),true,"5.30","24.12");
    check(InventorySourceEvidence.draftExplicitPartial(ENABLED,"personal_bank",owner("char-a","personal_bank","account-one"),bytes(EMPTY),emptyPinned,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,"no explicit row means no fact, not confirmed empty");
    // File change/unchanged content and a terminal-group indication do not
    // discriminate a successful writer receipt from a failed/unobserved save.
    // Even exact valid owner/time/hash and positive rows must fail at this gate.
    for(String after:new String[]{BAGS,BAGS.replace("count='17'","count='99'")}) {
      InventorySourceEvidence.CaptureProof digestOnly=proof("char-a","bags",after,"account-one",true,false,true);
      InventorySourceEvidence.ExplicitPartialProof noReceipt=new InventorySourceEvidence.ExplicitPartialProof(digestOnly,false,"5.30","24.12");
      check(InventorySourceEvidence.draftExplicitPartial(ENABLED,"bags",a,bytes(after),noReceipt,START.plusSeconds(6),ZoneId.of("UTC"),16384).get("fact")==null,
          "changed or unchanged exact file bytes are not a successful save receipt");
    }
    System.out.println("Inventory source evidence self-test passed.");
  }
}

package delta.games.lotro.integration.mqtt;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DirectDecodedInventoryDraftSelfTest {
  private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
  public static void main(String[] args) throws Exception {
    Instant start=Instant.parse("2026-01-01T10:00:00Z"), end=start.plusSeconds(5);
    ZoneId zone=ZoneId.of("UTC");
    InventorySourceEvidence.Owner owner=new InventorySourceEvidence.Owner("character:1","world:1","account:1","container:bags");
    String charId="0000000000000011";
    DirectDecodedInventoryDraft.Proof proof=new DirectDecodedInventoryDraft.Proof("bags",owner,charId,null,start,end,true,true,true,true,"fixture");
    List<DirectDecodedInventoryDraft.Row> input=java.util.Arrays.asList(
      new DirectDecodedInventoryDraft.Row("00000001",null,1,null,null,true,7),
      new DirectDecodedInventoryDraft.Row("00000002",null,2,null,null,false,null),
      new DirectDecodedInventoryDraft.Row("00000003",null,3,null,null,true,2),
      new DirectDecodedInventoryDraft.Row("00000003",null,3,null,null,false,null),
      new DirectDecodedInventoryDraft.Row("00000004",null,4,null,null,true,1),
      new DirectDecodedInventoryDraft.Row("00000005",null,5,null,null,true,0));
    Map<String,Object> no=DirectDecodedInventoryDraft.draft(java.util.Collections.singleton("bags"),"bags",owner,null,input,end,zone);
    check(no.get("fact")==null,"no proof no direct rows");
    Map<String,Object> draft=DirectDecodedInventoryDraft.draft(java.util.Collections.singleton("bags"),"bags",owner,proof,input,end,zone);
    check("partial".equals(draft.get("status")),"direct positive partial");
    Map<?,?> fact=(Map<?,?>)draft.get("fact"),value=(Map<?,?>)fact.get("value");
    List<?> rows=(List<?>)value.get("rows");
    check(rows.size()==2&&DirectDecodedInventoryDraft.FORMAT.equals(value.get("sourceFormat")),"duplicates/fallback/zero withheld");
    check(value.get("serializedCapacity")==null&&value.get("serializedOccupiedSlots")==null&&value.get("occupiedSlots")==null,"no full claim");
    check(!((Map<?,?>)rows.get(0)).containsKey("serializedQuantity"),"no fake serialized quantity");
    InventoryMultipart.Framed frame=InventoryMultipart.frame(draft,"producer","batch",end,16384);
    check(frame.packets().size()==1,"existing normal canonical upload");
    InventorySourceEvidence.Owner bank=new InventorySourceEvidence.Owner("character:1","world:1","account:1","container:bank");
    DirectDecodedInventoryDraft.Proof bankProof=new DirectDecodedInventoryDraft.Proof("personal_bank",bank,charId,charId,start,end,true,true,true,true,"fixture-bank");
    List<DirectDecodedInventoryDraft.Row> bankRows=java.util.Arrays.asList(
       new DirectDecodedInventoryDraft.Row("00000006","0000000000000006",null,1,"0000000000000099",true,3),
       new DirectDecodedInventoryDraft.Row("00000007","0000000000000007",null,1,charId,true,4));
    Map<String,Object> bankDraft=DirectDecodedInventoryDraft.draft(java.util.Collections.singleton("personal_bank"),"personal_bank",bank,bankProof,bankRows,end,zone);
    List<?> bankValue=(List<?>)((Map<?,?>)((Map<?,?>)bankDraft.get("fact")).get("value")).get("rows");
    check(bankValue.size()==1,"foreign owner excluded");
    check(((Map<?,?>)((Map<?,?>)bankValue.get(0)).get("location")).get("serializedOrdinal")==null,"no fictitious physical slot");
    List<DirectDecodedInventoryDraft.Row> skippedDuplicate=java.util.Arrays.asList(
       new DirectDecodedInventoryDraft.Row("00000007","0000000000000007",null,1,charId,true,4),
       new DirectDecodedInventoryDraft.Row("00000000","0000000000000007",null,null,charId,false,null),
       new DirectDecodedInventoryDraft.Row("00000008","0000000000000008",null,1,charId,true,2));
    Map<String,Object> duplicateDraft=DirectDecodedInventoryDraft.draft(java.util.Collections.singleton("personal_bank"),"personal_bank",bank,bankProof,skippedDuplicate,end,zone);
    List<?> remaining=(List<?>)((Map<?,?>)((Map<?,?>)duplicateDraft.get("fact")).get("value")).get("rows");
    check(remaining.size()==1&&"00000008".equals(((Map<?,?>)remaining.get(0)).get("itemId")),
        "unresolved descriptor with duplicate IID withholds locus, unrelated positive survives");
    System.out.println("DirectDecodedInventoryDraftSelfTest OK");
  }
}

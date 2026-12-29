package delta.games.lotro.integration.mqtt;

import static delta.games.lotro.integration.mqtt.CompanionSnapshot.object;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.hash;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Direct decoded-source observations, not the existing serialized XML source.
 * The native normal-import observer and B2 identity/status binding must supply
 * the facts. Never constructs a complete, empty, zero or current-total claim. */
final class DirectDecodedInventoryDraft {
  static final String FORMAT="companion-native-decoded-5.30";
  private DirectDecodedInventoryDraft() {}

  /** An independently bound ordinary import result. The application measures
   * this once and must not infer it from XML or a file timestamp. */
  record Proof(String group,InventorySourceEvidence.Owner owner,String nativeCharacterId,String nativeStorageOwnerId,
      Instant startedAt,Instant finishedAt,boolean observerOnImporterThread,
      boolean groupDone,boolean importFinished,boolean exactOwnerBinding,String evidenceId) {}

  /** One raw decoded descriptor observation prior to fallback, including absent
   * or invalid values so duplicates cannot hide behind filtering. */
  record Row(String itemId,String instanceId,Integer itemIndex,Integer chestId,String descriptorOwnerId,
      boolean decodedPropertyPresent,Integer decodedQuantity) {}

  private static Map<String,Object> withheld(String reason) {
    return object("status","unknown","reason",reason,"fact",null);
  }
  private static boolean hex(String s,int n) {
    return s!=null&&s.matches("[0-9A-F]{"+n+"}")&&!s.matches("0{"+n+"}");
  }
  private static boolean index(Integer n) {return n!=null&&n>=0;}

  static Map<String,Object> draft(Set<String> enabledGroups,String group,
      InventorySourceEvidence.Owner owner,Proof proof,List<Row> input,Instant exported,ZoneId zone) throws Exception {
    if(!InventorySourceEvidence.GROUPS.contains(group)||enabledGroups==null||
        !InventorySourceEvidence.GROUPS.containsAll(enabledGroups))throw new IllegalArgumentException("Invalid direct profile");
    if(!enabledGroups.contains(group))return withheld("disabled");
    if(proof==null||!proof.observerOnImporterThread()||!proof.groupDone()||!proof.importFinished()||
        !proof.exactOwnerBinding()||!hex(proof.nativeCharacterId(),16))
      return withheld("native_session_owner_unverified");
    if(owner==null||!owner.equals(proof.owner())||!group.equals(proof.group())
        ||proof.startedAt()==null||proof.finishedAt()==null||proof.finishedAt().isBefore(proof.startedAt())
        ||exported==null||exported.isBefore(proof.finishedAt())||zone==null||
        proof.evidenceId()==null||!proof.evidenceId().matches("[A-Za-z0-9._:-]{1,128}"))
      throw new IllegalArgumentException("Mismatched direct capture");
    boolean bags=group.equals("bags"),shared=group.equals("shared_bank");
    if(shared&&owner.accountId()==null)return withheld("account_world_link_unverified");
    if(!bags&&!hex(proof.nativeStorageOwnerId(),16))return withheld("native_vault_owner_unverified");
    if(input==null||input.isEmpty()||input.size()>InventorySourceEvidence.MAX_SLOTS)
      return withheld("no_bounded_descriptor_set");

    // Duplicate slot or instance (even if its other observation is invalid) invalidates that
    // individual locus. A vault descriptor uses exact instance identity, not serial order.
    Map<Integer,Integer> indices=new HashMap<>();
    Map<String,Integer> instances=new HashMap<>();
    for(Row row:input) {
      if(row==null)continue;
      if(bags&&index(row.itemIndex()))indices.merge(row.itemIndex(),1,Integer::sum);
      if(hex(row.instanceId(),16))instances.merge(row.instanceId(),1,Integer::sum);
    }
    List<Object> rows=new ArrayList<>();
    for(Row row:input) {
      if(row==null||!hex(row.itemId(),8)||!row.decodedPropertyPresent()||
          row.decodedQuantity()==null||row.decodedQuantity()<1||
          (row.instanceId()!=null&&!hex(row.instanceId(),16)))continue;
      if(row.instanceId()!=null&&instances.get(row.instanceId())!=1)continue;
      if(bags) {
        if(!index(row.itemIndex())||indices.get(row.itemIndex())!=1||row.chestId()!=null)continue;
      } else {
        if(row.itemIndex()!=null||!index(row.chestId())||row.instanceId()==null||
            !proof.nativeStorageOwnerId().equals(row.descriptorOwnerId()))continue;
      }
      rows.add(object("itemId",row.itemId(),"instanceId",row.instanceId(),"quantity",row.decodedQuantity(),
          "quantityStatus","known","quantityEvidence","decoded_explicit_property",
          "boundToSourceId",null,"bindingStatus","unknown",
          "location",object("itemIndex",row.itemIndex(),"bagIndex",null,"slotIndex",null,
              "chestId",row.chestId(),"serializedOrdinal",null)));
    }
    if(rows.isEmpty())return withheld("no_positive_unambiguous_decoded_rows");
    Map<String,Object> direct=object("sourceFormat",FORMAT,"containerKind",group,"worldId",owner.worldId(),"rows",rows);
    String digest=hash(InventoryMultipart.encode(direct));
    Map<String,Object> snapshot=object("sourceFormat",FORMAT,"containerKind",group,"worldId",owner.worldId(),
        "sourceSha256",digest,"serializedStatusTime",null,"serializedCapacity",null,"serializedOccupiedSlots",null,
        "serializationConsistent",false,"coverage","partial","capacity",null,"occupiedSlots",null,"rows",rows);
    String subject=shared?owner.accountId():owner.characterId();
    Map<String,Object> fact=object("scope",shared?"account":"character","subjectId",subject,
        "reference",object("type","inventoryContainer","id",owner.containerId()),"field",InventorySourceEvidence.FIELD,
        "status","known","value",snapshot,"observedAt",null,"observationNotBefore",proof.startedAt().toString(),
        "observationNotAfter",proof.finishedAt().toString(),"importedAt",exported.toString(),
        "source",object("kind","companion","recordId",digest+":"+group,"revision",digest,
            "evidence","successful bound ordinary import decoded positive partial rows "+proof.evidenceId()+"; direct rows SHA256="+digest),
        "coverage",object("state","partial"));
    String date=proof.startedAt().atZone(zone).toLocalDate().toString();
    if(date.equals(proof.finishedAt().atZone(zone).toLocalDate().toString())){
      fact.put("observationDate",date);fact.put("observationTimeZone",zone.getId());
    }
    if(InventoryMultipart.encode(fact).length+4096>InventoryMultipart.MAX_BATCH)
      return withheld("direct_capture_exceeds_batch_bound");
    return object("status","partial","kind",shared?"account":"progress","subjectId",subject,
        "dataset","inventory","sourceGroup",group,"schemaRevision",3,"fact",fact,"operational",false);
  }
}

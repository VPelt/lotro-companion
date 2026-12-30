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
  static final class Proof {
    private final String group;
    private final InventorySourceEvidence.Owner owner;
    private final String nativeCharacterId;
    private final String nativeStorageOwnerId;
    private final Instant startedAt;
    private final Instant finishedAt;
    private final boolean observerOnImporterThread;
    private final boolean groupDone;
    private final boolean importFinished;
    private final boolean exactOwnerBinding;
    private final String evidenceId;
    Proof(String group, InventorySourceEvidence.Owner owner, String nativeCharacterId, String nativeStorageOwnerId, Instant startedAt, Instant finishedAt, boolean observerOnImporterThread, boolean groupDone, boolean importFinished, boolean exactOwnerBinding, String evidenceId) {
      this.group=group;
      this.owner=owner;
      this.nativeCharacterId=nativeCharacterId;
      this.nativeStorageOwnerId=nativeStorageOwnerId;
      this.startedAt=startedAt;
      this.finishedAt=finishedAt;
      this.observerOnImporterThread=observerOnImporterThread;
      this.groupDone=groupDone;
      this.importFinished=importFinished;
      this.exactOwnerBinding=exactOwnerBinding;
      this.evidenceId=evidenceId;
    }
    public String group() { return group; }
    public InventorySourceEvidence.Owner owner() { return owner; }
    public String nativeCharacterId() { return nativeCharacterId; }
    public String nativeStorageOwnerId() { return nativeStorageOwnerId; }
    public Instant startedAt() { return startedAt; }
    public Instant finishedAt() { return finishedAt; }
    public boolean observerOnImporterThread() { return observerOnImporterThread; }
    public boolean groupDone() { return groupDone; }
    public boolean importFinished() { return importFinished; }
    public boolean exactOwnerBinding() { return exactOwnerBinding; }
    public String evidenceId() { return evidenceId; }
    @Override public boolean equals(Object other) {
      if(this==other)return true;
      if(!(other instanceof Proof))return false;
      Proof o=(Proof)other;
      return java.util.Objects.equals(group,o.group) && java.util.Objects.equals(owner,o.owner) && java.util.Objects.equals(nativeCharacterId,o.nativeCharacterId) && java.util.Objects.equals(nativeStorageOwnerId,o.nativeStorageOwnerId) && java.util.Objects.equals(startedAt,o.startedAt) && java.util.Objects.equals(finishedAt,o.finishedAt) && observerOnImporterThread==o.observerOnImporterThread && groupDone==o.groupDone && importFinished==o.importFinished && exactOwnerBinding==o.exactOwnerBinding && java.util.Objects.equals(evidenceId,o.evidenceId);
    }
    @Override public int hashCode() {
      int h=0;
      h=31*h+java.util.Objects.hashCode(group);
      h=31*h+java.util.Objects.hashCode(owner);
      h=31*h+java.util.Objects.hashCode(nativeCharacterId);
      h=31*h+java.util.Objects.hashCode(nativeStorageOwnerId);
      h=31*h+java.util.Objects.hashCode(startedAt);
      h=31*h+java.util.Objects.hashCode(finishedAt);
      h=31*h+Boolean.hashCode(observerOnImporterThread);
      h=31*h+Boolean.hashCode(groupDone);
      h=31*h+Boolean.hashCode(importFinished);
      h=31*h+Boolean.hashCode(exactOwnerBinding);
      h=31*h+java.util.Objects.hashCode(evidenceId);
      return h;
    }
    @Override public String toString() { return "Proof[" + "group=" + group + ", " + "owner=" + owner + ", " + "nativeCharacterId=" + nativeCharacterId + ", " + "nativeStorageOwnerId=" + nativeStorageOwnerId + ", " + "startedAt=" + startedAt + ", " + "finishedAt=" + finishedAt + ", " + "observerOnImporterThread=" + observerOnImporterThread + ", " + "groupDone=" + groupDone + ", " + "importFinished=" + importFinished + ", " + "exactOwnerBinding=" + exactOwnerBinding + ", " + "evidenceId=" + evidenceId + "]"; }
  }

  /** One raw decoded descriptor observation prior to fallback, including absent
   * or invalid values so duplicates cannot hide behind filtering. */
  static final class Row {
    private final String itemId;
    private final String instanceId;
    private final Integer itemIndex;
    private final Integer chestId;
    private final String descriptorOwnerId;
    private final boolean decodedPropertyPresent;
    private final Integer decodedQuantity;
    Row(String itemId, String instanceId, Integer itemIndex, Integer chestId, String descriptorOwnerId, boolean decodedPropertyPresent, Integer decodedQuantity) {
      this.itemId=itemId;
      this.instanceId=instanceId;
      this.itemIndex=itemIndex;
      this.chestId=chestId;
      this.descriptorOwnerId=descriptorOwnerId;
      this.decodedPropertyPresent=decodedPropertyPresent;
      this.decodedQuantity=decodedQuantity;
    }
    public String itemId() { return itemId; }
    public String instanceId() { return instanceId; }
    public Integer itemIndex() { return itemIndex; }
    public Integer chestId() { return chestId; }
    public String descriptorOwnerId() { return descriptorOwnerId; }
    public boolean decodedPropertyPresent() { return decodedPropertyPresent; }
    public Integer decodedQuantity() { return decodedQuantity; }
    @Override public boolean equals(Object other) {
      if(this==other)return true;
      if(!(other instanceof Row))return false;
      Row o=(Row)other;
      return java.util.Objects.equals(itemId,o.itemId) && java.util.Objects.equals(instanceId,o.instanceId) && java.util.Objects.equals(itemIndex,o.itemIndex) && java.util.Objects.equals(chestId,o.chestId) && java.util.Objects.equals(descriptorOwnerId,o.descriptorOwnerId) && decodedPropertyPresent==o.decodedPropertyPresent && java.util.Objects.equals(decodedQuantity,o.decodedQuantity);
    }
    @Override public int hashCode() {
      int h=0;
      h=31*h+java.util.Objects.hashCode(itemId);
      h=31*h+java.util.Objects.hashCode(instanceId);
      h=31*h+java.util.Objects.hashCode(itemIndex);
      h=31*h+java.util.Objects.hashCode(chestId);
      h=31*h+java.util.Objects.hashCode(descriptorOwnerId);
      h=31*h+Boolean.hashCode(decodedPropertyPresent);
      h=31*h+java.util.Objects.hashCode(decodedQuantity);
      return h;
    }
    @Override public String toString() { return "Row[" + "itemId=" + itemId + ", " + "instanceId=" + instanceId + ", " + "itemIndex=" + itemIndex + ", " + "chestId=" + chestId + ", " + "descriptorOwnerId=" + descriptorOwnerId + ", " + "decodedPropertyPresent=" + decodedPropertyPresent + ", " + "decodedQuantity=" + decodedQuantity + "]"; }
  }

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

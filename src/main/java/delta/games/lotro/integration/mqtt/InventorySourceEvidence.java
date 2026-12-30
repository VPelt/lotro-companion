package delta.games.lotro.integration.mqtt;

import static delta.games.lotro.integration.mqtt.CompanionSnapshot.object;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.json;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.hash;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** D4a pure staged source adapter. No native extraction, file creation, MQTT or item action. */
final class InventorySourceEvidence {
  static final String FIELD="inventorySourceSnapshot";
  static final String FORMAT="companion-core-24.12-storage-xml";
  static final Set<String> GROUPS=java.util.Collections.unmodifiableSet(new HashSet<>(java.util.Arrays.asList("bags","personal_bank","shared_bank")));
  static final int MAX_SLOTS=2048;
  private InventorySourceEvidence() {}

  /** Approved private mapping supplied by the commissioning caller. Character alias already
   * resolved by B2, account link must match independent native account+world evidence.
   * Container is one stable reviewed container id for this group+owner+world.
   */
  static final class Owner {
    private final String characterId;
    private final String worldId;
    private final String accountId;
    private final String containerId;
    Owner(String characterId, String worldId, String accountId, String containerId) {
      CanonicalProfile.segment(characterId); CanonicalProfile.segment(worldId);
      CanonicalProfile.segment(containerId);
      if(accountId!=null) CanonicalProfile.segment(accountId);
      this.characterId=characterId;
      this.worldId=worldId;
      this.accountId=accountId;
      this.containerId=containerId;
    }
    public String characterId() { return characterId; }
    public String worldId() { return worldId; }
    public String accountId() { return accountId; }
    public String containerId() { return containerId; }
    @Override public boolean equals(Object other) {
      if(this==other)return true;
      if(!(other instanceof Owner))return false;
      Owner o=(Owner)other;
      return java.util.Objects.equals(characterId,o.characterId) && java.util.Objects.equals(worldId,o.worldId) && java.util.Objects.equals(accountId,o.accountId) && java.util.Objects.equals(containerId,o.containerId);
    }
    @Override public int hashCode() {
      int h=0;
      h=31*h+java.util.Objects.hashCode(characterId);
      h=31*h+java.util.Objects.hashCode(worldId);
      h=31*h+java.util.Objects.hashCode(accountId);
      h=31*h+java.util.Objects.hashCode(containerId);
      return h;
    }
    @Override public String toString() { return "Owner[" + "characterId=" + characterId + ", " + "worldId=" + worldId + ", " + "accountId=" + accountId + ", " + "containerId=" + containerId + "]"; }
  }

  /** Only construct from a proven actual native capture callback, NOT from file modification,
   * status timestamp, file presence or FINISHED alone. Exact bytes must match digest.
   * Whole capture complete is an independent proof from loaded/positive rows.
   * For shared bank accountId/worldId must be independently attested native owner mapping.
   */
  static final class CaptureProof {
    private final String group;
    private final String characterId;
    private final String worldId;
    private final String accountId;
    private final String sourceSha256;
    private final Instant captureStart;
    private final Instant captureEnd;
    private final boolean loaded;
    private final boolean allRecordedStacksPositiveAndExact;
    private final boolean entireContainerCaptured;
    private final String evidenceId;
    CaptureProof(String group, String characterId, String worldId, String accountId, String sourceSha256, Instant captureStart, Instant captureEnd, boolean loaded, boolean allRecordedStacksPositiveAndExact, boolean entireContainerCaptured, String evidenceId) {
      if(!GROUPS.contains(group)||characterId==null||worldId==null||sourceSha256==null||!sourceSha256.matches("[0-9a-f]{64}")
          ||captureStart==null||captureEnd==null||captureEnd.isBefore(captureStart)
          ||evidenceId==null||evidenceId.codePoints().allMatch(Character::isWhitespace)||evidenceId.length()>128||evidenceId.chars().anyMatch(c->c<32))
        throw new IllegalArgumentException("Invalid capture proof");
      this.group=group;
      this.characterId=characterId;
      this.worldId=worldId;
      this.accountId=accountId;
      this.sourceSha256=sourceSha256;
      this.captureStart=captureStart;
      this.captureEnd=captureEnd;
      this.loaded=loaded;
      this.allRecordedStacksPositiveAndExact=allRecordedStacksPositiveAndExact;
      this.entireContainerCaptured=entireContainerCaptured;
      this.evidenceId=evidenceId;
    }
    public String group() { return group; }
    public String characterId() { return characterId; }
    public String worldId() { return worldId; }
    public String accountId() { return accountId; }
    public String sourceSha256() { return sourceSha256; }
    public Instant captureStart() { return captureStart; }
    public Instant captureEnd() { return captureEnd; }
    public boolean loaded() { return loaded; }
    public boolean allRecordedStacksPositiveAndExact() { return allRecordedStacksPositiveAndExact; }
    public boolean entireContainerCaptured() { return entireContainerCaptured; }
    public String evidenceId() { return evidenceId; }
    @Override public boolean equals(Object other) {
      if(this==other)return true;
      if(!(other instanceof CaptureProof))return false;
      CaptureProof o=(CaptureProof)other;
      return java.util.Objects.equals(group,o.group) && java.util.Objects.equals(characterId,o.characterId) && java.util.Objects.equals(worldId,o.worldId) && java.util.Objects.equals(accountId,o.accountId) && java.util.Objects.equals(sourceSha256,o.sourceSha256) && java.util.Objects.equals(captureStart,o.captureStart) && java.util.Objects.equals(captureEnd,o.captureEnd) && loaded==o.loaded && allRecordedStacksPositiveAndExact==o.allRecordedStacksPositiveAndExact && entireContainerCaptured==o.entireContainerCaptured && java.util.Objects.equals(evidenceId,o.evidenceId);
    }
    @Override public int hashCode() {
      int h=0;
      h=31*h+java.util.Objects.hashCode(group);
      h=31*h+java.util.Objects.hashCode(characterId);
      h=31*h+java.util.Objects.hashCode(worldId);
      h=31*h+java.util.Objects.hashCode(accountId);
      h=31*h+java.util.Objects.hashCode(sourceSha256);
      h=31*h+java.util.Objects.hashCode(captureStart);
      h=31*h+java.util.Objects.hashCode(captureEnd);
      h=31*h+Boolean.hashCode(loaded);
      h=31*h+Boolean.hashCode(allRecordedStacksPositiveAndExact);
      h=31*h+Boolean.hashCode(entireContainerCaptured);
      h=31*h+java.util.Objects.hashCode(evidenceId);
      return h;
    }
    @Override public String toString() { return "CaptureProof[" + "group=" + group + ", " + "characterId=" + characterId + ", " + "worldId=" + worldId + ", " + "accountId=" + accountId + ", " + "sourceSha256=" + sourceSha256 + ", " + "captureStart=" + captureStart + ", " + "captureEnd=" + captureEnd + ", " + "loaded=" + loaded + ", " + "allRecordedStacksPositiveAndExact=" + allRecordedStacksPositiveAndExact + ", " + "entireContainerCaptured=" + entireContainerCaptured + ", " + "evidenceId=" + evidenceId + "]"; }
  }

  /** Internal proof supplied ONLY by the existing import integration when it can
   * attest that this exact serialized capture was saved by the pinned extractor
   * versions during a successful native group for the independently verified
   * owner, world and capture interval. File mtime, XML status or DONE alone
   * cannot establish this. No caller/route currently constructs this at runtime.
   * The raw count>1 exception proves those rows only, not loaded/full coverage.
   */
  static final class ExplicitPartialProof {
    private final CaptureProof capture;
    private final boolean exactSaveSucceeded;
    private final String extractorVersion;
    private final String coreVersion;
    ExplicitPartialProof(CaptureProof capture, boolean exactSaveSucceeded, String extractorVersion, String coreVersion) {
      this.capture=capture;
      this.exactSaveSucceeded=exactSaveSucceeded;
      this.extractorVersion=extractorVersion;
      this.coreVersion=coreVersion;
    }
    public CaptureProof capture() { return capture; }
    public boolean exactSaveSucceeded() { return exactSaveSucceeded; }
    public String extractorVersion() { return extractorVersion; }
    public String coreVersion() { return coreVersion; }
    @Override public boolean equals(Object other) {
      if(this==other)return true;
      if(!(other instanceof ExplicitPartialProof))return false;
      ExplicitPartialProof o=(ExplicitPartialProof)other;
      return java.util.Objects.equals(capture,o.capture) && exactSaveSucceeded==o.exactSaveSucceeded && java.util.Objects.equals(extractorVersion,o.extractorVersion) && java.util.Objects.equals(coreVersion,o.coreVersion);
    }
    @Override public int hashCode() {
      int h=0;
      h=31*h+java.util.Objects.hashCode(capture);
      h=31*h+Boolean.hashCode(exactSaveSucceeded);
      h=31*h+java.util.Objects.hashCode(extractorVersion);
      h=31*h+java.util.Objects.hashCode(coreVersion);
      return h;
    }
    @Override public String toString() { return "ExplicitPartialProof[" + "capture=" + capture + ", " + "exactSaveSucceeded=" + exactSaveSucceeded + ", " + "extractorVersion=" + extractorVersion + ", " + "coreVersion=" + coreVersion + "]"; }
  }

  /** Raw parse evidence never implies that the game loaded, observed, or completely enumerated storage. */
  static Map<String,Object> parse(String group,byte[] xml) throws Exception {
    if(!GROUPS.contains(group)||xml==null||xml.length>CompanionSnapshot.MAX_XML_BYTES)throw new IllegalArgumentException("Unsupported storage source");
    DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
    f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
    f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
    f.setFeature("http://xml.org/sax/features/external-general-entities",false);
    f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
    f.setXIncludeAware(false); f.setExpandEntityReferences(false);
    f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,""); f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
    Element root=f.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
    boolean bags=group.equals("bags");
    if(!root.getTagName().equals(bags?"bags":"vault"))throw new IllegalArgumentException("Unexpected storage root");
    Long max=number(root,"max",false), used=bags?null:number(root,"used",false);
    List<Element> statuses=children(root,"status");
    if(statuses.size()>1)throw new IllegalArgumentException("Duplicate storage status");
    Long time=statuses.isEmpty()?null:nonNegativeLong(statuses.get(0),"time");
    List<Map<String,Object>> rows=new ArrayList<>();
    Set<String> instances=new HashSet<>();
    Set<Long> occupied=new HashSet<>();
    if(bags) {
      // Bag item index is the exact unique source join key. Layout is optional and may be absent.
      Map<Long,long[]> layout=new HashMap<>();
      Set<Long> bagsSeen=new HashSet<>();
      for(Element setup:children(root,"setup")) {
        Long bi=number(setup,"bagIndex",true), size=number(setup,"bagSize",true);
        if(!bagsSeen.add(bi))throw new IllegalArgumentException("Duplicate bag index");
        Set<Long> positions=new HashSet<>();
        for(Element pos:children(setup,"slotSetup")) {
          Long slot=number(pos,"slotIndex",true), item=number(pos,"itemIndex",true);
          if(slot>=size||!positions.add(slot)||layout.putIfAbsent(item,new long[]{bi,slot})!=null)
            throw new IllegalArgumentException("Ambiguous bag layout");
        }
      }
      for(Element slot:children(root,"slot")) {
        Long index=number(slot,"index",true);
        if(!occupied.add(index))throw new IllegalArgumentException("Duplicate bag item index");
        long[] mapped=layout.get(index);
        rows.add(item(slot,instances,object("itemIndex",index,"bagIndex",mapped==null?null:mapped[0],
            "slotIndex",mapped==null?null:mapped[1],"chestId",null,"serializedOrdinal",null)));
        if(rows.size()>MAX_SLOTS)throw new IllegalArgumentException("Storage slot bound");
      }
      used=(long)occupied.size();
    } else {
      Set<Long> chests=new HashSet<>();
      for(Element chest:children(root,"chest")) {
        Long id=number(chest,"id",true);
        if(!chests.add(id))throw new IllegalArgumentException("Duplicate vault chest");
        int ordinal=0;
        for(Element slot:children(chest,"slot")) {
          // Writer has NO actual vault slot index. Serial order is not a stable slot identity.
          rows.add(item(slot,instances,object("itemIndex",null,"bagIndex",null,"slotIndex",null,
              "chestId",id,"serializedOrdinal",ordinal++)));
          if(rows.size()>MAX_SLOTS)throw new IllegalArgumentException("Storage slot bound");
        }
      }
    }
    boolean consistent=max!=null&&max>0&&used!=null&&used<=max&&used==rows.size();
    return object("sourceFormat",FORMAT,"containerKind",group,"sourceSha256",hash(xml),
        "serializedStatusTime",time,"serializedCapacity",max,"serializedOccupiedSlots",used,
        "serializationConsistent",consistent,"coverage","unknown","rows",rows);
  }

  private static Map<String,Object> item(Element slot,Set<String> instances,Map<String,Object> location) {
    List<Element> found=children(slot,"item");
    if(found.size()!=1)throw new IllegalArgumentException("Missing or duplicate direct item");
    Element item=found.get(0);
    String id=itemId(item);
    // Writer only writes count when >1; reader defaults to 1. Actual positive occupied stack is
    // established independently by CaptureProof, since CountedItem itself does not prohibit zero.
    Long serialized=slot.hasAttribute("count")?number(slot,"count",true):1L;
    if(serialized<1)throw new IllegalArgumentException("Nonpositive serialized stack");
    String instance=optionalInternalId(item,"instanceId"), boundTo=optionalInternalId(item,"boundTo");
    if(instance!=null&&!instances.add(instance))throw new IllegalArgumentException("Duplicate item instance in one container");
    return object("itemId",id,"instanceId",instance,"quantity",null,"quantityStatus","unknown",
        "serializedQuantity",serialized,"serializedQuantityKind",slot.hasAttribute("count")?"explicit":"core_default_one",
        "boundToSourceId",boundTo,"bindingStatus","unknown","location",location);
  }

  private static String itemId(Element e) {
    // Decimal Java int (allow equivalent unsigned representation), uppercase exact 32-bit template ID.
    if(!e.hasAttribute("key"))return null;
    try {
      long n=Long.parseLong(e.getAttribute("key"));
      if(n<Integer.MIN_VALUE||n>0xffffffffL||n==0)return null;
      return String.format(Locale.ROOT,"%08X",n&0xffffffffL);
    } catch(NumberFormatException ex) { return null; }
  }
  private static String optionalInternalId(Element e,String attr) {
    String value=e.getAttribute(attr); // core pinned asPersistedString 16 uppercase hex
    return value.matches("[0-9A-Fa-f]{16}")&&!value.matches("0{16}")?value.toUpperCase(Locale.ROOT):null;
  }
  private static Long number(Element e,String attr,boolean required) {
    if(!e.hasAttribute(attr)) {
      if(required)throw new IllegalArgumentException("Missing "+attr);
      return null;
    }
    Long n=nonNegativeLong(e,attr);
    if(n==null||n>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid "+attr);
    return n;
  }
  private static Long nonNegativeLong(Element e,String attr) {
    if(!e.hasAttribute(attr))return null;
    try { long n=Long.parseLong(e.getAttribute(attr));return n>=0?n:null; } catch(NumberFormatException ex) {return null;}
  }
  private static List<Element> children(Element e,String tag) {
    List<Element> out=new ArrayList<>();
    for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())
      if(n instanceof Element && tag.equals(n.getNodeName()))out.add((Element)n);
    return out;
  }

  /** Staged one-container draft. Empty unverified/unloaded never produces a write, including
   * zero-capacity default file; no inferred account linkage. The supplied profile defaults off.
   * D4b must admit this typed field/atomic snapshot before a reviewed transport is connected.
   */
  static Map<String,Object> draft(Set<String> enabledGroups,String group,Owner owner,byte[] xml,
      CaptureProof proof,Instant exported,ZoneId zone,int pageBytes) throws Exception {
    return draftRows(enabledGroups,group,owner,xml,proof,exported,zone,pageBytes,false);
  }

  /** Source-only partial-row draft. The native 5.30 extractor uses literal
   * fallback 1 when either bags Inventory_Quantity or bank
   * Bank_Repository_Quantity is absent; pinned Core 24.12 serializes count
   * only for >1. Thus exact saved explicit count >1 proves that individual
   * quantity was not the fallback. No singleton or complete claim follows.
   */
  static Map<String,Object> draftExplicitPartial(Set<String> enabledGroups,String group,Owner owner,byte[] xml,
      ExplicitPartialProof proof,Instant exported,ZoneId zone,int pageBytes) throws Exception {
    if(proof==null||!proof.exactSaveSucceeded()||!"5.30".equals(proof.extractorVersion())
        ||!"24.12".equals(proof.coreVersion()))
      return object("status","unknown","reason","exact_pinned_save_unverified","fact",null);
    return draftRows(enabledGroups,group,owner,xml,proof.capture(),exported,zone,pageBytes,true);
  }

  @SuppressWarnings("unchecked")
  private static Map<String,Object> draftRows(Set<String> enabledGroups,String group,Owner owner,byte[] xml,
      CaptureProof proof,Instant exported,ZoneId zone,int pageBytes,boolean explicitOnly) throws Exception {
    if(!GROUPS.contains(group)||enabledGroups==null||!GROUPS.containsAll(enabledGroups)
        ||pageBytes<2048||pageBytes>128*1024)throw new IllegalArgumentException("Invalid staged profile");
    if(!enabledGroups.contains(group))return object("status","unknown","reason","disabled","fact",null);
    if(proof==null||!proof.loaded()||(!explicitOnly&&!proof.allRecordedStacksPositiveAndExact()))
      return object("status","unknown","reason","native_capture_unverified_or_unloaded","fact",null);
    if(!group.equals(proof.group())||!owner.characterId().equals(proof.characterId())||
        !owner.worldId().equals(proof.worldId())||exported.isBefore(proof.captureEnd()))
      throw new IllegalArgumentException("Capture proof scope/time mismatch");
    boolean shared=group.equals("shared_bank");
    if(shared&&(owner.accountId()==null||!owner.accountId().equals(proof.accountId())))
      return object("status","unknown","reason","account_world_link_unverified","fact",null);
    Map<String,Object> source=parse(group,xml);
    if(!source.get("sourceSha256").equals(proof.sourceSha256()))throw new IllegalArgumentException("Capture bytes mismatch");
    List<Map<String,Object>> rows=(List<Map<String,Object>>)source.get("rows");
    if(explicitOnly) {
      // Preserve source capacity/used diagnostics; never promote inferred
      // or unidentified rows. Validator defines consistency against emitted
      // rows; the independent full-container flag is always false here.
      rows=new ArrayList<>(rows.stream().filter(row->row.get("itemId")!=null
          &&"explicit".equals(row.get("serializedQuantityKind"))
          &&((Long)row.get("serializedQuantity"))>1L).collect(java.util.stream.Collectors.collectingAndThen(java.util.stream.Collectors.toList(),java.util.Collections::unmodifiableList)));
      source.put("rows",rows);
      Long max=(Long)source.get("serializedCapacity"),used=(Long)source.get("serializedOccupiedSlots");
      source.put("serializationConsistent",max!=null&&max>0&&used!=null&&used<=max&&used==rows.size());
    }
    boolean allIdentified=true;
    for(Map<String,Object> row:rows) {
      if(row.get("itemId")==null){allIdentified=false;continue;}
      row.put("quantity",row.get("serializedQuantity")); row.put("quantityStatus","known");
      // boundTo is a source-specific ID, NOT verified transferable/unbound status or another account.
    }
    boolean complete=!explicitOnly&&proof.entireContainerCaptured()&&Boolean.TRUE.equals(source.get("serializationConsistent"))&&allIdentified;
    if(rows.isEmpty()&&!complete)return object("status","unknown","reason",explicitOnly?"no_verified_explicit_stack":"empty_not_proven","fact",null);
    String coverage=complete?"complete":"partial";
    source.put("coverage",coverage);
    source.put("worldId",owner.worldId());
    source.put("capacity",complete?source.get("serializedCapacity"):null);
    source.put("occupiedSlots",complete?source.get("serializedOccupiedSlots"):null);
    String subject=shared?owner.accountId():owner.characterId();
    Map<String,Object> fact=object("scope",shared?"account":"character","subjectId",subject,
        "reference",object("type","inventoryContainer","id",owner.containerId()),"field",FIELD,
        "status","known","value",source,"observedAt",null,"observationNotBefore",proof.captureStart().toString(),
        "observationNotAfter",proof.captureEnd().toString(),"importedAt",exported.toString(),
        "source",object("kind","companion","recordId",proof.sourceSha256()+":"+group,"revision",proof.sourceSha256(),
            "evidence",(explicitOnly?"attested exact native saved explicit count>1 subset ":"attested native positive stack capture ")+proof.evidenceId()+"; "+coverage+" scope; source bytes sha256="+proof.sourceSha256()),
        "coverage",object("state","partial")); // one field, snapshot completeness is typed inside value
    String date=proof.captureStart().atZone(zone).toLocalDate().toString();
    if(date.equals(proof.captureEnd().atZone(zone).toLocalDate().toString())) {
      fact.put("observationDate",date);fact.put("observationTimeZone",zone.getId());
    }
    // D4b now supports atomic writer-owned canonical fragments. One logical
    // capture remains one source fact; the writer, not the producer, chooses
    // physical page boundaries. The full actual wire message is separately
    // bounded in InventoryMultipart.frame() before any publisher can send it.
    int bytes=json(fact).getBytes(StandardCharsets.UTF_8).length;
    if(bytes+4096>InventoryMultipart.MAX_BATCH)
      return object("status","unknown","reason","inventory_capture_exceeds_batch_bound","fact",null,"rowCount",rows.size());
    return object("status",coverage,"kind",shared?"account":"progress","subjectId",subject,
        "dataset","inventory","sourceGroup",group,"schemaRevision",3,"fact",fact,
        "requiresCanonicalFragments",bytes+1024>pageBytes,"operational",false);
  }
}

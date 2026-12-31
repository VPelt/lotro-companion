package delta.games.lotro.integration.mqtt;

import static delta.games.lotro.integration.mqtt.CompanionSnapshot.object;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.json;
import static delta.games.lotro.integration.mqtt.CompanionSnapshot.hash;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** B3 producer-only adapter. No canonical state/discovery writes; facts are individually scoped. */
final class CanonicalObservation {
  static final int MAX_MESSAGE_BYTES=110*1024; // below B3 default 128 KiB, configurable broker lower bound must be checked
  static final int MAX_MESSAGES=256;
  final String topic,id;
  final byte[] payload;
  final int facts;
  private CanonicalObservation(String topic,String id,byte[] payload,int facts) {
    this.topic=topic; this.id=id; this.payload=payload; this.facts=facts;
  }
  static final class Result {
    final List<CanonicalObservation> messages;
    final int withheld;
    Result(List<CanonicalObservation> messages,int withheld) {
      this.messages=Collections.unmodifiableList(new ArrayList<>(messages)); this.withheld=withheld;
    }
  }

  static Result convert(CanonicalProfile profile,String group,byte[] xml,String character,String world,
      Instant captureStart,Instant fileWrittenAt,Instant exportAt,ZoneId zone) throws Exception {
    return convert(profile,group,xml,character,world,captureStart,fileWrittenAt,exportAt,exportAt,zone);
  }

  /** Queued exports preserve the actual captured import time, while the
   * transport sentAt reflects this upload attempt. */
  static Result convert(CanonicalProfile profile,String group,byte[] xml,String character,String world,
      Instant captureStart,Instant fileWrittenAt,Instant exportAt,Instant sentAt,ZoneId zone) throws Exception {
    String subject=profile.subject(world,character);
    if(subject==null) throw new IllegalArgumentException("Unregistered character/world");
    if(sentAt.isBefore(exportAt)) throw new IllegalArgumentException("Upload precedes captured export");
    if(fileWrittenAt.isBefore(captureStart)||exportAt.isBefore(fileWrittenAt))
      throw new IllegalArgumentException("Not a fresh proven import interval");
    String date=captureStart.atZone(zone).toLocalDate().toString();
    if(!date.equals(fileWrittenAt.atZone(zone).toLocalDate().toString())) {
      if(!profile.intervalEvidenceGroups.contains(group)) throw new IllegalArgumentException("Import spans two observation days; no exact per-field time available");
      date=null;
    }
    Map<String,Object> parsed=CompanionSnapshot.parse(group,xml,character,date,true);
    String sha=(String)parsed.get("sha256");
    String evidence="successful live import; possible capture window=["+captureStart+","+fileWrittenAt+
        "]; end is file modification, not exact capture; no per-field timestamp asserted; sha256="+sha;
    Builder b=new Builder(profile,subject,group,date,sha,evidence,exportAt,sentAt,captureStart,fileWrittenAt,zone);
    b.map(group,parsed);
    return new Result(b.messages(),b.withheld);
  }

  private static final class Builder {
  private final CanonicalProfile profile;
  private final String subject,dataset,observationDate,sha,evidence,exported,sent;
  private final Instant captureStart,fileWrittenAt;
  private final ZoneId zone;
  private final Map<String,List<Map<String,Object>>> groups=new LinkedHashMap<>();
  private int withheld;
  private Builder(CanonicalProfile profile,String subject,String dataset,
      String observationDate,String sha,String evidence,Instant exportAt,Instant sentAt,Instant captureStart,Instant fileWrittenAt,ZoneId zone) {
    this.profile=profile; this.subject=subject; this.dataset=dataset; this.observationDate=observationDate;
    this.sha=sha; this.evidence=evidence; this.exported=exportAt.toString(); this.sent=sentAt.toString(); this.captureStart=captureStart; this.fileWrittenAt=fileWrittenAt; this.zone=zone;
  }

  @SuppressWarnings("unchecked")
  private static Map<String,Object> map(Object v) { return (Map<String,Object>)v; }
  @SuppressWarnings("unchecked")
  private static List<Object> list(Object v) { return (List<Object>)v; }
  private static Map<String,Object> ref(String type,String id) { return object("type",type,"id",id); }
  private void put(String type,String id,String field,Object value) {
    if(value==null) { withheld++; return; }
    if(id==null||id.equals("00000000")) { withheld++; return; }
    CanonicalProfile.reference(id);
    String key=type+":"+id;
    Map<String,Object> fact=object("scope","character","subjectId",subject,"reference",ref(type,id),
        "field",field,"status","known","value",value,"observedAt",null,
        "importedAt",exported,"source",object("kind","companion","recordId",sha+":"+dataset,
        "revision",sha,"evidence",field.equals(ObjectiveSourceEvidence.FIELD)?evidence+"; exact serialized XML source only; objective/condition indices parent-local, no native count or attempt asserted":evidence),"coverage",object("state","partial"));
    if(observationDate!=null) fact.put("observationDate",observationDate);
    if(profile.intervalEvidenceGroups.contains(dataset)) {
      fact.put("observationNotBefore",captureStart.toString());
      fact.put("observationNotAfter",fileWrittenAt.toString());
      if(observationDate!=null) fact.put("observationTimeZone",zone.getId());
    }
    // B3 default page is 16 KiB, not the larger transport message bound. Withhold only
    // oversized source-evidence field, never parent state/count; commissioning can lower budget.
    if(field.equals(ObjectiveSourceEvidence.FIELD)&&json(fact).getBytes(StandardCharsets.UTF_8).length+1024>profile.objectiveEvidencePageBytes) {
      withheld++; return;
    }
    List<Map<String,Object>> aggregate=groups.computeIfAbsent(key,k->new ArrayList<>());
    for(Map<String,Object> existing:aggregate) if(field.equals(existing.get("field"))) {
      if(!value.equals(existing.get("value"))) throw new IllegalArgumentException("Conflicting fields in one source group");
      return; // identical positive recipe/collection evidence is one fact
    }
    aggregate.add(fact);
  }
  private void map(String group,Map<String,Object> parsed) {
    switch(group) {
      case "quests":
      case "deeds": {
        String type=group.equals("quests")?"quest":"deed";
        Map<String,Object> counts=map(parsed.get("known_completion_counts"));
        Map<String,Object> objectives=map(parsed.get("objective_source_evidence"));
        for(Map.Entry<String,Object> e:map(parsed.get("observed_states")).entrySet()) {
          put(type,e.getKey(),"state",e.getValue().equals("COMPLETED")?"completed":"in_progress");
          if(counts.containsKey(e.getKey())) put(type,e.getKey(),"completionCount",counts.get(e.getKey()));
          // Disabled until D3b typed source-evidence field and reader explicitly commissioned.
          if(profile.objectiveEvidenceGroups.contains(group)&&objectives.containsKey(e.getKey()))
            put(type,e.getKey(),ObjectiveSourceEvidence.FIELD,objectives.get(e.getKey()));
        }
        break;
      }
      case "reputation":
        for(Map.Entry<String,Object> e:map(parsed.get("factions")).entrySet()) rank("faction",e.getKey(),e.getKey(),map(e.getValue()));
        withheld+=list(parsed.get("unknown_ids")).size();
        break;
      case "crafting":
        for(Map.Entry<String,Object> e:map(parsed.get("professions")).entrySet()) {
          String profession=e.getKey();
          Map<String,Object> p=map(e.getValue());
          for(Map.Entry<String,Object> t:map(p.get("levels")).entrySet()) {
            String id=profile.tiers.get(profession+"."+t.getKey());
            if(id==null) { withheld++; continue; }
            Map<String,Object> tier=map(t.getValue());
            put("craftingTier",id,"points",map(tier.get("proficiency")).get("xp"));
            put("craftingTier",id,"masteryPoints",map(tier.get("mastery")).get("xp"));
            // A tier's mastery/proficiency completion are separate source flags;
            // the B3 singular 'completed' field has no confirmed semantics.
          }
          for(Object id:list(p.get("known_recipe_ids"))) put("recipe",(String)id,"learned",true);
        }
        for(Object value:map(parsed.get("guilds")).values()) {
          Map<String,Object> g=map(value);
          String faction=(String)g.get("id"), guild=profile.guilds.get(faction);
          if(guild==null) { withheld++; continue; }
          rank("guild",guild,faction,g);
        }
        break;
      case "virtues":
        for(Map.Entry<String,Object> e:map(parsed.get("virtues")).entrySet()) {
          Map<String,Object> v=map(e.getValue());
          put("virtue",e.getKey(),"rank",v.get("rank"));
          put("virtue",e.getKey(),"xp",v.get("xp"));
        }
        break;
      case "wallet":
        for(Object raw:list(parsed.get("items"))) {
          Map<String,Object> item=map(raw);
          String id=(String)item.get("id");
          String type=id==null?null:profile.wallets.get(id);
          if(type==null) { withheld++; continue; }
          put(type,id,"quantity",item.get("quantity"));
        }
        break;
      case "skills": own(parsed,"known_ids","skill","unlocked"); break;
      case "titles": own(parsed,"acquired_ids","title","owned"); break;
      case "emotes": own(parsed,"known_ids","emote","unlocked"); break;
      case "travel_destinations": own(parsed,"discovered_ids","travelDestination","unlocked"); break;
      case "birds": own(parsed,"known_ids","bird","owned"); break;
      default: throw new IllegalArgumentException("Unknown canonical group");
    }
  }
  private void own(Map<String,Object> parsed,String key,String type,String field) {
    for(Object id:list(parsed.get(key))) put(type,(String)id,field,true);
  }

  // Core currentReputation is cumulative. Only an independently confirmed crosswalk
  // with both rank bounds and ID can express B3 rank-local points / pointsRequired.
  private void rank(String type,String ref,String faction,Map<String,Object> source) {
    Object tier=source.get("tier"), total=source.get("total_reputation");
    String mapping=tier==null?null:profile.ranks.get(faction+"."+tier);
    if(mapping==null||!(total instanceof Number)) { withheld++; return; }
    String[] parts=mapping.split("\\|",-1);
    long cumulative=((Number)total).longValue(), lower=Long.parseLong(parts[1]), upper=Long.parseLong(parts[2]);
    if(cumulative<lower||cumulative>upper) { withheld++; return; }
    put(type,ref,"rank",ref("rank",parts[0]));
    put(type,ref,"points",cumulative-lower);
    put(type,ref,"pointsRequired",upper-lower);
  }

  private List<CanonicalObservation> messages() throws Exception {
    if(groups.isEmpty()) return Collections.emptyList();
    List<CanonicalObservation> result=new ArrayList<>();
    List<Map<String,Object>> current=new ArrayList<>();
    int bytes=2048; // fixed wire metadata reserve, final exact bound below
    // Keep all fields of one reference in the same observation to preserve rank transitions.
    for(List<Map<String,Object>> aggregate:groups.values()) {
      int aggregateBytes=json(aggregate).getBytes(StandardCharsets.UTF_8).length+1;
      if(aggregateBytes+2048>MAX_MESSAGE_BYTES) throw new IllegalArgumentException("One reference exceeds transport bound");
      if(bytes+aggregateBytes>MAX_MESSAGE_BYTES||current.size()+aggregate.size()>4096) {
        result.add(encode(current)); current=new ArrayList<>(); bytes=2048;
      }
      current.addAll(aggregate); bytes+=aggregateBytes;
      if(result.size()>=MAX_MESSAGES) throw new IllegalArgumentException("Observation group exceeds bounded batch");
    }
    if(!current.isEmpty()) result.add(encode(current));
    for(CanonicalObservation m:result) if(m.payload.length>MAX_MESSAGE_BYTES) throw new IllegalArgumentException("Observation exceeds bound");
    return result;
  }
  private CanonicalObservation encode(List<Map<String,Object>> facts) throws Exception {
    Map<String,Object> body=object("wireRevision",1,"kind","progress","subjectId",subject,"dataset",dataset,
        "producer",profile.producer,"sentAt",sent,
        "payload",object("schemaRevision",profile.intervalEvidenceGroups.contains(dataset)?3:1,"kind","progress","coverage",object("state","partial",
            "scopeDescription","positive observed facts; never full coverage"),"data",facts));
    // Same exact observation message is replayed byte-for-byte; timestamp changes produce new request IDs.
    String id=hash(json(body).getBytes(StandardCharsets.UTF_8));
    body.put("messageId",id);
    return new CanonicalObservation("lotro/observations/"+profile.producer+"/progress/"+subject+"/"+dataset,
        id,json(body).getBytes(StandardCharsets.UTF_8),facts.size());
  }
  }
}

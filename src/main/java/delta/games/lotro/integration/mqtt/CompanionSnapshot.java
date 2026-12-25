package delta.games.lotro.integration.mqtt;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Converts Companion character files to the Home Assistant v1 snapshot format. */
final class CompanionSnapshot {
  static final String[] GROUPS = {"quests", "deeds", "reputation", "crafting", "virtues"};
  static final String[] FILES = {"questsStatus.xml", "deedsStatus.xml", "reputation.xml", "crafting.xml", "virtues.xml"};
  static final String[] EXTRA_GROUPS = {"wallet", "skills", "titles", "emotes", "travel_destinations", "birds"};
  static final String[] EXTRA_FILES = {"wallet.xml", "skills.xml", "titles.xml", "emotes.xml", "discoveredDestinations.xml", "birds.xml"};
  static final int MAX_XML_BYTES = 2 * 1024 * 1024;
  static final int MAX_JSON_BYTES = 16 * 1024;

  private CompanionSnapshot() {}

  static byte[] convert(String group, byte[] xml, String character, String snapshotDate) throws Exception {
    Map<String,Object> result = parse(group,xml,character,snapshotDate);
    byte[] output = json(result).getBytes(StandardCharsets.UTF_8);
    // Names are an optional convenience, never truncate the actual identifier set.
    if (output.length > MAX_JSON_BYTES && result.containsKey("names")) {
      result.remove("names");
      result.put("names_included",false);
      output=json(result).getBytes(StandardCharsets.UTF_8);
    }
    if (output.length > MAX_JSON_BYTES) throw new IllegalArgumentException("Snapshot exceeds 16 KiB; no truncation");
    return output;
  }

  static Map<String,Object> parse(String group, byte[] xml, String character, String snapshotDate) throws Exception {
    return parse(group,xml,character,snapshotDate,false);
  }
  static Map<String,Object> parse(String group, byte[] xml, String character, String snapshotDate, boolean canonical) throws Exception {
    if (xml.length > MAX_XML_BYTES) throw new IllegalArgumentException("XML exceeds size limit");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
    Map<String,Object> result = object("source", "LOTRO Companion", "character", character,
        "snapshot_date", snapshotDate, "schema_version", 1, "sha256", hash(xml));

    switch (group) {
      case "quests":
      case "deeds":
        expect(root, group + "Status");
        status(root, group.equals("quests"), result, canonical);
        break;
      case "reputation":
        expect(root, group);
        reputation(root, result);
        break;
      case "crafting":
        expect(root, group);
        if (!character.equalsIgnoreCase(required(root,"name"))) throw new IllegalArgumentException("Character mismatch");
        crafting(root, result);
        break;
      case "virtues":
        expect(root, group);
        virtues(root, result);
        break;
      case "wallet":
        expect(root,"wallet");
        wallet(root,result);
        break;
      case "skills":
        expect(root,"skillsStatus");
        identifiers(root,"skill","known_ids",true,result);
        break;
      case "titles":
        expect(root,"titlesStatus");
        identifiers(root,"title","acquired_ids",false,result);
        break;
      case "emotes":
        expect(root,"emotesStatus");
        identifiers(root,"emote","known_ids",true,result);
        break;
      case "travel_destinations":
        expect(root,"discoveredDestinations");
        identifiers(root,"destination","discovered_ids",false,result);
        break;
      case "birds":
        expect(root,"birdsStatus");
        identifiers(root,"bird","known_ids",false,result);
        break;
      default: throw new IllegalArgumentException("Unknown group");
    }
    return result;
  }

  private static void status(Element root, boolean quest, Map<String,Object> out, boolean canonical) {
    List<String> completed = new ArrayList<>();
    List<Object> underway = new ArrayList<>();
    List<Object> epic = new ArrayList<>();
    Map<String,Object> repeated = object(), states = object(), counts = object(), objectives = object();
    Set<String> seen = new HashSet<>();
    List<Element> records = children(root, quest ? "questStatus" : "deedStatus");
    for (Element e : records) {
      String id = id(e,"key");
      unique(seen,id);
      String state = required(e,"state");
      String name = required(e,"name");
      if (!"COMPLETED".equals(state) && !"UNDERWAY".equals(state))
        throw new IllegalArgumentException("Unsupported status");
      Long count = optionalNumber(e,"completionCount");
      if(canonical) {
        states.put(id,state);
        if(count!=null) counts.put(id,count);
        Map<String,Object> evidence=ObjectiveSourceEvidence.parse(e,state,count);
        if(evidence!=null) objectives.put(id,evidence);
      }
      if (count != null && count > 0) repeated.put(id,count);
      if ("COMPLETED".equals(state) || (count != null && count > 0)) completed.add(id);
      if ("UNDERWAY".equals(state)) underway.add(quest ? object("id",id,"name",name) : id);
      if (quest && name.matches("^(?:Vol\\. I\\. )?Book [23],.*"))
        epic.add(object("id",id,"name",name,"state",state));
    }
    Collections.sort(completed);
    out.put("count",completed.size());
    out.put("completed_ids",completed);
    out.put("underway",underway);
    out.put("repeat_completion_counts",repeated);
    out.put("total_records",records.size());
    out.put("underway_count",underway.size());
    if(canonical) {
      out.put("observed_states",states);
      out.put("known_completion_counts",counts);
      out.put("objective_source_evidence",objectives);
    }
    if (quest) out.put("epic_book2_book3",epic);
  }

  private static void reputation(Element root, Map<String,Object> out) {
    Map<String,Object> factions = object();
    List<String> unknown = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    List<Element> records = children(root,"faction");
    for (Element e : records) {
      String id = id(e,"id");
      unique(seen,id);
      Long tier = optionalNumber(e,"currentTier"), total = optionalNumber(e,"currentReputation");
      if (tier == null && total == null) unknown.add(id);
      else factions.put(id,object("tier",tier,"total_reputation",total));
    }
    out.put("count",factions.size());
    out.put("factions",factions);
    out.put("unknown_ids",unknown);
    out.put("total_records",records.size());
  }

  private static void crafting(Element root, Map<String,Object> out) {
    Map<String,Object> professions = object(), guilds = object();
    for (Element p : children(root,"profession")) {
      String profession = required(p,"id");
      Map<String,Object> levels = object();
      List<String> recipes = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (Element l : children(p,"level")) {
        String tier = String.valueOf(number(l,"tier"));
        putUnique(levels,tier,object("proficiency",skill(single(l,"proficiency")),
                                     "mastery",skill(single(l,"mastery"))));
      }
      for (Element r : children(p,"knownRecipe")) {
        String id = id(r,"id");
        unique(seen,id);
        recipes.add(id);
      }
      Collections.sort(recipes);
      putUnique(professions,profession,object("levels",levels,"known_recipe_ids",recipes));
    }
    for (Element g : children(root,"guild")) {
      Element f = single(g,"faction");
      putUnique(guilds,required(g,"profession"),object("id",id(f,"id"),
          "tier",optionalNumber(f,"currentTier"),"total_reputation",optionalNumber(f,"currentReputation")));
    }
    out.put("count",professions.size());
    out.put("professions",professions);
    out.put("guilds",guilds);
  }

  private static Map<String,Object> skill(Element e) {
    String value = required(e,"completed");
    if (!"true".equals(value) && !"false".equals(value)) throw new IllegalArgumentException("Invalid boolean");
    return object("xp",number(e,"xp"), "completed",Boolean.valueOf(value));
  }

  private static void virtues(Element root, Map<String,Object> out) {
    Map<String,Object> virtues = object();
    for (Element v : children(root,"virtueStatus")) {
      putUnique(virtues,id(v,"identifier"),object("name",required(v,"name"),"rank",number(v,"tier"),"xp",number(v,"xp")));
    }
    out.put("count",virtues.size());
    out.put("virtues",virtues);
    out.put("active_slots_known",false);
  }

  /** Match the core XML writers, not assumptions about unlisted/unknown records. */
  private static void identifiers(Element root,String tag,String field,boolean availability,Map<String,Object> out) {
    onlyChildren(root,tag);
    List<Element> records=children(root,tag);
    List<String> known=new ArrayList<>();
    Set<String> seen=new HashSet<>();
    Map<String,Object> names=new LinkedHashMap<>();
    for(Element e:records) {
      String id=extraId(e,"id");
      if("00000000".equals(id)) throw new IllegalArgumentException("Zero identifier");
      unique(seen,id);
      if(availability) {
        String available=e.getAttribute("available");
        if(e.hasAttribute("available") && !"true".equals(available) && !"false".equals(available))
          throw new IllegalArgumentException("Invalid availability");
        if(!"true".equals(available)) continue;
      }
      known.add(id);
      String name=optionalText(e,"name");
      if(name!=null) names.put(id,name);
    }
    Collections.sort(known);
    Map<String,Object> sortedNames=object();
    for(String id:known) if(names.containsKey(id)) sortedNames.put(id,names.get(id));
    out.put("count",known.size());
    out.put(field,known);
    out.put("total_records",records.size());
    out.put("unlisted_status_known",false);
    out.put("names_included",true);
    out.put("names",sortedNames);
  }

  private static void wallet(Element root,Map<String,Object> out) {
    onlyChildren(root,"status","item");
    List<Element> status=children(root,"status");
    if(status.size()>1) throw new IllegalArgumentException("Duplicate wallet status");
    Long timestamp=status.isEmpty()?null:optionalNumber(status.get(0),"time");
    List<Object> items=new ArrayList<>();
    Set<String> seen=new HashSet<>();
    for(Element e:children(root,"item")) {
      String id=e.hasAttribute("id")?extraId(e,"id"):null;
      if("00000000".equals(id)) id=null;
      String name=optionalText(e,"name");
      if(id==null && name==null) throw new IllegalArgumentException("Unidentified wallet entry");
      unique(seen,id==null?"(no id)":id);
      items.add(object("id",id,"name",name,"quantity",number(e,"quantity")));
    }
    out.put("scope","character");
    out.put("count",items.size());
    out.put("items",items);
    out.put("source_timestamp_raw",timestamp);
    out.put("unlisted_amounts_known",false);
  }

  // Core writers use Java int IDs; accept both signed and unsigned 32-bit decimal.
  private static String extraId(Element e,String key) {
    long value=Long.parseLong(required(e,key));
    if(value<Integer.MIN_VALUE||value>0xffffffffL) throw new IllegalArgumentException("Invalid identifier");
    return String.format(Locale.ROOT,"%08X",value & 0xffffffffL);
  }
  private static String optionalText(Element e,String key) {
    String value=e.getAttribute(key);
    return value.isEmpty()?null:value;
  }
  private static void onlyChildren(Element root,String... tags) {
    for(Node n=root.getFirstChild();n!=null;n=n.getNextSibling()) {
      if(!(n instanceof Element)) continue;
      boolean allowed=false;
      for(String tag:tags) if(tag.equals(n.getNodeName())) allowed=true;
      if(!allowed) throw new IllegalArgumentException("Unexpected record");
    }
  }

  private static List<Element> children(Element parent,String tag) {
    List<Element> list = new ArrayList<>();
    for (Node node=parent.getFirstChild(); node!=null; node=node.getNextSibling())
      if (node instanceof Element && tag.equals(node.getNodeName())) list.add((Element)node);
    return list;
  }
  private static Element single(Element parent,String tag) {
    List<Element> list=children(parent,tag);
    if (list.size()!=1) throw new IllegalArgumentException("Expected one " + tag);
    return list.get(0);
  }
  private static void expect(Element element,String tag) {
    if (!tag.equals(element.getTagName())) throw new IllegalArgumentException("Unexpected root");
  }
  private static String required(Element e,String key) {
    String value=e.getAttribute(key);
    if (value.isEmpty()) throw new IllegalArgumentException("Missing " + key);
    return value;
  }
  private static long number(Element e,String key) {
    long value=Long.parseLong(required(e,key));
    if (value<0) throw new IllegalArgumentException("Negative " + key);
    return value;
  }
  private static Long optionalNumber(Element e,String key) { return e.hasAttribute(key) ? number(e,key) : null; }
  private static String id(Element e,String key) {
    long value=number(e,key);
    if(value>0xffffffffL) throw new IllegalArgumentException("Invalid identifier");
    return String.format(Locale.ROOT,"%08X",value);
  }
  private static void unique(Set<String> seen,String id) {
    if (!seen.add(id)) throw new IllegalArgumentException("Duplicate identifier");
  }
  private static void putUnique(Map<String,Object> map,String key,Object value) {
    if (map.containsKey(key)) throw new IllegalArgumentException("Duplicate key");
    map.put(key,value);
  }
  static Map<String,Object> object(Object... fields) {
    Map<String,Object> map=new LinkedHashMap<>();
    for(int i=0;i<fields.length;i+=2) map.put((String)fields[i],fields[i+1]);
    return map;
  }
  static String hash(byte[] xml) throws Exception {
    StringBuilder result=new StringBuilder();
    for(byte b: MessageDigest.getInstance("SHA-256").digest(xml))
      result.append(String.format(Locale.ROOT,"%02x",b & 0xff));
    return result.toString();
  }

  static String json(Object value) {
    if (value==null) return "null";
    if (value instanceof Number || value instanceof Boolean) return value.toString();
    if (value instanceof Map) {
      StringBuilder b=new StringBuilder("{");
      for (Map.Entry<?,?> entry:((Map<?,?>)value).entrySet()) {
        if(b.length()>1) b.append(',');
        b.append(json(entry.getKey())).append(':').append(json(entry.getValue()));
      }
      return b.append('}').toString();
    }
    if (value instanceof List) {
      StringBuilder b=new StringBuilder("[");
      for(Object item:(List<?>)value) {
        if(b.length()>1) b.append(',');
        b.append(json(item));
      }
      return b.append(']').toString();
    }
    if (!(value instanceof String)) throw new IllegalArgumentException("Unsupported JSON value");
    StringBuilder b=new StringBuilder("\"");
    for(char c:((String)value).toCharArray()) {
      if(c=='"' || c=='\\') b.append('\\').append(c);
      else if(c<32) b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));
      else b.append(c);
    }
    return b.append('"').toString();
  }
}

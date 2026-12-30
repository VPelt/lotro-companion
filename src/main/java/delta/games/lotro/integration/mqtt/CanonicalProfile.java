package delta.games.lotro.integration.mqtt;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/** Explicit approved crosswalk, no identity registration or inference by character name. */
final class CanonicalProfile {
  final String producer;
  final boolean intervalPrecision;
  final int objectiveEvidencePageBytes;
  final Set<String> intervalEvidenceGroups, objectiveEvidenceGroups;
  final Map<String,String> aliases, tiers, ranks, guilds, wallets;
  private static final String SEGMENT="[A-Za-z0-9._:-]{1,128}";
  private CanonicalProfile(String producer,boolean intervalPrecision,Set<String> intervalEvidenceGroups,Set<String> objectiveEvidenceGroups,int objectiveEvidencePageBytes,Map<String,String> aliases,Map<String,String> tiers,
      Map<String,String> ranks, Map<String,String> guilds,Map<String,String> wallets) {
    this.producer=producer; this.intervalPrecision=intervalPrecision; this.intervalEvidenceGroups=Collections.unmodifiableSet(new HashSet<>(intervalEvidenceGroups));
    this.objectiveEvidenceGroups=Collections.unmodifiableSet(new HashSet<>(objectiveEvidenceGroups));
    this.objectiveEvidencePageBytes=objectiveEvidencePageBytes;
    this.aliases=Collections.unmodifiableMap(new HashMap<>(aliases)); this.tiers=Collections.unmodifiableMap(new HashMap<>(tiers)); this.ranks=Collections.unmodifiableMap(new HashMap<>(ranks));
    this.guilds=Collections.unmodifiableMap(new HashMap<>(guilds)); this.wallets=Collections.unmodifiableMap(new HashMap<>(wallets));
  }
  static Path settingsFile() {
    return Paths.get(System.getProperty("user.home"),".lotrocompanion","canonical-mqtt.properties");
  }
  static CanonicalProfile load() throws Exception { return load(settingsFile()); }
  static CanonicalProfile load(Path path) throws Exception {
    Properties p=new Properties();
    try(InputStream in=Files.newInputStream(path)) { p.load(in); }
    return fromProperties(p);
  }
  static String segment(String value) {
    if(value==null||!value.matches(SEGMENT)) throw new IllegalArgumentException("Invalid canonical identifier");
    return value;
  }
  static String reference(String value) {
    if(value==null||value.isEmpty()||value.length()>256||value.matches(".*[\\p{Cntrl}].*"))
      throw new IllegalArgumentException("Invalid canonical reference");
    return value;
  }
  static CanonicalProfile fromProperties(Properties p) {
    String producer=segment(p.getProperty("producer"));
    String precision=p.getProperty("observationPrecision","date");
    if(!precision.equals("date")&&!precision.equals("interval")) throw new IllegalArgumentException("Unsupported observation precision");
    Set<String> groups=new HashSet<>();
    String rawGroups=p.getProperty("intervalEvidenceGroups","").trim();
    if(!rawGroups.isEmpty()) for(String g:rawGroups.split(",",-1)) {
      String group=g.trim();
      if(!java.util.Arrays.asList(CompanionSnapshot.GROUPS).contains(group)&&
          !java.util.Arrays.asList(CompanionSnapshot.EXTRA_GROUPS).contains(group))
        throw new IllegalArgumentException("Invalid interval evidence group");
      if(!groups.add(group)) throw new IllegalArgumentException("Duplicate interval evidence group");
    }
    if(precision.equals("interval")!=!groups.isEmpty())
      throw new IllegalArgumentException("Interval precision requires explicitly verified source groups");
    int objectivePageBytes=Integer.parseInt(p.getProperty("objectiveEvidencePageBytes","16384").trim());
    if(objectivePageBytes<2048||objectivePageBytes>16384) throw new IllegalArgumentException("Invalid objective evidence page budget");
    Set<String> objectiveGroups=new HashSet<>();
    String rawObjectives=p.getProperty("objectiveEvidenceGroups","").trim();
    if(!rawObjectives.isEmpty()) for(String g:rawObjectives.split(",",-1)) {
      String group=g.trim();
      if(!group.equals("quests")&&!group.equals("deeds")||!objectiveGroups.add(group))
        throw new IllegalArgumentException("Invalid objective evidence group");
    }
    Map<String,String> aliases=new HashMap<>(), tiers=new HashMap<>(), ranks=new HashMap<>(), guilds=new HashMap<>(), wallets=new HashMap<>();
    Set<String> subjects=new HashSet<>();
    for(String k:p.stringPropertyNames()) {
      if(k.equals("producer")||k.equals("observationPrecision")||k.equals("intervalEvidenceGroups")||k.equals("objectiveEvidenceGroups")||k.equals("objectiveEvidencePageBytes")) continue;
      String raw=p.getProperty(k).trim();
      if(k.startsWith("alias.")) {
        String key=k.substring(6);
        String[] parts=key.split("\\|",-1);
        if(parts.length!=2||!MqttSettings.validIdentity(parts[1],parts[0])||!key.equals(aliasKey(parts[0],parts[1])))
          throw new IllegalArgumentException("Use normalized world|character aliases");
        String subject=segment(raw);
        if(!subjects.add(subject)) throw new IllegalArgumentException("Two aliases point to one subject; review identity");
        aliases.put(key,subject);
      } else if(k.startsWith("tier.")&&k.substring(5).matches("[A-Za-z0-9_]+\\.[0-9]+")) tiers.put(k.substring(5),reference(raw));
      else if(k.startsWith("rank.")&&k.substring(5).matches("[0-9A-F]{8}\\.[0-9]+")) {
        String[] parts=raw.split("\\|",-1);
        if(parts.length!=3) throw new IllegalArgumentException("Rank mapping requires reference|lower|upper");
        reference(parts[0]); long lo=Long.parseLong(parts[1]), hi=Long.parseLong(parts[2]);
        if(lo<0||hi<lo) throw new IllegalArgumentException("Invalid reputation thresholds");
        ranks.put(k.substring(5),raw);
      } else if(k.startsWith("guild.")&&k.substring(6).matches("[0-9A-F]{8}")) guilds.put(k.substring(6),reference(raw));
      else if(k.startsWith("wallet.")&&k.substring(7).matches("[0-9A-F]{8}")&&(raw.equals("currency")||raw.equals("item")))
        wallets.put(k.substring(7),raw);
      else throw new IllegalArgumentException("Unsupported canonical configuration property");
    }
    if(aliases.isEmpty()) throw new IllegalArgumentException("No approved character aliases registered");
    return new CanonicalProfile(producer,precision.equals("interval"),groups,objectiveGroups,objectivePageBytes,aliases,tiers,ranks,guilds,wallets);
  }
  static String aliasKey(String world,String character) {
    return world.trim().toLowerCase(Locale.ROOT)+"|"+character.trim().toLowerCase(Locale.ROOT);
  }
  String subject(String world,String character) { return aliases.get(aliasKey(world,character)); }
  @Override public boolean equals(Object other) {
    if(!(other instanceof CanonicalProfile)) return false;
    CanonicalProfile p=(CanonicalProfile)other;
    return producer.equals(p.producer)&&intervalPrecision==p.intervalPrecision&&intervalEvidenceGroups.equals(p.intervalEvidenceGroups)&&objectiveEvidenceGroups.equals(p.objectiveEvidenceGroups)&&objectiveEvidencePageBytes==p.objectiveEvidencePageBytes&&aliases.equals(p.aliases)&&tiers.equals(p.tiers)&&ranks.equals(p.ranks)&&guilds.equals(p.guilds)&&wallets.equals(p.wallets);
  }
  @Override public int hashCode() { return Objects.hash(producer,intervalPrecision,intervalEvidenceGroups,objectiveEvidenceGroups,objectiveEvidencePageBytes,aliases,tiers,ranks,guilds,wallets); }
}

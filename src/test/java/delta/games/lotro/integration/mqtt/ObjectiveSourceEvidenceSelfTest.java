package delta.games.lotro.integration.mqtt;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Properties;

public final class ObjectiveSourceEvidenceSelfTest {
  private static final Instant START=Instant.parse("2026-03-01T10:00:00Z");
  private static final String Q="<questsStatus><questStatus key='1' name='Example' state='UNDERWAY' completionCount='2'>"
      +"<objectiveStatus index='0' state='UNDERWAY'><conditionStatus index='0' count='17' state='UNDERWAY'/>"
      +"<conditionStatus index='2' count='0'/><conditionStatus index='3' state='COMPLETED' count='10'/>"
      +"<conditionStatus index='4'/></objectiveStatus><objectiveStatus index='2'/></questStatus>"
      +"<questStatus key='2' name='Unknown objective' state='UNDERWAY'/>"
      +"<questStatus key='3' name='Completed' state='COMPLETED'/>"
      +"</questsStatus>";
  private static void check(boolean b,String label) { if(!b) throw new AssertionError(label); }
  private static String body(String xml,String group,String world,Properties p) throws Exception {
    CanonicalObservation.Result r=CanonicalObservation.convert(CanonicalProfile.fromProperties(p),group,xml.getBytes(StandardCharsets.UTF_8),
        "One",world,START,START.plusSeconds(5),START.plusSeconds(7),ZoneId.of("Europe/Amsterdam"));
    return new String(r.messages.get(0).payload,StandardCharsets.UTF_8);
  }
  public static void main(String[] args) throws Exception {
    Properties p=new Properties();
    p.setProperty("producer","synthetic");
    p.setProperty("alias.world|one","character-one");
    p.setProperty("alias.other world|one","character-two");
    String disabled=body(Q,"quests","World",p);
    check(!disabled.contains("objectiveSourceEvidence"),"default off");
    p.setProperty("objectiveEvidenceGroups","quests,deeds");
    String enabled=body(Q,"quests","World",p);
    check(enabled.contains("\"field\":\"objectiveSourceEvidence\""),"opt-in export");
    check(enabled.contains("\"serializedCompletionCount\":2"),"repeat count preserved, no attempt assumed");
    check(enabled.contains("\"attemptIdentityStatus\":\"unknown\""),"no fabricated attempt ID");
    check(enabled.contains("\"conditionIndex\":0,\"sourceState\":\"UNDERWAY\",\"countStatus\":\"unknown\",\"count\":null,\"serializedCount\":17"),"positive source value, actual native counter unknown");
    check(enabled.contains("\"conditionIndex\":2,\"sourceState\":null,\"countStatus\":\"unknown\",\"count\":null,\"serializedCount\":0"),"serialized zero not actual zero");
    check(enabled.contains("\"conditionIndex\":3,\"sourceState\":\"COMPLETED\",\"countStatus\":\"unknown\",\"count\":null,\"serializedCount\":10"),"derived target not observed native counter");
    check(enabled.contains("\"conditionIndex\":4,\"sourceState\":null,\"countStatus\":\"unknown\",\"count\":null,\"serializedCount\":null,\"serializedCountStatus\":\"absent\""),"missing not zero");
    check(enabled.split("objectiveSourceEvidence",-1).length==2,"no empty evidence field for missing or complete quest");
    check(enabled.contains("\"observedAt\":null")&&enabled.contains("\"observationDate\":\"2026-03-01\""),"date precision retained");
    check(!enabled.contains("\"objectiveId\""),"local index is not game objective ID");
    String other=body(Q,"quests","Other World",p);
    check(other.contains("\"subjectId\":\"character-two\"")&&!other.contains("character-one"),"same named other world isolated");
    String deeds=Q.replace("questsStatus","deedsStatus").replace("questStatus","deedStatus");
    check(body(deeds,"deeds","World",p).contains("\"type\":\"deed\""),"deed scope");
    String malformed=Q.replace("index='4'","index='2'");
    check(!body(malformed,"quests","World",p).contains("objectiveSourceEvidence"),"duplicate nested source index withheld");
    String badCount=Q.replace("count='17'","count='-1'");
    check(body(badCount,"quests","World",p).contains("\"serializedCountStatus\":\"invalid\""),"malformed count unknown");
    StringBuilder large=new StringBuilder("<questsStatus><questStatus key='1' name='Large' state='UNDERWAY' completionCount='2'><objectiveStatus index='0' state='UNDERWAY'>");
    for(int i=0;i<128;i++) large.append("<conditionStatus index='").append(i).append("' count='100' state='UNDERWAY'/>");
    large.append("</objectiveStatus></questStatus></questsStatus>");
    String overPage=body(large.toString(),"quests","World",p);
    check(!overPage.contains("objectiveSourceEvidence")&&overPage.contains("\"field\":\"completionCount\""),"oversized field withheld; preserve parent completionCount");
    p.setProperty("objectiveEvidencePageBytes","2048");
    check(!body(Q,"quests","World",p).contains("objectiveSourceEvidence"),"lower commissioned page limit");
    p.remove("objectiveEvidencePageBytes");
    p.setProperty("observationPrecision","interval");p.setProperty("intervalEvidenceGroups","quests");
    String interval=body(Q,"quests","World",p);
    check(interval.contains("\"schemaRevision\":3")&&interval.contains("\"observationNotBefore\":\"2026-03-01T10:00:00Z\""),"interval precision preserved when attested");
    check(!new String(CompanionSnapshot.convert("quests",Q.getBytes(StandardCharsets.UTF_8),"One","2026-03-01"),StandardCharsets.UTF_8).contains("objective_source_evidence"),"legacy unchanged");
    System.out.println("Objective source evidence self-test passed.");
  }
}

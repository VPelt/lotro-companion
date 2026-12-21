package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Dependency-free converter smoke test; optionally writes JSON for a local private fixture directory. */
public final class CompanionSnapshotSelfTest {
  public static void main(String[] args) throws Exception {
    fail("quests", "<!DOCTYPE questsStatus [<!ENTITY x SYSTEM 'file:///secret'>]><questsStatus/>");
    fail("quests", "<wrong/>");
    fail("quests", "<questsStatus><questStatus key='1' name='A' state='UNKNOWN'/></questsStatus>");
    fail("deeds", "<deedsStatus><deedStatus key='1' name='A' state='COMPLETED'/><deedStatus key='1' name='B' state='COMPLETED'/></deedsStatus>");
    fail("crafting", "<crafting name='Other'/>");
    String quests=convert("quests","<questsStatus><questStatus key='1' name='A &quot;quote&quot;' state='UNDERWAY' completionCount='2'/></questsStatus>");
    check(quests.contains("\"count\":1") && quests.contains("\"underway_count\":1") && quests.contains("00000001") && quests.contains("\\\"quote\\\""));
    String reputation=convert("reputation","<reputation><faction id='1'/><faction id='2' currentTier='0' currentReputation='0'/></reputation>");
    check(reputation.contains("\"unknown_ids\":[\"00000001\"]") && reputation.contains("\"total_reputation\":0"));
    String virtues=convert("virtues","<virtues><virtueStatus identifier='1' name='A' xp='0' tier='0'/></virtues>");
    check(virtues.contains("\"active_slots_known\":false"));
    if(args.length==3) {
      Path input=Paths.get(args[0]), output=Paths.get(args[1]);
      Files.createDirectories(output);
      for(int i=0;i<CompanionSnapshot.GROUPS.length;i++) {
        byte[] data=Files.readAllBytes(input.resolve(CompanionSnapshot.FILES[i]));
        byte[] result=CompanionSnapshot.convert(CompanionSnapshot.GROUPS[i],data,args[2],"2026-01-01");
        Files.write(output.resolve(CompanionSnapshot.GROUPS[i]+".json"),result);
      }
    }
    System.out.println("CompanionSnapshot tests passed");
  }

  private static String convert(String group,String xml) throws Exception {
    return new String(CompanionSnapshot.convert(group,xml.getBytes(StandardCharsets.UTF_8),"Test","2026-01-01"),StandardCharsets.UTF_8);
  }
  private static void fail(String group,String xml) throws Exception {
    try { convert(group,xml); } catch(Exception expected) { return; }
    throw new AssertionError("Invalid snapshot accepted");
  }
  private static void check(boolean value) {
    if(!value) throw new AssertionError("Snapshot assertion failed");
  }
}

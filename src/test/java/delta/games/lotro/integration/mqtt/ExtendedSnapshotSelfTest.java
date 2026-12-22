package delta.games.lotro.integration.mqtt;

import java.nio.charset.StandardCharsets;

/** Synthetic fixtures matching lotro-core XML writers; no character files needed. */
public final class ExtendedSnapshotSelfTest {
  public static void main(String[] args) throws Exception {
    check(CompanionSnapshot.GROUPS.length==5,"base contract unchanged");
    check(CompanionSnapshot.EXTRA_GROUPS.length==CompanionSnapshot.EXTRA_FILES.length,"extra file mapping");
    String wallet=convert("wallet","<wallet><status time=\"1234567\"/><item id=\"255\" name=\"Example Token\" quantity=\"0\"/><item name=\"Example Fee\" quantity=\"10\"/></wallet>");
    has(wallet,"\"scope\":\"character\"");
    has(wallet,"\"count\":2");
    has(wallet,"\"id\":\"000000FF\",\"name\":\"Example Token\",\"quantity\":0");
    has(wallet,"\"id\":null,\"name\":\"Example Fee\",\"quantity\":10");
    has(wallet,"\"source_timestamp_raw\":1234567");
    has(wallet,"\"unlisted_amounts_known\":false");
    has(convert("wallet","<wallet/>"),"\"count\":0");
    String skills=convert("skills","<skillsStatus><skill id=\"7\" name=\"Example &amp; skill\" available=\"true\"/><skill id=\"1\"/><skill id=\"3\" available=\"false\"/><skill id=\"2\" available=\"true\"/></skillsStatus>");
    has(skills,"\"known_ids\":[\"00000002\",\"00000007\"]");
    has(skills,"\"count\":2");
    has(skills,"\"total_records\":4");
    has(skills,"\"names\":{\"00000007\":\"Example & skill\"}");
    has(skills,"\"unlisted_status_known\":false");
    has(convert("titles","<titlesStatus><title id=\"321\" name=\"Example title\" acquisitionDate=\"3\"/></titlesStatus>"),"\"acquired_ids\":[\"00000141\"]");
    has(convert("emotes","<emotesStatus><emote id=\"4\" available=\"true\"/><emote id=\"5\"/></emotesStatus>"),"\"known_ids\":[\"00000004\"]");
    has(convert("travel_destinations","<discoveredDestinations><destination id=\"6\"/></discoveredDestinations>"),"\"discovered_ids\":[\"00000006\"]");
    has(convert("birds","<birdsStatus><bird id=\"-1\"/></birdsStatus>"),"\"known_ids\":[\"FFFFFFFF\"]");
    reject("wallet","<wallet><item id=\"1\" quantity=\"-1\"/></wallet>");
    reject("wallet","<wallet><item quantity=\"1\"/></wallet>");
    reject("wallet","<wallet><item id=\"7\" quantity=\"1\"/><item id=\"7\" quantity=\"2\"/></wallet>");
    reject("skills","<skillsStatus><skill id=\"1\" available=\"maybe\"/></skillsStatus>");
    reject("skills","<skillsStatus><skill id=\"4294967296\" available=\"true\"/></skillsStatus>");
    reject("skills","<skillsStatus><skill id=\"1\"/><skill id=\"1\" available=\"true\"/></skillsStatus>");
    reject("skills","<skillsStatus><unexpected/></skillsStatus>");
    reject("titles","<questsStatus/>");
    reject("birds","<!DOCTYPE birdsStatus [<!ENTITY x SYSTEM \"file:///no-file\">]><birdsStatus>&x;</birdsStatus>");
    StringBuilder many=new StringBuilder("<skillsStatus>");
    StringBuilder name=new StringBuilder();
    for(int i=0;i<120;i++) name.append("x");
    for(int i=1;i<=200;i++) many.append("<skill available=\"true\" id=\"").append(i).append("\" name=\"").append(name).append("\"/>");
    String compact=convert("skills",many+"</skillsStatus>");
    has(compact,"\"names_included\":false");
    has(compact,"\"count\":200");
    has(compact,"\"000000C8\"]");
    check(!compact.contains("\"names\":"),"optional names omitted as a whole");
    StringBuilder huge=new StringBuilder("<skillsStatus>");
    for(int i=1;i<=1600;i++) huge.append("<skill available=\"true\" id=\"").append(i).append("\"/>");
    reject("skills",huge+"</skillsStatus>");
    System.out.println("ExtendedSnapshotSelfTest passed");
  }

  private static String convert(String group,String xml) throws Exception {
    return new String(CompanionSnapshot.convert(group,xml.getBytes(StandardCharsets.UTF_8),"Example","2026-01-01"),StandardCharsets.UTF_8);
  }

  private static void has(String value,String fragment) { check(value.contains(fragment),"Missing "+fragment); }
  private static void reject(String group,String xml) throws Exception {
    try { convert(group,xml); }
    catch(Exception expected) { return; }
    throw new AssertionError("Invalid input accepted: "+group);
  }
  private static void check(boolean condition,String message) {
    if(!condition) throw new AssertionError(message);
  }
}

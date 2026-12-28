package delta.games.lotro.integration.mqtt;

import java.time.Instant;
import java.util.List;

/** Synthetic internal callback validation only; no native capture/export. */
public final class ObjectiveRawCaptureGateSelfTest {
  private static final String A="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
  private static final String B="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
  private static final Instant BEGIN=Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END=BEGIN.plusSeconds(1);
  private static final int P=1234, U=268435456;
  private static void check(boolean ok) { if(!ok) throw new AssertionError("raw capture gate"); }
  private static ObjectiveRawCaptureGate gate() {
    return new ObjectiveRawCaptureGate("subject","capture","attempt",A,"quest",P,BEGIN,END);
  }
  private static ObjectiveModelWitness.Binding binding(int objective,int condition,int event) {
    // Synthetic stand-in for a separately tested model resolution.
    return new ObjectiveModelWitness.Binding(A,"quest",P,objective,condition,event);
  }
  private static void add(ObjectiveRawCaptureGate g,int i,int event,
      ObjectiveRawCaptureGate.Presence p,Integer n) {
    g.observe("subject","capture","attempt",binding(7,i,event),P,event,U,p,n);
  }
  public static void main(String[] args) {
    ObjectiveRawCaptureGate g=gate();
    add(g,1,11,ObjectiveRawCaptureGate.Presence.PRESENT,0);
    add(g,2,12,ObjectiveRawCaptureGate.Presence.ABSENT,null);
    add(g,3,13,ObjectiveRawCaptureGate.Presence.NULL,null);
    add(g,4,14,ObjectiveRawCaptureGate.Presence.PRESENT,-1);
    add(g,5,15,ObjectiveRawCaptureGate.Presence.ABSENT,0);
    add(g,6,16,ObjectiveRawCaptureGate.Presence.PRESENT,3);
    add(g,6,16,ObjectiveRawCaptureGate.Presence.ABSENT,null);
    add(g,7,17,ObjectiveRawCaptureGate.Presence.PRESENT,3);
    add(g,7,17,ObjectiveRawCaptureGate.Presence.PRESENT,3);
    g.observe("subject","capture","attempt",binding(7,8,18),P+1,18,U,
        ObjectiveRawCaptureGate.Presence.PRESENT,9);
    g.observe("subject","capture","attempt",binding(7,9,19),P,20,U,
        ObjectiveRawCaptureGate.Presence.PRESENT,9);
    g.observe("other","capture","attempt",binding(7,10,20),P,20,U,
        ObjectiveRawCaptureGate.Presence.PRESENT,9);
    g.observe("subject","old","attempt",binding(7,10,20),P,20,U,
        ObjectiveRawCaptureGate.Presence.PRESENT,9);
    g.observe("subject","capture","previous",binding(7,10,20),P,20,U,
        ObjectiveRawCaptureGate.Presence.PRESENT,9);
    g.observe("subject","capture","attempt",new ObjectiveModelWitness.Binding(B,"quest",P,7,10,20),
        P,20,U,ObjectiveRawCaptureGate.Presence.PRESENT,9);
    add(g,10,20,ObjectiveRawCaptureGate.Presence.PRESENT,2);
    // Raw event IDs are local to the selected objective, not parent-global.
    g.observe("subject","capture","attempt",binding(8,10,20),P,20,805306368,
        ObjectiveRawCaptureGate.Presence.PRESENT,4);
    List<ObjectiveRawCaptureGate.Row> rows=g.seal(true);
    check(rows.size()==11);
    check(rows.get(0).disposition==ObjectiveRawCaptureGate.Disposition.PRESENT_RAW && rows.get(0).rawCount==0);
    check(rows.get(1).disposition==ObjectiveRawCaptureGate.Disposition.ABSENT && rows.get(1).rawCount==null);
    check(rows.get(2).disposition==ObjectiveRawCaptureGate.Disposition.NULL && rows.get(2).rawCount==null);
    check(rows.get(3).disposition==ObjectiveRawCaptureGate.Disposition.INVALID && rows.get(3).rawCount==null);
    check(rows.get(4).disposition==ObjectiveRawCaptureGate.Disposition.INVALID && rows.get(4).rawCount==null);
    check(rows.get(5).disposition==ObjectiveRawCaptureGate.Disposition.DUPLICATE && rows.get(5).rawCount==null);
    check(rows.get(6).disposition==ObjectiveRawCaptureGate.Disposition.DUPLICATE && rows.get(6).rawCount==null);
    check(rows.get(7).disposition==ObjectiveRawCaptureGate.Disposition.UNVERIFIED && rows.get(7).rawCount==null);
    check(rows.get(8).disposition==ObjectiveRawCaptureGate.Disposition.UNVERIFIED && rows.get(8).rawCount==null);
    check(rows.get(9).rawCount==2 && rows.get(9).rawStateCode==U);
    check(rows.get(10).rawCount==4 && rows.get(10).rawStateCode==805306368);
    boolean sealed=false;
    try { add(g,11,21,ObjectiveRawCaptureGate.Presence.PRESENT,1); }
    catch (IllegalStateException expected) { sealed=true; }
    check(sealed);
    ObjectiveRawCaptureGate partial=gate();
    add(partial,1,11,ObjectiveRawCaptureGate.Presence.PRESENT,2);
    check(partial.seal(false).isEmpty());
    ObjectiveRawCaptureGate oversized=gate();
    for (int i=0;i<513;i++) add(oversized,i,11+i,ObjectiveRawCaptureGate.Presence.PRESENT,2);
    check(oversized.seal(true).isEmpty());
    boolean invalid=false;
    try { new ObjectiveRawCaptureGate("subject","capture",null,A,"quest",P,BEGIN,END); }
    catch (IllegalArgumentException expected) { invalid=true; }
    check(invalid);
    System.out.println("ObjectiveRawCaptureGateSelfTest OK");
  }
}

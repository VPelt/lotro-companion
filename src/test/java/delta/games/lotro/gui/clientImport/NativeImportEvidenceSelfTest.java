package delta.games.lotro.gui.clientImport;

import java.util.EnumMap;
import java.util.Map;

import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.session.status.ExtractableElementStatus;

/** Standalone collector tests. No game, import session, GUI, XML or MQTT access. */
public final class NativeImportEvidenceSelfTest {
  private static final String CHARACTER="Example",WORLD="ExampleWorld",ID="0000000000000001";
  private static final ExtractableElement BAGS=ExtractableElement.BAGS;
  private static final ExtractableElement QUESTS=ExtractableElement.QUESTS_STATUS;
  private static final ExtractableElement OWN=ExtractableElement.OWN_VAULT;
  private static final ExtractableElement SHARED=ExtractableElement.SHARED_VAULT;
  private static final ExtractableElement DEEDS=ExtractableElement.DEEDS_STATUS;

  private static void check(boolean condition,String name) {
    if(!condition) throw new AssertionError(name);
  }

  private static Map<ExtractableElement,ExtractableElementStatus> statuses() {
    return new EnumMap<>(ExtractableElement.class);
  }

  private static NativeImportEvidence.Collector newCollector() {
    NativeImportEvidence.Collector collector=new NativeImportEvidence.Collector();
    collector.started(100);
    return collector;
  }

  private static NativeImportEvidence snapshot(NativeImportEvidence.Collector collector) {
    return collector.snapshot(CHARACTER,WORLD,WORLD,CHARACTER,WORLD,ID);
  }

  private static NativeImportEvidence.Collector finishedCollector() {
    NativeImportEvidence.Collector collector=newCollector();
    collector.observe(CHARACTER,WORLD,true,200,statuses());
    return collector;
  }

  public static void main(String[] args) {
    NativeImportEvidence.Collector collector=newCollector();
    check(snapshot(collector)==null,"no final callback");
    Map<ExtractableElement,ExtractableElementStatus> progress=statuses();
    progress.put(BAGS,ExtractableElementStatus.IN_PROGRESS);
    progress.put(QUESTS,ExtractableElementStatus.DONE);
    collector.observe(null,null,false,110,progress);
    collector.observe(CHARACTER,WORLD,false,120,progress);
    progress.put(BAGS,ExtractableElementStatus.DONE);
    collector.observe(CHARACTER,WORLD,false,130,progress);
    Map<ExtractableElement,ExtractableElementStatus> terminal=statuses();
    terminal.put(BAGS,ExtractableElementStatus.DONE);
    terminal.put(OWN,ExtractableElementStatus.SKIPPED);
    terminal.put(SHARED,ExtractableElementStatus.FAILED);
    terminal.put(DEEDS,ExtractableElementStatus.UNKNOWN);
    collector.observe(CHARACTER,WORLD,true,150,terminal);
    NativeImportEvidence evidence=snapshot(collector);
    check(evidence!=null,"valid final identity");
    check(evidence.startedAt==100 && evidence.finishedAt==150,"capture interval");
    check(evidence.character.equals(CHARACTER) && evidence.world.equals(WORLD) &&
        evidence.internalGameId.equals(ID),"exact identity");
    check(evidence.finalStatus(BAGS).status==ExtractableElementStatus.DONE,"native DONE only");
    check(evidence.finalStatus(BAGS).observedAt==150,"terminal observation time");
    check(evidence.finalStatus(OWN).status==ExtractableElementStatus.SKIPPED,"skip preserved");
    check(evidence.finalStatus(SHARED).status==ExtractableElementStatus.FAILED,"failure preserved");
    check(evidence.finalStatus(DEEDS).status==ExtractableElementStatus.UNKNOWN,"explicit UNKNOWN preserved");
    check(evidence.finalStatus(QUESTS)==null,"missing terminal status not inferred from earlier DONE");
    check(evidence.transitions(QUESTS).get(0).status==ExtractableElementStatus.DONE,"earlier status history");
    check(evidence.transitions(BAGS).size()==2 &&
        evidence.transitions(BAGS).get(0).status==ExtractableElementStatus.IN_PROGRESS &&
        evidence.transitions(BAGS).get(0).observedAt==110 &&
        evidence.transitions(BAGS).get(1).status==ExtractableElementStatus.DONE &&
        evidence.transitions(BAGS).get(1).observedAt==130,"transitions captured in order");
    terminal.clear();
    check(evidence.finalStatus(BAGS).status==ExtractableElementStatus.DONE,"defensive terminal copy");
    try {
      evidence.transitions(BAGS).clear();
      throw new AssertionError("mutable transition list");
    } catch(UnsupportedOperationException expected) { }

    collector=finishedCollector();
    check(collector.snapshot(CHARACTER,WORLD,"Other",CHARACTER,WORLD,ID)==null,"session world mismatch");
    check(collector.snapshot(CHARACTER,WORLD,WORLD,"Other",WORLD,ID)==null,"summary character mismatch");
    check(collector.snapshot(CHARACTER,WORLD,WORLD,CHARACTER,"Other",ID)==null,"summary world mismatch");
    check(collector.snapshot("Other",WORLD,WORLD,CHARACTER,WORLD,ID)==null,"result character mismatch");
    check(collector.snapshot(CHARACTER,WORLD,WORLD,CHARACTER,WORLD,null)==null,"missing native ID");
    check(collector.snapshot(CHARACTER,WORLD,WORLD,CHARACTER,WORLD,"0000000000000000")==null,"zero native ID");
    check(collector.snapshot(CHARACTER,WORLD,WORLD,CHARACTER,WORLD,"1234")==null,"malformed native ID");

    collector=newCollector();
    collector.observe("Other",WORLD,false,120,statuses());
    collector.observe(CHARACTER,WORLD,true,200,statuses());
    check(snapshot(collector)==null,"conflicting callback identity");

    collector=newCollector();
    collector.observe(CHARACTER,WORLD,false,120,statuses());
    collector.observe(CHARACTER,null,true,200,statuses());
    check(snapshot(collector)==null,"missing terminal identity");

    collector=finishedCollector();
    collector.invalidate();
    check(snapshot(collector)==null,"diagnostic error fails closed");

    collector=newCollector();
    collector.observe(CHARACTER,WORLD,false,120,statuses());
    collector.observe(CHARACTER,WORLD,true,110,statuses());
    check(snapshot(collector)==null,"clock regression fails closed");

    collector=finishedCollector();
    collector.observe(CHARACTER,WORLD,false,210,statuses());
    check(snapshot(collector)==null,"late callback fails closed");
    // Independent direct-source prerequisites: exactly one same-worker active group.
    collector=newCollector();
    progress=statuses();
    progress.put(BAGS,ExtractableElementStatus.IN_PROGRESS);
    check(NativeImportEvidence.uniqueActiveGroup(progress)==BAGS,"one active group");
    collector.observe(CHARACTER,WORLD,false,120,progress);
    terminal=statuses();
    terminal.put(BAGS,ExtractableElementStatus.DONE);
    terminal.put(QUESTS,ExtractableElementStatus.DONE);
    collector.observe(CHARACTER,WORLD,true,200,terminal);
    evidence=snapshot(collector);
    check(evidence.directGroupCompleted(BAGS),"one active-to-done same-worker group");
    check(!evidence.directGroupCompleted(QUESTS),"DONE-only is not direct source proof");

    collector=newCollector();
    progress.put(OWN,ExtractableElementStatus.IN_PROGRESS);
    check(NativeImportEvidence.uniqueActiveGroup(progress)==null,"parallel groups ambiguous");
    collector.observe(CHARACTER,WORLD,false,120,progress);
    terminal.put(OWN,ExtractableElementStatus.DONE);
    collector.observe(CHARACTER,WORLD,true,200,terminal);
    evidence=snapshot(collector);
    check(!evidence.directGroupCompleted(BAGS)&&!evidence.directGroupCompleted(OWN),"parallel group observations withheld");

    collector=newCollector();
    progress.remove(OWN);
    collector.observe(CHARACTER,WORLD,false,110,progress);
    collector.observe(CHARACTER,WORLD,false,130,statuses());
    collector.observe(CHARACTER,WORLD,true,200,terminal);
    check(!snapshot(collector).directGroupCompleted(BAGS),"missing active status cannot bridge a gap");

    collector=newCollector();
    collector.observe(CHARACTER,WORLD,false,110,progress);
    collector.observe(CHARACTER,WORLD,false,120,terminal);
    collector.observe(CHARACTER,WORLD,false,130,progress);
    collector.observe(CHARACTER,WORLD,true,200,terminal);
    check(!snapshot(collector).directGroupCompleted(BAGS),"restarted group withheld");

    NativeImportEvidence.Collector otherThreadCollector=newCollector();
    final Map<ExtractableElement,ExtractableElementStatus> otherThreadProgress=progress;
    Thread foreignWorker=new Thread(() -> otherThreadCollector.observe(CHARACTER,WORLD,false,120,otherThreadProgress));
    foreignWorker.start();
    try { foreignWorker.join(); } catch(InterruptedException e) { throw new AssertionError(e); }
    otherThreadCollector.observe(CHARACTER,WORLD,true,200,terminal);
    evidence=snapshot(otherThreadCollector);
    check(evidence!=null&&!evidence.directGroupCompleted(BAGS),"foreign callback keeps diagnostics but never authorizes direct rows");
    System.out.println("NativeImportEvidenceSelfTest passed");
  }
}

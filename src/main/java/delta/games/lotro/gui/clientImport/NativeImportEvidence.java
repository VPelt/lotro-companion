package delta.games.lotro.gui.clientImport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import delta.games.lotro.memory.extraction.ExtractableElement;
import delta.games.lotro.memory.extraction.session.status.ExtractableElementStatus;

/**
 * Internal evidence from the existing Companion import status callback.
 * A native DONE status confirms only the status reported for that group.
 * It does not establish complete coverage, an empty container or any numeric count.
 * This object is not part of an export or MQTT message.
 */
final class NativeImportEvidence {
  static final class Observation {
    final ExtractableElementStatus status;
    final long observedAt;
    private Observation(ExtractableElementStatus status,long observedAt) {
      this.status=status;
      this.observedAt=observedAt;
    }
  }

  final String character,world,internalGameId;
  final long startedAt,finishedAt;
  private final Map<ExtractableElement,Observation> finalStatuses;
  private final Map<ExtractableElement,List<Observation>> transitions;

  private NativeImportEvidence(String character,String world,String internalGameId,long startedAt,long finishedAt,
      Map<ExtractableElement,Observation> finalStatuses,
      Map<ExtractableElement,List<Observation>> transitions) {
    this.character=character;
    this.world=world;
    this.internalGameId=internalGameId;
    this.startedAt=startedAt;
    this.finishedAt=finishedAt;
    this.finalStatuses=immutableCopy(finalStatuses);
    Map<ExtractableElement,List<Observation>> history=new EnumMap<>(ExtractableElement.class);
    transitions.forEach((element,observations) ->
        history.put(element,Collections.unmodifiableList(new ArrayList<>(observations))));
    this.transitions=Collections.unmodifiableMap(history);
  }

  private static <T> Map<ExtractableElement,T> immutableCopy(Map<ExtractableElement,T> input) {
    Map<ExtractableElement,T> copy=new EnumMap<>(ExtractableElement.class);
    copy.putAll(input);
    return Collections.unmodifiableMap(copy);
  }

  /** Null means the final callback did not supply a status for this group. */
  Observation finalStatus(ExtractableElement element) { return finalStatuses.get(element); }

  /** Changes in the native callback's reported statuses, not gameplay event history. */
  List<Observation> transitions(ExtractableElement element) {
    return transitions.getOrDefault(element,Collections.emptyList());
  }

  /** Mutable collector, confined to this import; only the defensive copy escapes. */
  static final class Collector {
    private final Map<ExtractableElement,List<Observation>> history=new EnumMap<>(ExtractableElement.class);
    private Map<ExtractableElement,Observation> finalStatuses;
    private String callbackCharacter,callbackWorld;
    private long startedAt,finishedAt,lastObservedAt;
    private boolean invalid,finished,started;

    synchronized void started(long time) {
      if(started || time<=0) { invalid=true; return; }
      started=true;
      startedAt=time;
      lastObservedAt=time;
    }

    synchronized void invalidate() { invalid=true; }

    /** Capture the status values synchronously, before the existing UI callback. */
    synchronized void observe(String character,String world,boolean isFinished,long observedAt,
        Map<ExtractableElement,ExtractableElementStatus> statuses) {
      if(!started || observedAt<lastObservedAt || finished) { invalid=true; return; }
      lastObservedAt=observedAt;
      if(present(character)) {
        if(callbackCharacter!=null && !callbackCharacter.equals(character)) invalid=true;
        callbackCharacter=character;
      }
      if(present(world)) {
        if(callbackWorld!=null && !callbackWorld.equals(world)) invalid=true;
        callbackWorld=world;
      }

      Map<ExtractableElement,Observation> current=new EnumMap<>(ExtractableElement.class);
      for(Map.Entry<ExtractableElement,ExtractableElementStatus> entry : statuses.entrySet()) {
        ExtractableElementStatus status=entry.getValue();
        if(status==null) continue;
        ExtractableElement element=entry.getKey();
        Observation observation=new Observation(status,observedAt);
        current.put(element,observation);
        List<Observation> changes=history.computeIfAbsent(element,key -> new ArrayList<>());
        if(changes.isEmpty() || changes.get(changes.size()-1).status!=status) changes.add(observation);
      }
      if(isFinished) {
        finished=true;
        finishedAt=observedAt;
        finalStatuses=current;
        // An earlier identity alone is insufficient: the terminal callback must identify the toon.
        if(!present(character)||!present(world)) invalid=true;
      }
    }

    /**
     * The final session identity, existing completed-result identity and native callback identity
     * must all agree exactly; a missing/invalid ID or any ambiguity yields no evidence.
     */
    synchronized NativeImportEvidence snapshot(String resultCharacter,String resultWorld,
        String sessionWorld,String summaryCharacter,String summaryWorld,String id) {
      if(invalid || !finished || !present(resultCharacter) || !present(resultWorld) ||
          !resultCharacter.equals(callbackCharacter) || !resultWorld.equals(callbackWorld) ||
          !resultWorld.equals(sessionWorld) ||
          !resultCharacter.equals(summaryCharacter) || !resultWorld.equals(summaryWorld) ||
          id==null || !id.matches("[0-9A-F]{16}") || "0000000000000000".equals(id)) return null;
      return new NativeImportEvidence(resultCharacter,resultWorld,id,startedAt,finishedAt,finalStatuses,history);
    }

    private static boolean present(String value) { return value!=null && !value.trim().isEmpty(); }
  }
}

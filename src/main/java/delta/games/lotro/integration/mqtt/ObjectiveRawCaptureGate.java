package delta.games.lotro.integration.mqtt;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Internal/source-only gate for a future normal pre-normalization callback.
 * It authenticates neither a caller nor a capture. The existing normal
 * import must attest the exact subject, capture interval, model and attempt
 * before constructing this class. Never construct these from saved XML,
 * normalized Core status, display names or completion counts.
 *
 * Results are local raw-event evidence only: no export, no global objective
 * ID, no canonical progress status, no completion trigger.
 */
final class ObjectiveRawCaptureGate {
  private static final int MAX_ROWS=512; // existing D3a bound per parent
  enum Presence { PRESENT, ABSENT, NULL, INVALID }
  enum Disposition { PRESENT_RAW, ABSENT, NULL, INVALID, UNVERIFIED, DUPLICATE }

  static final class Row {
    final ObjectiveModelWitness.Binding binding;
    final Disposition disposition;
    final Integer rawCount, rawStateCode;
    private Row(ObjectiveModelWitness.Binding binding, Disposition disposition,
        Integer rawCount, Integer rawStateCode) {
      this.binding=binding; this.disposition=disposition;
      this.rawCount=rawCount; this.rawStateCode=rawStateCode;
    }
  }

  private final String subject, capture, attempt, model, parentType;
  private final int parentId;
  final Instant observedNotBefore, observedNotAfter;
  private final Map<Long,Row> rows=new LinkedHashMap<>();
  private int seen;
  private boolean overflow, sealed;

  ObjectiveRawCaptureGate(String subject, String capture, String attempt, String model,
      String parentType, int parentId, Instant observedNotBefore, Instant observedNotAfter) {
    if (!token(subject) || !token(capture) || !token(attempt)
        || model==null || !model.matches("[0-9a-f]{64}")
        || !("quest".equals(parentType) || "deed".equals(parentType))
        || parentId==0 || observedNotBefore==null || observedNotAfter==null
        || observedNotAfter.isBefore(observedNotBefore))
      throw new IllegalArgumentException("exact source context and interval required");
    this.subject=subject; this.capture=capture; this.attempt=attempt; this.model=model;
    this.parentType=parentType; this.parentId=parentId;
    this.observedNotBefore=observedNotBefore; this.observedNotAfter=observedNotAfter;
  }

  private static boolean token(String value) {
    // Opaque caller-attested identity; no guessed fallback or logging.
    return value!=null && !value.trim().isEmpty() && value.length()<=256;
  }

  /**
   * Caller first resolves the actual event in the pinned model using
   * ObjectiveModelWitness.resolve. A second occurrence at a local locus
   * invalidates that locus even if both occurrences have the same count.
   * Other valid loci remain independently available. Never coerce null,
   * absent or a negative counter to zero. A presence classification must
   * be made at the source, not reconstructed from a nullable getter.
   */
  void observe(String sourceSubject, String sourceCapture, String sourceAttempt,
      ObjectiveModelWitness.Binding binding, Integer rawParentId, Integer rawEventId,
      Integer rawStateCode, Presence presence, Integer rawCount) {
    if (sealed) throw new IllegalStateException("capture sealed");
    // A row from a different character/capture/attempt cannot contribute.
    if (!subject.equals(sourceSubject) || !capture.equals(sourceCapture)
        || !attempt.equals(sourceAttempt)) return;
    if (overflow) return;
    if (++seen>MAX_ROWS) {
      overflow=true; rows.clear(); return;
    }
    if (binding==null || !model.equals(binding.modelSha256)
        || !parentType.equals(binding.parentType) || binding.parentId!=parentId
        || binding.objectiveIndex<0 || binding.conditionIndex<0 || binding.eventId<1) return;
    long key=((long)binding.objectiveIndex<<32) | (binding.conditionIndex & 0xffffffffL);
    if (rows.containsKey(key)) {
      rows.put(key,new Row(binding,Disposition.DUPLICATE,null,null)); return;
    }
    // The pinned 5.30 builder's DynamicQuestEvent example includes
    // m_questDID, m_questEventID and raw m_uCount. Only use a raw event when
    // parent/event provenance is independently confirmed. Missing is unknown.
    if (rawParentId==null || rawParentId.intValue()!=parentId
        || rawEventId==null || rawEventId.intValue()!=binding.eventId) {
      rows.put(key,new Row(binding,Disposition.UNVERIFIED,null,null)); return;
    }
    Disposition disposition=Disposition.INVALID;
    Integer value=null;
    if (presence==Presence.PRESENT && rawCount!=null && rawCount.intValue()>=0) {
      disposition=Disposition.PRESENT_RAW; value=rawCount;
    } else if (presence==Presence.ABSENT && rawCount==null) {
      disposition=Disposition.ABSENT;
    } else if (presence==Presence.NULL && rawCount==null) {
      disposition=Disposition.NULL;
    }
    // Preserve source state code without deriving or propagating completion.
    rows.put(key,new Row(binding,disposition,value,rawStateCode));
  }

  /**
   * A complete iteration of the bounded source parent's event list is
   * required to exclude later duplicate occurrences. This is not a claim
   * that the game supplied every condition, nor a canonical complete
   * coverage flag. An aborted or oversized scan has no raw row result;
   * unrelated ordinary parent facts are outside this class.
   */
  List<Row> seal(boolean parentTraversalFinished) {
    if (sealed) throw new IllegalStateException("capture sealed");
    sealed=true;
    if (!parentTraversalFinished || overflow) return Collections.emptyList();
    return Collections.unmodifiableList(new ArrayList<>(rows.values()));
  }
}

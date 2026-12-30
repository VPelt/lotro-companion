package delta.games.lotro.integration.mqtt;

import java.util.HashSet;
import java.util.Set;
import delta.games.lotro.lore.deeds.DeedDescription;
import delta.games.lotro.lore.quests.Achievable;
import delta.games.lotro.lore.quests.QuestDescription;
import delta.games.lotro.lore.quests.objectives.Objective;
import delta.games.lotro.lore.quests.objectives.ObjectiveCondition;

/** Source-only gate for a future pre-normalization capture. No export or game access.
 * The caller must attest the loaded master artifact and capture model revision.
 * A local event binding is NOT a global Log Book objective ID or an attempt ID.
 */
final class ObjectiveModelWitness {
  private ObjectiveModelWitness() {}
  static final class Binding {
    final String modelSha256;
    final String parentType;
    final int parentId, objectiveIndex, conditionIndex, eventId;
    Binding(String digest, String type, int parent, int objective, int condition, int event) {
      modelSha256=digest; parentType=type; parentId=parent;
      objectiveIndex=objective; conditionIndex=condition; eventId=event;
    }
  }

  /** Match only a source-observed raw event ID to the exact pinned model.
   * Serialized status XML by itself cannot call this successfully.
   * A duplicate or missing explicit locus is withheld; never map by label/order.
   */
  static Binding resolve(Achievable model, String loadedModelSha256, String captureModelSha256,
      String parentType, int parentId, int objectiveIndex, int conditionIndex, Integer rawEventId) {
    if (model==null || loadedModelSha256==null || !loadedModelSha256.matches("[0-9a-f]{64}")
        || !loadedModelSha256.equals(captureModelSha256) || parentId==0
        || model.getIdentifier()!=parentId || objectiveIndex<0 || conditionIndex<0
        || rawEventId==null || rawEventId.intValue()<1) return null;
    if (!("quest".equals(parentType) && model instanceof QuestDescription)
        && !("deed".equals(parentType) && model instanceof DeedDescription)) return null;

    Objective found=null;
    for (Objective o:model.getObjectives().getObjectives()) {
      if (o==null || o.getIndex()!=objectiveIndex) continue;
      if (found!=null) return null;
      found=o;
    }
    if (found==null) return null;

    // getConditionByEventID() alone returns the first match. Validate uniqueness
    // of both the explicit event and the index before accepting its result.
    Set<Integer> indices=new HashSet<>();
    Set<Integer> events=new HashSet<>();
    ObjectiveCondition condition=null;
    for (ObjectiveCondition c:found.getConditions()) {
      if (c==null || c.getIndex()<0 || !indices.add(c.getIndex())) return null;
      int event=c.getEventID();
      // A condition without an event link is not evidence of another event.
      if (event>0 && !events.add(event)) return null;
      if (event==rawEventId.intValue()) condition=c;
    }
    if (condition==null || condition.getIndex()!=conditionIndex
        || found.getConditionByEventID(rawEventId.intValue())!=condition) return null;
    return new Binding(loadedModelSha256,parentType,parentId,objectiveIndex,conditionIndex,rawEventId);
  }
}

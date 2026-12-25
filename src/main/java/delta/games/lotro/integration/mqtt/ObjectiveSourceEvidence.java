package delta.games.lotro.integration.mqtt;

import static delta.games.lotro.integration.mqtt.CompanionSnapshot.object;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Serialized Companion core evidence, NOT proved native counters or stable objective IDs. */
final class ObjectiveSourceEvidence {
  private ObjectiveSourceEvidence() {}
  static final String FIELD="objectiveSourceEvidence";
  static final String FORMAT="companion-core-24.12-status-xml";
  private static final int MAX_OBJECTIVES=128, MAX_CONDITIONS=128, MAX_ROWS=512;

  /** A missing/malformed/ambiguous nested section cannot erase a previous observation.
   * Core initializes missing count to zero and completed count to required count;
   * an explicit XML attribute is still only serialized source evidence.
   */
  static Map<String,Object> parse(Element parent,String state,Long completionCount) {
    if(!"UNDERWAY".equals(state)) return null;
    List<Object> objectives=new ArrayList<>();
    Set<Long> objectiveIndices=new HashSet<>();
    int rows=0;
    for(Element obj:children(parent,"objectiveStatus")) {
      Long index=nonNegativeInt(obj,"index");
      if(index==null||!objectiveIndices.add(index)||objectives.size()>=MAX_OBJECTIVES) return null;
      List<Object> conditions=new ArrayList<>();
      Set<Long> conditionIndices=new HashSet<>();
      for(Element cond:children(obj,"conditionStatus")) {
        Long ci=nonNegativeInt(cond,"index");
        if(ci==null||!conditionIndices.add(ci)||conditions.size()>=MAX_CONDITIONS||++rows>MAX_ROWS) return null;
        Long serialized=nonNegativeInt(cond,"count");
        boolean countPresent=cond.hasAttribute("count");
        // Do not export keys: their semantics/identity not verified, never derive count from list size.
        Map<String,Object> c=object("conditionIndex",ci,"sourceState",sourceState(cond),
            "countStatus","unknown","count",null,
            "serializedCount",serialized,
            "serializedCountStatus",serialized!=null?"present_unverified":countPresent?"invalid":"absent");
        conditions.add(c);
      }
      Map<String,Object> o=object("objectiveIndex",index,"sourceState",sourceState(obj),
          "coverage","partial","conditions",conditions);
      objectives.add(o);
    }
    if(objectives.isEmpty()) return null;
    return object("sourceFormat",FORMAT,"identityKind","parent_local_zero_based_indices",
        "coverage","partial","attemptIdentityStatus","unknown",
        "serializedCompletionCount",completionCount,
        "objectives",objectives);
  }
  private static Long nonNegativeInt(Element e,String attr) {
    if(!e.hasAttribute(attr)) return null;
    try {
      long n=Long.parseLong(e.getAttribute(attr));
      return n>=0&&n<=Integer.MAX_VALUE?n:null;
    } catch(NumberFormatException ex) { return null; }
  }
  private static String sourceState(Element e) {
    String value=e.getAttribute("state");
    return "UNDERWAY".equals(value)||"COMPLETED".equals(value)?value:null;
  }
  private static List<Element> children(Element e,String tag) {
    List<Element> result=new ArrayList<>();
    for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())
      if(n instanceof Element && tag.equals(n.getNodeName())) result.add((Element)n);
    return result;
  }
}

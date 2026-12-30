package delta.games.lotro.integration.mqtt;

import delta.games.lotro.lore.deeds.DeedDescription;
import delta.games.lotro.lore.quests.QuestDescription;
import delta.games.lotro.lore.quests.objectives.ConditionType;
import delta.games.lotro.lore.quests.objectives.DefaultObjectiveCondition;
import delta.games.lotro.lore.quests.objectives.Objective;

/** Synthetic pure-model regression, no character, publisher, or native game process. */
public final class ObjectiveModelWitnessSelfTest {
  private static final String A="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
  private static final String B="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
  private static final int P=1234;
  private static void check(boolean ok) { if(!ok) throw new AssertionError("binding gate"); }
  private static DefaultObjectiveCondition condition(int event) {
    DefaultObjectiveCondition c=new DefaultObjectiveCondition(ConditionType.MONSTER_DIED);
    c.setEventID(event); return c;
  }
  public static void main(String[] args) {
    QuestDescription q=new QuestDescription(); q.setIdentifier(P);
    Objective o=new Objective(); o.setIndex(7);
    DefaultObjectiveCondition c=condition(12), other=condition(55);
    o.addCondition(c); o.addCondition(other); q.getObjectives().addObjective(o);
    // Exact objective source index (not list position), exact condition and event.
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),12)!=null);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,0,c.getIndex(),12)==null);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,other.getIndex(),12)==null);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),null)==null);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),0)==null);
    check(ObjectiveModelWitness.resolve(q,A,B,"quest",P,7,c.getIndex(),12)==null);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P+1,7,c.getIndex(),12)==null);
    check(ObjectiveModelWitness.resolve(q,A,A,"deed",P,7,c.getIndex(),12)==null);

    DeedDescription d=new DeedDescription(); d.setIdentifier(P);
    d.getObjectives().addObjective(o);
    check(ObjectiveModelWitness.resolve(d,A,A,"deed",P,7,c.getIndex(),12)!=null);
    check(ObjectiveModelWitness.resolve(d,A,A,"quest",P,7,c.getIndex(),12)==null);

    // Event ID may be parent/objective-local; same event in another objective is fine.
    Objective another=new Objective(); another.setIndex(8);
    another.addCondition(condition(12)); q.getObjectives().addObjective(another);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),12)!=null);

    // Ambiguous event or condition index in the selected objective is not safe.
    other.setEventID(12);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),12)==null);
    other.setEventID(55); other.setIndex(c.getIndex());
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),12)==null);
    other.setIndex(c.getIndex()+1);
    another.setIndex(7);
    check(ObjectiveModelWitness.resolve(q,A,A,"quest",P,7,c.getIndex(),12)==null);
    check(ObjectiveModelWitness.resolve(null,A,A,"quest",P,7,0,12)==null);
    System.out.println("ObjectiveModelWitnessSelfTest OK");
  }
}

package delta.games.lotro.integration.mqtt;

import delta.games.lotro.dat.data.PropertiesSet;
import delta.games.lotro.dat.data.PropertyDefinition;
import delta.games.lotro.dat.data.PropertyType;
import delta.games.lotro.dat.data.PropertyValue;
import delta.games.lotro.dat.wlib.ClassInstance;
import delta.games.lotro.dat.wlib.ValueType;
import delta.games.lotro.dat.wlib.classes.AttributeDefinition;
import delta.games.lotro.dat.wlib.classes.ClassDefinition;

final class NativeDecodedFieldEvidenceSelfTest {
  private static void expect(NativeDecodedFieldEvidence.Observation result,
      NativeDecodedFieldEvidence.State state, Integer value) {
    if(result.state!=state || (value==null?result.value!=null:!value.equals(result.value)))
      throw new AssertionError(state+" expected, got "+result.state+" / "+result.value);
  }

  private static void set(PropertiesSet props,String field,Object value) {
    PropertyDefinition def=new PropertyDefinition(1,field,PropertyType.INT);
    props.setProperty(new PropertyValue(def,value,null));
  }

  public static void main(String[] args) {
    expect(NativeDecodedFieldEvidence.bagQuantity(null),NativeDecodedFieldEvidence.State.NO_INPUT,null);
    PropertiesSet props=new PropertiesSet();
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.ABSENT,null);
    set(props,"Inventory_Quantity",null);
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_NULL,null);
    set(props,"Inventory_Quantity",Integer.valueOf(0));
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_INVALID,null);
    set(props,"Inventory_Quantity","3");
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_INVALID,null);
    set(props,"Inventory_Quantity",Integer.valueOf(1));
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_POSITIVE,1);
    expect(NativeDecodedFieldEvidence.vaultQuantity(props),NativeDecodedFieldEvidence.State.ABSENT,null);
    set(props,"Bank_Repository_Quantity",Integer.valueOf(8));
    expect(NativeDecodedFieldEvidence.vaultQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_POSITIVE,8);
    expect(NativeDecodedFieldEvidence.bagQuantity(props),NativeDecodedFieldEvidence.State.PRESENT_POSITIVE,1);

    ClassDefinition def=new ClassDefinition(1,"DynamicQuestEvent");
    AttributeDefinition count=new AttributeDefinition(def,"m_uCount",0,ValueType.INTEGER);
    def.addAttribute(count);
    ClassInstance event=new ClassInstance(def);
    expect(NativeDecodedFieldEvidence.objectiveCount(null),NativeDecodedFieldEvidence.State.NO_INPUT,null);
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_NULL,null);
    event.setAttributeValue(count,null);
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_NULL,null);
    event.setAttributeValue(count,Integer.valueOf(0));
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_INTEGER,0);
    event.setAttributeValue(count,Integer.valueOf(4));
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_INTEGER,4);
    event.setAttributeValue(count,Integer.valueOf(-1));
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_INVALID,null);
    event.setAttributeValue(count,"4");
    expect(NativeDecodedFieldEvidence.objectiveCount(event),NativeDecodedFieldEvidence.State.UNATTESTED_INVALID,null);
    System.out.println("NativeDecodedFieldEvidenceSelfTest OK (16 assertions)");
  }
}

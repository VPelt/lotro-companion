package delta.games.lotro.integration.mqtt;

import delta.games.lotro.dat.data.PropertiesSet;
import delta.games.lotro.dat.data.PropertyValue;
import delta.games.lotro.dat.wlib.ClassInstance;

/**
 * Adapter for values already decoded by the existing import libraries, before their
 * conversion to bag/vault quantities or objective status. Not a capture or export.
 */
final class NativeDecodedFieldEvidence {
  enum State {
    NO_INPUT, ABSENT, PRESENT_NULL, PRESENT_INVALID, PRESENT_POSITIVE,
    UNATTESTED_NULL, UNATTESTED_INVALID, UNATTESTED_INTEGER
  }

  static final class Observation {
    final State state;
    final Integer value;
    private Observation(State state, Integer value) {
      this.state=state;
      this.value=value;
    }
  }

  private NativeDecodedFieldEvidence() {}

  static Observation bagQuantity(PropertiesSet alreadyDecoded) {
    return storageQuantity(alreadyDecoded, "Inventory_Quantity");
  }

  static Observation vaultQuantity(PropertiesSet alreadyDecoded) {
    return storageQuantity(alreadyDecoded, "Bank_Repository_Quantity");
  }

  /**
   * Presence refers only to the decoded PropertiesSet, not to an independently
   * attested native source field. It does not establish a successful save, owner,
   * completeness, occurrence uniqueness or publishable inventory.
   */
  private static Observation storageQuantity(PropertiesSet props, String name) {
    if(props==null) return new Observation(State.NO_INPUT,null);
    if(!props.hasProperty(name)) return new Observation(State.ABSENT,null);
    PropertyValue entry=props.getPropertyValueByName(name);
    if(entry==null) return new Observation(State.PRESENT_INVALID,null);
    Object value=entry.getValue();
    if(value==null) return new Observation(State.PRESENT_NULL,null);
    if(!(value instanceof Integer) || ((Integer)value).intValue()<1)
      return new Observation(State.PRESENT_INVALID,null);
    return new Observation(State.PRESENT_POSITIVE,(Integer)value);
  }

  /**
   * ClassInstance's API cannot distinguish an unset attribute from an explicit
   * null and provides no decoder presence attestation. Even an integer, including
   * zero, is only an unverified pre-builder observation, not an operational fact.
   */
  static Observation objectiveCount(ClassInstance alreadyDecoded) {
    if(alreadyDecoded==null) return new Observation(State.NO_INPUT,null);
    Object value=alreadyDecoded.getAttributeValue("m_uCount");
    if(value==null) return new Observation(State.UNATTESTED_NULL,null);
    if(!(value instanceof Integer) || ((Integer)value).intValue()<0)
      return new Observation(State.UNATTESTED_INVALID,null);
    return new Observation(State.UNATTESTED_INTEGER,(Integer)value);
  }
}

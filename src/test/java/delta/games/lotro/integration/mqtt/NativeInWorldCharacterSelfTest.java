package delta.games.lotro.integration.mqtt;

import delta.games.lotro.dat.data.PropertiesSet;
import delta.games.lotro.dat.data.PropertyDefinition;
import delta.games.lotro.dat.data.PropertyType;
import delta.games.lotro.dat.data.PropertyValue;
import delta.games.lotro.dat.wlib.ClassInstance;
import delta.games.lotro.dat.wlib.classes.ClassDefinition;
import delta.games.lotro.memory.entities.EntityData;
import delta.games.lotro.memory.extraction.extractors.ExtractionUtils;
import delta.games.lotro.memory.extraction.session.ImportSessionData;

public final class NativeInWorldCharacterSelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  private static ImportSessionData summary(long id,String name,String world,boolean avatar) {
    ImportSessionData data=new ImportSessionData();
    data.setServer(world);
    EntityData entity=new EntityData(id);
    PropertiesSet properties=new PropertiesSet();
    if(name!=null) properties.setProperty(new PropertyValue(new PropertyDefinition(1,"Name",PropertyType.STRING),name,null));
    entity.setProperties(properties);
    data.setMainEntity(entity);
    if(avatar) data.setMainAvatar(new ClassInstance(new ClassDefinition(1,"SyntheticAvatar")));
    return data;
  }
  public static void main(String[] args) {
    // Synthetic witness IDs, classified via the installed native API.
    long playing=0x0200000000000001L, selection=1L;
    req(!ExtractionUtils.isLoginCharacter(playing) && ExtractionUtils.isLoginCharacter(selection),"native classifier contract");
    ImportSessionData valid=summary(playing,"Example","TestWorld",true);
    NativeInWorldCharacter character=NativeInWorldCharacter.fromFreshSummary(1,valid).get();
    req(character.name.equals("Example") && character.world.equals("TestWorld") && character.entityId==playing,"positive identity");
    req(!NativeInWorldCharacter.fromFreshSummary(0,valid).isPresent(),"no client");
    req(!NativeInWorldCharacter.fromFreshSummary(2,valid).isPresent(),"ambiguous client");
    req(!NativeInWorldCharacter.fromFreshSummary(1,summary(selection,"Example","TestWorld",true)).isPresent(),"selection screen");
    req(!NativeInWorldCharacter.fromFreshSummary(1,summary(playing,"Example","TestWorld",false)).isPresent(),"missing local avatar");
    req(!NativeInWorldCharacter.fromFreshSummary(1,summary(playing,null,"TestWorld",true)).isPresent(),"missing name");
    req(!NativeInWorldCharacter.fromFreshSummary(1,summary(playing,"Example",null,true)).isPresent(),"missing world");
    req(!character.equals(NativeInWorldCharacter.fromFreshSummary(1,summary(playing,"Different","TestWorld",true)).get()),"changed identity");
    System.out.println("NativeInWorldCharacter: nine source-contract assertions passed");
  }
}

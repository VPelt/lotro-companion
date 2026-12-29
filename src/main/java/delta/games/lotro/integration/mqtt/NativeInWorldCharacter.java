package delta.games.lotro.integration.mqtt;

import java.util.Objects;
import java.util.Optional;
import delta.games.lotro.dat.data.PropertiesSet;
import delta.games.lotro.memory.entities.EntityData;
import delta.games.lotro.memory.extraction.extractors.ExtractionUtils;
import delta.games.lotro.memory.extraction.session.ImportSessionData;
import delta.games.lotro.utils.StringUtils;

/** Positive character witness from the supported native 6.9 summary result.
 * This class does not open a process or call the native privilege fallback.
 * The caller must provide fresh data from exactly one normally accessible
 * client; count all discovered clients, not only accessible ones. The entity ID is not a login/session-generation token.
 */
final class NativeInWorldCharacter {
  final String world;
  final String name;
  final long entityId;

  private NativeInWorldCharacter(String world,String name,long entityId) {
    this.world=world;
    this.name=name;
    this.entityId=entityId;
  }

  static Optional<NativeInWorldCharacter> fromFreshSummary(int discoveredClients, ImportSessionData data) {
    if(discoveredClients!=1 || data==null) return Optional.empty();
    try {
      EntityData entity=data.getMainEntity();
      if(entity==null || data.getMainAvatar()==null) return Optional.empty();
      long entityId=entity.getEntityId();
      if(ExtractionUtils.isLoginCharacter(entityId)) return Optional.empty();
      PropertiesSet properties=entity.getProperties();
      Object nativeName=properties==null?null:properties.getProperty("Name");
      if(!(nativeName instanceof String)) return Optional.empty();
      // Same name normalization as the ordinary native CharacterFileExtractor.
      String name=StringUtils.fixName((String)nativeName).trim();
      String world=data.getServer();
      if(!MqttSettings.validIdentity(name,world)) return Optional.empty();
      return Optional.of(new NativeInWorldCharacter(world,name,entityId));
    } catch(RuntimeException | LinkageError unavailable) {
      return Optional.empty();
    }
  }

  @Override public boolean equals(Object other) {
    if(!(other instanceof NativeInWorldCharacter)) return false;
    NativeInWorldCharacter c=(NativeInWorldCharacter)other;
    return entityId==c.entityId && world.equals(c.world) && name.equals(c.name);
  }

  @Override public int hashCode() { return Objects.hash(world,name,entityId); }
}

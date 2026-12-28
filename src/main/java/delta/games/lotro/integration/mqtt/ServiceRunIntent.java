package delta.games.lotro.integration.mqtt;

/**
 * The existing GUI's persisted periodicEnabled flag is the desired service
 * state, not evidence that SCM is RUNNING. Use it only after the controlled
 * GUI-to-SCM ownership transition. No settings or credentials are written.
 */
final class ServiceRunIntent {
  @FunctionalInterface interface ReadSettings {
    MqttSettings read() throws Exception;
  }

  private ServiceRunIntent() {}

  /** Evaluated in the already-approved normal user profile of the SCM host. */
  static boolean allowed() { return allowed(MqttSettings::load); }

  static boolean allowed(ReadSettings read) {
    try {
      MqttSettings settings=read.read();
      if(settings==null || !settings.enabled) return false;
      settings.validateSync();
      return true;
    } catch(Exception | LinkageError unavailable) {
      // Fail closed; do not expose settings or credential details.
      return false;
    }
  }
}

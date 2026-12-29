package delta.games.lotro.integration.mqtt;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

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

  /** A service capture owns one persisted routing/selection snapshot. A GUI
   * settings write can happen in another JVM while an identity probe, connect
   * or previous MQTT message is in flight. Once a mismatch or failed read is
   * observed, that capture cannot revive even if the old values are restored.
   */
  static BooleanSupplier captureGuard(MqttSettings expected, BooleanSupplier current) {
    return captureGuard(expected,current,MqttSettings::load);
  }

  static BooleanSupplier captureGuard(MqttSettings expected, BooleanSupplier current, ReadSettings read) {
    AtomicBoolean valid=new AtomicBoolean(true);
    return ()->{
      if(!valid.get()) return false;
      try {
        // Check before and after the potentially blocking native identity probe.
        if(matches(expected,read) && current.getAsBoolean() && matches(expected,read))
          return valid.get();
      } catch(Exception | LinkageError unavailable) {
        // Fail closed; do not expose configuration or credentials.
      }
      valid.set(false);
      return false;
    };
  }

  private static boolean matches(MqttSettings expected, ReadSettings read) throws Exception {
    MqttSettings latest=read.read();
    if(expected==null || !expected.enabled || !expected.sameConfiguration(latest)) return false;
    latest.validateSync();
    return true;
  }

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

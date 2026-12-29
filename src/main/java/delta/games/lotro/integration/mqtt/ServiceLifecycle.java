package delta.games.lotro.integration.mqtt;

import java.util.Objects;

/**
 * Coordinates the already installed service with the existing Companion settings.
 * Call on the GUI's background work path, never on the Swing event thread.
 * This class does not install a service or transfer cadence/import ownership.
 */
final class ServiceLifecycle {
  interface SettingsStore {
    MqttSettings load() throws Exception;
    void save(MqttSettings settings) throws Exception;
  }

  static final class Result {
    final Boolean desired;
    final boolean persisted;
    final ServiceControl.Request request;
    final ServiceControl.State observed;

    Result(Boolean desired, boolean persisted, ServiceControl.Request request,
        ServiceControl.State observed) {
      this.desired=desired;
      this.persisted=persisted;
      this.request=request;
      this.observed=observed;
    }

    /** Desired intent and actual SCM status must both agree. */
    boolean confirmed() {
      return persisted && desired!=null &&
          observed==(desired?ServiceControl.State.RUNNING:ServiceControl.State.STOPPED);
    }
  }

  private final SettingsStore settings;
  private final ServiceControl service;

  ServiceLifecycle(SettingsStore settings, ServiceControl service) {
    this.settings=Objects.requireNonNull(settings);
    this.service=Objects.requireNonNull(service);
  }

  static ServiceLifecycle forInstalledWindowsService() {
    return new ServiceLifecycle(new SettingsStore() {
      @Override public MqttSettings load() throws Exception { return MqttSettings.load(); }
      @Override public void save(MqttSettings value) throws Exception { value.save(); }
    },new ServiceControl(new WindowsServiceControl()));
  }

  /** Start/stop changes the existing persisted intent; no second configuration. */
  synchronized Result setEnabled(boolean enabled) {
    final MqttSettings current;
    try {
      current=settings.load();
      if(current==null) return failed();
    } catch(Exception | LinkageError failure) {
      return failed();
    }
    return apply(current.withEnabled(enabled));
  }

  /** Save a settings-dialog change first. SCM is never requested on failed save. */
  synchronized Result apply(MqttSettings replacement) {
    if(replacement==null) return failed();
    try {
      if(replacement.enabled) replacement.validateSync();
      settings.save(replacement);
    } catch(Exception | LinkageError failure) {
      return failed();
    }
    return request(replacement);
  }

  /** The existing dialog/toggle already saved this exact desired settings instance.
   * Do not repeat the write, or act on a superseded queued GUI setting.
   */
  synchronized Result applyPersisted(MqttSettings expected) {
    try {
      MqttSettings current=settings.load();
      if(current==null || !current.sameConfiguration(expected)) return failed();
      if(current.enabled) current.validateSync();
      return request(current);
    } catch(Exception | LinkageError failure) {
      return failed();
    }
  }

  private Result request(MqttSettings desired) {
    ServiceControl.Request requested=desired.enabled?service.start():service.stop();
    // Request acceptance is not state; the service may still be pending.
    return new Result(desired.enabled,true,requested,service.status());
  }

  /** Passive observation; no write, start, stop or restart on opening/closing GUI. */
  synchronized Result observe() {
    try {
      MqttSettings latest=settings.load();
      if(latest==null) return failed();
      if(latest.enabled) latest.validateSync();
      return new Result(latest.enabled,true,null,service.status());
    } catch(Exception | LinkageError failure) {
      return failed();
    }
  }

  private Result failed() {
    return new Result(null,false,null,service.status());
  }
}

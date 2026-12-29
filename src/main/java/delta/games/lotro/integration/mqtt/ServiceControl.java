package delta.games.lotro.integration.mqtt;

import java.util.Objects;

/**
 * State contract for the existing GUI's future service buttons. An accepted SCM
 * control request is not proof of running/stopped; query again to update status.
 * No installer, persistence mutation, timer, privilege elevation or subprocess.
 */
final class ServiceControl {
  enum State { ABSENT, STOPPED, START_PENDING, RUNNING, STOP_PENDING, OTHER, UNAVAILABLE }
  enum Request { ACCEPTED, ALREADY, PENDING, UNAVAILABLE }
  enum Action { START, STOP }
  interface NativeAccess {
    State query();
    Request request(Action action);
  }

  private final NativeAccess access;
  ServiceControl(NativeAccess access) { this.access=Objects.requireNonNull(access); }
  State status() { return access.query(); }
  Request start() { return access.request(Action.START); }
  Request stop() { return access.request(Action.STOP); }

  /** Decide from the state obtained on the SAME handle used to issue the request. */
  static Request decide(State state, Action action) {
    switch(state) {
      case STOPPED: return action==Action.START?Request.ACCEPTED:Request.ALREADY;
      case RUNNING: return action==Action.STOP?Request.ACCEPTED:Request.ALREADY;
      case START_PENDING:
      case STOP_PENDING: return Request.PENDING;
      default: return Request.UNAVAILABLE;
    }
  }
}

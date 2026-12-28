package delta.games.lotro.integration.mqtt;

final class ServiceControlSelfTest {
  public static void main(String[] args) {
    expect(ServiceControl.State.STOPPED,ServiceControl.Request.ACCEPTED,ServiceControl.Request.ALREADY);
    expect(ServiceControl.State.RUNNING,ServiceControl.Request.ALREADY,ServiceControl.Request.ACCEPTED);
    expect(ServiceControl.State.START_PENDING,ServiceControl.Request.PENDING,ServiceControl.Request.PENDING);
    expect(ServiceControl.State.STOP_PENDING,ServiceControl.Request.PENDING,ServiceControl.Request.PENDING);
    expect(ServiceControl.State.OTHER,ServiceControl.Request.UNAVAILABLE,ServiceControl.Request.UNAVAILABLE);
    expect(ServiceControl.State.UNAVAILABLE,ServiceControl.Request.UNAVAILABLE,ServiceControl.Request.UNAVAILABLE);
    Fake nativeAccess=new Fake();
    ServiceControl control=new ServiceControl(nativeAccess);
    check(control.start()==ServiceControl.Request.ACCEPTED,"initial start request");
    check(control.status()==ServiceControl.State.STOPPED,"start requested is not proof of running");
    nativeAccess.state=ServiceControl.State.RUNNING;
    check(control.stop()==ServiceControl.Request.ACCEPTED,"stop requested");
    check(control.status()==ServiceControl.State.RUNNING,"stop requested is not proof of stopped");
    check(nativeAccess.calls==2,"no automatic extra control requests");
    System.out.println("ServiceControlSelfTest: 17 assertions passed; no actual SCM calls");
  }

  private static void expect(ServiceControl.State state,ServiceControl.Request start,ServiceControl.Request stop) {
    check(ServiceControl.decide(state,ServiceControl.Action.START)==start,"start "+state);
    check(ServiceControl.decide(state,ServiceControl.Action.STOP)==stop,"stop "+state);
  }

  private static void check(boolean ok,String message) { if(!ok) throw new AssertionError(message); }

  private static final class Fake implements ServiceControl.NativeAccess {
    ServiceControl.State state=ServiceControl.State.STOPPED;
    int calls;
    public ServiceControl.State query() { return state; }
    public ServiceControl.Request request(ServiceControl.Action action) {
      ++calls;
      return ServiceControl.decide(state,action);
    }
  }
}

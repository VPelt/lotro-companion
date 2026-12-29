package delta.games.lotro.integration.mqtt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ServiceLifecycleSelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  public static void main(String[] args) {
    List<String> operations=new ArrayList<>();
    final MqttSettings[] current={new MqttSettings(false,"tcp://example.invalid:1883","",false,15)};
    final boolean[] saveFails={false};
    final ServiceControl.State[] state={ServiceControl.State.STOPPED};
    final ServiceControl.Request[] response={ServiceControl.Request.ACCEPTED};
    ServiceLifecycle lifecycle=new ServiceLifecycle(new ServiceLifecycle.SettingsStore() {
      @Override public MqttSettings load() {
        operations.add("load");
        return current[0];
      }
      @Override public void save(MqttSettings next) throws Exception {
        operations.add("save:"+next.enabled);
        if(saveFails[0]) throw new java.io.IOException("synthetic");
        current[0]=next;
      }
    },new ServiceControl(new ServiceControl.NativeAccess() {
      @Override public ServiceControl.State query() {
        operations.add("query");
        return state[0];
      }
      @Override public ServiceControl.Request request(ServiceControl.Action action) {
        operations.add("request:"+action);
        if(response[0]==ServiceControl.Request.ACCEPTED)
          state[0]=action==ServiceControl.Action.START?ServiceControl.State.START_PENDING:ServiceControl.State.STOP_PENDING;
        return response[0];
      }
    }));

    ServiceLifecycle.Result start=lifecycle.setEnabled(true);
    req(operations.equals(Arrays.asList("load","save:true","request:START","query")),"persist enabled before SCM start");
    req(current[0].enabled && start.persisted && !start.confirmed(),"START_PENDING is not running");
    state[0]=ServiceControl.State.RUNNING;
    operations.clear();
    req(lifecycle.observe().confirmed() && operations.equals(Arrays.asList("load","query")),"passive observation confirms running");

    operations.clear();
    ServiceLifecycle.Result stop=lifecycle.setEnabled(false);
    req(operations.equals(Arrays.asList("load","save:false","request:STOP","query")),"persist disabled before SCM stop");
    req(stop.persisted && !stop.confirmed() && !current[0].enabled,"STOP_PENDING is not stopped");
    state[0]=ServiceControl.State.STOPPED;
    req(lifecycle.observe().confirmed(),"observed stopped");

    operations.clear();
    saveFails[0]=true;
    ServiceLifecycle.Result failed=lifecycle.setEnabled(true);
    req(!failed.persisted && !failed.confirmed() && failed.request==null,"no action when save failed");
    req(operations.equals(Arrays.asList("load","save:true","query")),"failed save does not call SCM");
    saveFails[0]=false;

    operations.clear();
    ServiceLifecycle.Result invalid=lifecycle.apply(new MqttSettings(true,"invalid","",false,15));
    req(!invalid.persisted && invalid.request==null && operations.equals(Arrays.asList("query")),"invalid configuration never persisted or started");

    operations.clear();
    response[0]=ServiceControl.Request.UNAVAILABLE;
    ServiceLifecycle.Result unavailable=lifecycle.setEnabled(true);
    req(unavailable.persisted && !unavailable.confirmed() && current[0].enabled,"desired intent retained on unavailable SCM");
    req(unavailable.request==ServiceControl.Request.UNAVAILABLE,"unavailable request is surfaced");
    operations.clear();
    response[0]=ServiceControl.Request.ACCEPTED;
    ServiceLifecycle.Result queued=lifecycle.applyPersisted(current[0]);
    req(queued.persisted && operations.equals(Arrays.asList("load","request:START","query")),
        "dialog already persisted: native request without duplicate save");
    operations.clear();
    ServiceLifecycle.Result stale=lifecycle.applyPersisted(current[0].withEnabled(false));
    req(!stale.persisted && stale.request==null && operations.equals(Arrays.asList("load","query")),
        "superseded GUI state never requests SCM");
    System.out.println("ServiceLifecycle: persistence ordering, independent state, failure and passive observation passed");
  }
}

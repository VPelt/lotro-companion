package delta.games.lotro.integration.mqtt;

public final class ServiceRunIntentSelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  public static void main(String[] args) {
    MqttSettings valid=new MqttSettings(true,"tcp://example.invalid:1883","",false,15);
    req(ServiceRunIntent.allowed(()->valid),"valid prior active intent");
    req(!ServiceRunIntent.allowed(()->valid.withEnabled(false)),"explicit stop");
    req(!ServiceRunIntent.allowed(MqttSettings::defaults),"missing configuration defaults off");
    req(!ServiceRunIntent.allowed(()->null),"unknown configuration");
    req(!ServiceRunIntent.allowed(()->new MqttSettings(true,"invalid","",false,15)),
        "enabled but invalid settings");
    req(!ServiceRunIntent.allowed(()->{throw new java.io.IOException("synthetic");}),
        "unreadable configuration");
    MqttSettings changed=new MqttSettings(true,"tcp://other.invalid:1883","",false,15);
    MqttSettings[] current={valid};
    int[] probes={0};
    java.util.function.BooleanSupplier guard=ServiceRunIntent.captureGuard(valid,()->{
      probes[0]++;
      return true;
    },()->current[0]);
    req(guard.getAsBoolean() && probes[0]==1,"unchanged capture can publish");
    current[0]=changed;
    req(!guard.getAsBoolean() && probes[0]==1,"changed broker revokes before next native probe");
    current[0]=valid;
    req(!guard.getAsBoolean(),"restoring original broker cannot revive old capture");

    java.util.function.BooleanSupplier midProbe=ServiceRunIntent.captureGuard(valid,()->{
      current[0]=changed;
      return true;
    },()->current[0]);
    req(!midProbe.getAsBoolean(),"settings changed during native identity probe revoke publication");
    current[0]=valid;
    req(!midProbe.getAsBoolean(),"capture remains revoked after mid-probe change");

    java.util.function.BooleanSupplier unreadable=ServiceRunIntent.captureGuard(valid,()->true,
        ()->{throw new java.io.IOException("synthetic");});
    req(!unreadable.getAsBoolean(),"unreadable routing configuration revokes capture");

    java.util.function.BooleanSupplier stop=ServiceRunIntent.captureGuard(valid,()->false,()->valid);
    req(!stop.getAsBoolean(),"SCM/session guard remains authoritative");

    MqttSettings alternateScope=new MqttSettings(true,"tcp://example.invalid:1883","",true,15);
    req(!ServiceRunIntent.captureGuard(valid,()->true,()->alternateScope).getAsBoolean(),
        "scope change revokes capture as well as broker change");
    System.out.println("ServiceRunIntent: intent and capture-routing guard assertions passed");
  }
}

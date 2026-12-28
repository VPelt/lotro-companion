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
    System.out.println("ServiceRunIntent: six assertions passed");
  }
}

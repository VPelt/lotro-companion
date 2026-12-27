package delta.games.lotro.integration.mqtt;

import java.util.Arrays;
import java.util.Map;

/** Synthetic credentials and a denied pre-connect guard; no real environment or network. */
public final class BackgroundCredentialSelfTest {
  public static void main(String[] args) throws Exception {
    MqttSettings settings=new MqttSettings(true,"tcp://127.0.0.1:1","fixture-user",false,15);
    MqttSettings anonymous=new MqttSettings(true,"tcp://127.0.0.1:1","",false,15);
    char[] gui={'g','u','i'};
    MqttSessionCredentials.remember(settings,gui);
    try {
      check(MqttSessionCredentials.hasSession(settings),"GUI session was not set");
      check(MqttSessionCredentials.resolveBackground(settings,()->null).length==0,
          "background fell back to GUI secret");
      char[] worker=MqttSessionCredentials.resolveBackground(settings,()->"fixture-env");
      try { check(Arrays.equals(worker,"fixture-env".toCharArray()),"wrong environment source"); }
      finally { Arrays.fill(worker,'\0'); }
      char[] changed=MqttSessionCredentials.resolveBackground(settings,()->"changed");
      try { check(Arrays.equals(changed,"changed".toCharArray()),"environment was cached"); }
      finally { Arrays.fill(changed,'\0'); }
      check(MqttSessionCredentials.resolveBackground(anonymous,()->{
        throw new AssertionError("anonymous connection read password");
      }).length==0,"anonymous password must be empty");
      // This guard is false before connect: no broker or real credential is used.
      try {
        MqttTransport.send(anonymous,new char[0],Map.of("fixture",new byte[]{1}),()->false,
            ignored->{throw new AssertionError("unexpected send");});
        throw new AssertionError("revoked guard accepted");
      } catch(IllegalStateException expected) {
        check("Synchronization stopped or changed".equals(expected.getMessage()),"wrong guard error");
      }
      System.out.println("6 background credential/guard scenarios passed");
    } finally { Arrays.fill(gui,'\0'); MqttSessionCredentials.forget(); }
  }

  private static void check(boolean value,String reason) {
    if(!value) throw new AssertionError(reason);
  }
}

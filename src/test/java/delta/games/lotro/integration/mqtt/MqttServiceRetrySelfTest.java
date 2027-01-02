package delta.games.lotro.integration.mqtt;

import javax.net.ssl.SSLException;
import org.eclipse.paho.client.mqttv3.MqttException;

public final class MqttServiceRetrySelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  public static void main(String[] args) throws Exception {
    req(MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_BROKER_UNAVAILABLE)),"unavailable broker");
    req(MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_CLIENT_TIMEOUT)),"timeout");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_FAILED_AUTHENTICATION)),"authentication rejection");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_SERVER_CONNECT_ERROR,new SSLException("synthetic"))),"TLS failure");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_INVALID_PROTOCOL_VERSION)),"invalid protocol");
    java.lang.reflect.Constructor<?> ack=Class.forName(
        "delta.games.lotro.integration.mqtt.MqttTransport$UnconfirmedWriteException")
        .getDeclaredConstructor(String.class);
    ack.setAccessible(true);
    Throwable noAck=(Throwable)ack.newInstance(new Object[]{null});
    Throwable notReady=(Throwable)ack.newInstance("not_ready");
    Throwable offline=new java.net.ConnectException("synthetic");
    req(MqttTransport.retryablePublicationFailure(noAck)&&MqttTransport.applicationConfirmationFailure(noAck),"missing ACK: retry this set, continue others");
    req(MqttTransport.retryablePublicationFailure(notReady)&&MqttTransport.applicationConfirmationFailure(notReady),"writer not ready: retry this set, continue others");
    req(MqttTransport.retryablePublicationFailure(offline)&&!MqttTransport.applicationConfirmationFailure(offline),"broker failure: stop remaining connections");
    req(!MqttTransport.applicationConfirmationFailure(new IllegalArgumentException()),"permanent invalid data");
    System.out.println("MqttServiceRetry: nine retry-classification assertions passed");
  }
}

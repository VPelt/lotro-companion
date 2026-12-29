package delta.games.lotro.integration.mqtt;

import javax.net.ssl.SSLException;
import org.eclipse.paho.client.mqttv3.MqttException;

public final class MqttServiceRetrySelfTest {
  private static void req(boolean value,String what) {
    if(!value) throw new AssertionError(what);
  }
  public static void main(String[] args) {
    req(MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_BROKER_UNAVAILABLE)),"unavailable broker");
    req(MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_CLIENT_TIMEOUT)),"timeout");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_FAILED_AUTHENTICATION)),"authentication rejection");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_SERVER_CONNECT_ERROR,new SSLException("synthetic"))),"TLS failure");
    req(!MqttTransport.retryableConnectFailure(new MqttException(MqttException.REASON_CODE_INVALID_PROTOCOL_VERSION)),"invalid protocol");
    System.out.println("MqttServiceRetry: five retry-classification assertions passed");
  }
}

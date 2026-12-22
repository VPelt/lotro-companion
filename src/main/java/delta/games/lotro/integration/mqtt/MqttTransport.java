package delta.games.lotro.integration.mqtt;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
import javax.net.ssl.SSLException;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

/** One short-lived MQTT connection; tests use this exact transport without publishing. */
final class MqttTransport {
  private MqttTransport() {}

  static void test(MqttSettings settings,char[] password) throws Exception {
    send(settings,password,Collections.<String,byte[]>emptyMap(),n->{});
  }

  static void send(MqttSettings settings,char[] password,Map<String,byte[]> messages,IntConsumer progress) throws Exception {
    settings.validateConnection();
    if(!settings.username.isEmpty()&&password.length==0)
      throw new MissingPasswordException();
    MqttConnectOptions options=new MqttConnectOptions();
    options.setCleanSession(true);
    options.setConnectionTimeout(5);
    options.setKeepAliveInterval(20);
    options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
    options.setHttpsHostnameVerificationEnabled(true);
    if(!settings.username.isEmpty()) {
      options.setUserName(settings.username);
      options.setPassword(password);
    }
    MqttClient client=null;
    try {
      client=new MqttClient(settings.broker,"lotro-"+UUID.randomUUID().toString().substring(0,12),new MemoryPersistence());
      client.setTimeToWait(10000);
      client.connect(options);
      int sent=0;
      for(Map.Entry<String,byte[]> message:messages.entrySet()) {
        client.publish(message.getKey(),message.getValue(),1,true);
        progress.accept(++sent);
      }
    } finally {
      try {
        if(client!=null) {
          try { if(client.isConnected()) client.disconnect(); }
          finally { client.close(); }
        }
      } finally {
        if(!settings.username.isEmpty()&&options.getPassword()!=null) Arrays.fill(options.getPassword(),'\0');
      }
    }
  }

  /** Human-readable diagnostics without exception messages, broker URLs or credentials. */
  static String describe(Throwable error) {
    for(Throwable cause=error;cause!=null;cause=cause.getCause()) {
      if(cause instanceof IllegalArgumentException) return "Invalid MQTT settings. Review the broker connection and synchronization settings.";
      if(cause instanceof MissingPasswordException) return "Enter a password or set LOTRO_MQTT_PASSWORD.";
      if(cause instanceof SSLException) return "TLS verification failed. Check the broker certificate and host name.";
      if(cause instanceof java.net.UnknownHostException) return "Broker host could not be resolved.";
      if(cause instanceof java.net.ConnectException) return "Broker is unreachable. Check address and port.";
      if(cause instanceof MqttException) {
        int code=((MqttException)cause).getReasonCode();
        if(code==4||code==5) return "Broker rejected authentication or access.";
      }
      if(cause.getCause()==cause) break;
    }
    return "MQTT connection or operation failed. Check broker and network.";
  }

  private static final class MissingPasswordException extends Exception {
    private static final long serialVersionUID=1L;
  }
}


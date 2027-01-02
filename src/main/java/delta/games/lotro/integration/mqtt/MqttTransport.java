package delta.games.lotro.integration.mqtt;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.nio.charset.StandardCharsets;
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
    send(settings,password,messages,()->true,progress);
  }

  /** Keep original legacy topic, payload, QoS and retain semantics; stop before each send. */
  static void send(MqttSettings settings,char[] password,Map<String,byte[]> messages,
      BooleanSupplier stillCurrent,IntConsumer progress) throws Exception {
    send(settings,password,messages,stillCurrent,progress,false);
  }

  static void send(MqttSettings settings,char[] password,Map<String,byte[]> messages,
      BooleanSupplier stillCurrent,IntConsumer progress,boolean background) throws Exception {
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
      if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
      connect(client,options,stillCurrent,background);
      int sent=0;
      for(Map.Entry<String,byte[]> message:messages.entrySet()) {
        if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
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

  /** True business acceptance, not MQTT PUBACK. Only non-retained observations. */
  static void sendCanonical(MqttSettings settings,char[] password,List<CanonicalObservation> messages,
      BooleanSupplier stillCurrent,java.util.function.BiConsumer<Integer,String> progress) throws Exception {
    sendCanonical(settings,password,messages,stillCurrent,progress,false);
  }

  static void sendCanonical(MqttSettings settings,char[] password,List<CanonicalObservation> messages,
      BooleanSupplier stillCurrent,java.util.function.BiConsumer<Integer,String> progress,
      boolean background) throws Exception {
    List<CanonicalTransmission> logical=new java.util.ArrayList<>(messages.size());
    for(CanonicalObservation observation:messages) logical.add(CanonicalTransmission.single(observation));
    sendCanonicalTransmissions(settings,password,logical,stillCurrent,progress,background);
  }

  /** A logical observation uses one ACK, including multipart inventory. */
  static void sendCanonicalTransmissions(MqttSettings settings,char[] password,List<CanonicalTransmission> messages,
      BooleanSupplier stillCurrent,java.util.function.BiConsumer<Integer,String> progress) throws Exception {
    sendCanonicalTransmissions(settings,password,messages,stillCurrent,progress,false);
  }

  static void sendCanonicalTransmissions(MqttSettings settings,char[] password,List<CanonicalTransmission> messages,
      BooleanSupplier stillCurrent,java.util.function.BiConsumer<Integer,String> progress,boolean background) throws Exception {
    settings.validateSync();
    if(!settings.exportProfile.equals("canonical")) throw new IllegalArgumentException("Wrong profile");
    if(!settings.username.isEmpty()&&password.length==0) throw new MissingPasswordException();
    MqttConnectOptions options=new MqttConnectOptions();
    options.setCleanSession(true);
    options.setConnectionTimeout(5);
    options.setKeepAliveInterval(20);
    options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
    options.setHttpsHostnameVerificationEnabled(true);
    if(!settings.username.isEmpty()) { options.setUserName(settings.username); options.setPassword(password); }
    MqttClient client=null;
    try {
      client=new MqttClient(settings.broker,"lotro-"+UUID.randomUUID().toString().substring(0,12),new MemoryPersistence());
      client.setTimeToWait(10000);
      connect(client,options,stillCurrent,background);
      int confirmed=0;
      for(CanonicalTransmission message:messages) {
        if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
        String ackTopic="lotro/acks/"+message.id;
        LinkedBlockingQueue<byte[]> acknowledgements=new LinkedBlockingQueue<>(4);
        client.subscribe(ackTopic,1,(topic,ack)->{
          if(!ack.isRetained()&&ack.getPayload().length<=1024) acknowledgements.offer(ack.getPayload());
        });
        try {
          String disposition=null;
          for(int attempt=0;attempt<2&&disposition==null;attempt++) {
            if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
            message.publish(stillCurrent,client::publish);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
            while(disposition==null&&System.nanoTime()<deadline) {
              byte[] payload=acknowledgements.poll(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
              if(payload==null) break;
              disposition=validAck(message.id,payload);
            }
          }
          if(disposition==null||"not_ready".equals(disposition))
            throw new UnconfirmedWriteException(disposition);
          progress.accept(confirmed++,disposition);
        } finally { client.unsubscribe(ackTopic); }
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

  /** Background-only short retry of INITIAL connect, before any application
   * message. Canonical transport already retries each exact unconfirmed message.
   * Do not replay an entire partially published snapshot.
   */
  private static void connect(MqttClient client,MqttConnectOptions options,BooleanSupplier stillCurrent,
      boolean background) throws Exception {
    if(background&&!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
    try {
      client.connect(options);
    } catch(MqttException failure) {
      if(!background || !retryableConnectFailure(failure) || !stillCurrent.getAsBoolean()) throw failure;
      try { Thread.sleep(3000); }
      catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); throw interrupted; }
      if(!stillCurrent.getAsBoolean()) throw new IllegalStateException("Synchronization stopped or changed");
      client.connect(options);
    }
  }

  static boolean retryableConnectFailure(MqttException failure) {
    for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
      if(cause instanceof SSLException) return false;
      if(cause instanceof MqttException) {
        int code=((MqttException)cause).getReasonCode();
        if(code==MqttException.REASON_CODE_FAILED_AUTHENTICATION || code==MqttException.REASON_CODE_NOT_AUTHORIZED ||
            code==MqttException.REASON_CODE_SSL_CONFIG_ERROR) return false;
      }
      if(cause.getCause()==cause) break;
    }
    int code=failure.getReasonCode();
    return code==MqttException.REASON_CODE_BROKER_UNAVAILABLE ||
        code==MqttException.REASON_CODE_CLIENT_TIMEOUT ||
        code==MqttException.REASON_CODE_SERVER_CONNECT_ERROR;
  }

  /** A missing application acknowledgement is not proof that the broker is offline. */
  static boolean applicationConfirmationFailure(Throwable failure) {
    for(Throwable e=failure;e!=null;e=e.getCause()) {
      if(e instanceof UnconfirmedWriteException)return true;
      if(e.getCause()==e)break;
    }
    return false;
  }

  /** Only transient transport/confirmation failure triggers additional short queue retries. */
  static boolean retryablePublicationFailure(Throwable failure) {
    boolean transientFailure=false;
    for(Throwable e=failure;e!=null;e=e.getCause()) {
      if(e instanceof SSLException || e instanceof MissingPasswordException || e instanceof IllegalArgumentException)return false;
      if(e instanceof UnconfirmedWriteException) {
        String disposition=((UnconfirmedWriteException)e).disposition;
        return disposition==null||"not_ready".equals(disposition);
      }
      if(e instanceof MqttException) {
        int code=((MqttException)e).getReasonCode();
        if(code==MqttException.REASON_CODE_FAILED_AUTHENTICATION||code==MqttException.REASON_CODE_NOT_AUTHORIZED||
            code==MqttException.REASON_CODE_SSL_CONFIG_ERROR||code==MqttException.REASON_CODE_INVALID_PROTOCOL_VERSION)return false;
        transientFailure=true;
      }
      if(e instanceof java.net.ConnectException||e instanceof java.net.UnknownHostException||e instanceof java.net.SocketTimeoutException)transientFailure=true;
      if(e.getCause()==e)break;
    }
    return transientFailure;
  }

  // Strictly parse the small B3 ACK shape without accepting unknown or duplicate keys.
  static String validAck(String expected,byte[] payload) {
    String value=new String(payload,StandardCharsets.UTF_8).trim();
    if(!value.startsWith("{")||!value.endsWith("}")) return null;
    Map<String,String> values=new HashMap<>();
    Pattern field=Pattern.compile("\\s*\"(messageId|status|wireRevision|revision)\"\\s*:\\s*(\"[A-Za-z0-9._:-]+\"|[0-9]+)\\s*");
    for(String part:value.substring(1,value.length()-1).split(",",-1)) {
      Matcher m=field.matcher(part);
      if(!m.matches()||values.put(m.group(1),m.group(2))!=null) return null;
    }
    if(values.size()!=4||!"1".equals(values.get("wireRevision"))||
        !("\""+expected+"\"").equals(values.get("messageId"))||
        !values.get("revision").matches("0|[1-9][0-9]{0,18}")) return null;
    String status=values.get("status");
    if(!status.matches("\"(accepted|unchanged|conflict|rejected|not_ready|expired)\"")) return null;
    return status.substring(1,status.length()-1);
  }

  private static final class UnconfirmedWriteException extends Exception {
    private static final long serialVersionUID=1L;
    final String disposition;
    UnconfirmedWriteException(String disposition) { this.disposition=disposition; }
  }

  /** Human-readable diagnostics without exception messages, broker URLs or credentials. */
  static String describe(Throwable error) {
    for(Throwable cause=error;cause!=null;cause=cause.getCause()) {
      if(cause instanceof IllegalArgumentException) return "Invalid MQTT settings. Review the broker connection and synchronization settings.";
      if(cause instanceof UnconfirmedWriteException) {
        String disposition=((UnconfirmedWriteException)cause).disposition;
        return disposition==null?"No application confirmation received; canonical write is unconfirmed.":
            "Canonical writer returned "+disposition+"; no successful write reported.";
      }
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


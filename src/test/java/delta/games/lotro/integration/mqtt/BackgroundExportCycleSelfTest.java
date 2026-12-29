package delta.games.lotro.integration.mqtt;

import java.util.*;
import static delta.games.lotro.integration.mqtt.BackgroundExportCycle.*;

public final class BackgroundExportCycleSelfTest {
  private static final Session A=new Session("World","A","loginA");
  private static final Session B=new Session("World","B","loginB");
  private static final Session A_NEW=new Session("World","A","loginA2");
  private static class Fixture implements Source,Publisher,Delay {
    Session session=A, capturedOverride=null, captureSwitch=null, delaySwitch=null;
    boolean enabled=true, stopOnDelay=false, noAfterDelay=false, emptyCapture=false;
    int captures=0,sends=0,waits=0,checks=0,stopOnCheck=0,publishCalls=0;
    List<Session> exported=new ArrayList<>();
    List<PublishResult> results=new ArrayList<>(Arrays.asList(PublishResult.CONFIRMED));
    public Optional<Session> current() {
      if(++checks==stopOnCheck) enabled=false;
      return Optional.ofNullable(session);
    }
    public Optional<Capture> capture(Session expected) {
      captures++;
      if(captureSwitch!=null) session=captureSwitch;
      return emptyCapture?Optional.empty():Optional.of(new Capture(capturedOverride!=null?capturedOverride:expected,new Object()));
    }
    public PublishResult publish(Capture c,java.util.function.BooleanSupplier allowed) {
      publishCalls++;
      if(!allowed.getAsBoolean()) return PublishResult.REJECTED;
      sends++; exported.add(c.session());
      return results.size()>1?results.remove(0):results.get(0);
    }
    public void await(long ignored) { waits++; if(stopOnDelay) enabled=false; if(noAfterDelay)session=null; else if(delaySwitch!=null)session=delaySwitch; }
    Outcome run() { return new BackgroundExportCycle(this,this,()->enabled,this,1000,2000).run(); }
  }
  private static void req(boolean x,String msg){if(!x)throw new AssertionError(msg);}
  private static void outcome(Fixture f,Outcome want,int sends){req(f.run()==want,"outcome "+want);req(f.sends==sends,"sends "+sends);}
  public static void main(String[] args) {
    Fixture f=new Fixture(); outcome(f,Outcome.PUBLISHED,1);
    req(A.equals(new Session("World","A","loginA")),"same independently constructed session");
    req(A.hashCode()==new Session("World","A","loginA").hashCode(),"equal session hash");
    req(!A.equals(A_NEW),"same character new login is distinct");
    try {new Session("World","\u2003","login");throw new AssertionError("blank accepted");}
    catch(IllegalArgumentException accepted){}
    f.session=B;outcome(f,Outcome.PUBLISHED,2);req(f.exported.equals(Arrays.asList(A,B)),"independent sessions");
    f=new Fixture();f.session=null;outcome(f,Outcome.NO_SESSION,0);req(f.captures==0,"no logged-in char");
    f=new Fixture();f.enabled=false;outcome(f,Outcome.STOPPED,0);req(f.captures==0,"stop");
    f=new Fixture();f.captureSwitch=B;outcome(f,Outcome.CHANGED_SESSION,0);
    f=new Fixture();f.capturedOverride=B;outcome(f,Outcome.CHANGED_SESSION,0);
    f=new Fixture();f.emptyCapture=true;outcome(f,Outcome.IMPORT_FAILED,0);
    f=new Fixture();f.results=new ArrayList<>(Arrays.asList(PublishResult.RETRYABLE,PublishResult.CONFIRMED));outcome(f,Outcome.PUBLISHED,2);req(f.captures==1&&f.waits==1,"same capture only within session");
    f=new Fixture();f.results=Arrays.asList(PublishResult.RETRYABLE);outcome(f,Outcome.MQTT_FAILED,3);req(f.waits==2,"bounded retry");
    f=new Fixture();f.results=Arrays.asList(PublishResult.REJECTED);outcome(f,Outcome.MQTT_FAILED,1);req(f.waits==0,"no retry rejection");
    f=new Fixture();f.results=Arrays.asList(PublishResult.RETRYABLE);f.delaySwitch=B;outcome(f,Outcome.CHANGED_SESSION,1);
    f=new Fixture();f.results=Arrays.asList(PublishResult.RETRYABLE);f.delaySwitch=A_NEW;outcome(f,Outcome.CHANGED_SESSION,1);
    f=new Fixture();f.results=Arrays.asList(PublishResult.RETRYABLE);f.noAfterDelay=true;outcome(f,Outcome.CHANGED_SESSION,1);
    f=new Fixture();f.results=Arrays.asList(PublishResult.RETRYABLE);f.stopOnDelay=true;outcome(f,Outcome.STOPPED,1);
    f=new Fixture();f.stopOnCheck=1;outcome(f,Outcome.STOPPED,0);req(f.captures==0,"stop during initial discovery skips capture");
    f=new Fixture();f.stopOnCheck=2;outcome(f,Outcome.STOPPED,0);req(f.publishCalls==0,"stop during post-capture validation skips publisher");
    f=new Fixture();f.stopOnCheck=3;outcome(f,Outcome.STOPPED,0);req(f.publishCalls==0,"stop during pre-publish validation skips publisher");
    f=new Fixture();f.stopOnCheck=4;outcome(f,Outcome.STOPPED,0);req(f.publishCalls==1,"stop during publication guard prevents send");
    try {new BackgroundExportCycle(f,f,()->true,f,20000,20000);throw new AssertionError("excess retry accepted");}
    catch(IllegalArgumentException accepted){}
    System.out.println("BackgroundExportCycle: 19 scenarios passed");
  }
}

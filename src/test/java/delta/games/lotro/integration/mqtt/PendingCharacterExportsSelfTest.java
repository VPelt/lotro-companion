package delta.games.lotro.integration.mqtt;

import java.nio.file.*;
import java.io.DataOutputStream;
import java.util.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public final class PendingCharacterExportsSelfTest {
  private static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
  private static PendingCharacterExports.Batch batch(String character,String route,long t,int marker){
    return new PendingCharacterExports.Batch("Testworld",character,route,t,t+100,
        Collections.singletonList(new PendingCharacterExports.FileSnapshot("quests",t+50,new byte[]{(byte)marker})));
  }
  private static void retryCadence(){
    AtomicLong now=new AtomicLong();List<Long> captures=new ArrayList<>(),uploads=new ArrayList<>();
    final SingleProcessServiceLoop[] host=new SingleProcessServiceLoop[1];
    SingleProcessServiceLoop.Cycle cycle=new SingleProcessServiceLoop.Cycle(){
      boolean retry=true;
      public BackgroundExportCycle.Outcome run(BooleanSupplier active){
        captures.add(now.get());
        if(captures.size()==2){host[0].requestStop();return BackgroundExportCycle.Outcome.STOPPED;}
        return BackgroundExportCycle.Outcome.MQTT_FAILED;
      }
      public boolean pendingRetryNeeded(){return retry;}
      public BackgroundExportCycle.Outcome retryPending(BooleanSupplier active){
        check(active.getAsBoolean(),"active upload guard");uploads.add(now.get());
        if(uploads.size()==2){retry=false;return BackgroundExportCycle.Outcome.PUBLISHED;}
        return BackgroundExportCycle.Outcome.MQTT_FAILED;
      }
    };
    host[0]=new SingleProcessServiceLoop(cycle,now::get,(monitor,millis)->now.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis)));
    host[0].run();
    check(captures.equals(Arrays.asList(0L,TimeUnit.MINUTES.toNanos(15))),"capture remains quarter-hour");
    check(uploads.equals(Arrays.asList(TimeUnit.MINUTES.toNanos(1),TimeUnit.MINUTES.toNanos(2))),"pending uploads retry separately");
  }

  private static void delayedEvidence() throws Exception{
    Properties p=new Properties();p.setProperty("producer","synthetic");p.setProperty("alias.world|one","character-one");
    CanonicalProfile profile=CanonicalProfile.fromProperties(p);
    Instant start=Instant.parse("2026-03-01T10:00:00Z"),written=start.plusSeconds(12),captured=written.plusSeconds(1),sent=captured.plusSeconds(172800);
    byte[] xml="<virtues><virtueStatus identifier='1' name='Example' xp='0' tier='0'/></virtues>".getBytes(StandardCharsets.UTF_8);
    CanonicalObservation old=CanonicalObservation.convert(profile,"virtues",xml,"One","World",start,written,captured,ZoneId.of("Europe/Amsterdam")).messages.get(0);
    CanonicalObservation queued=CanonicalObservation.convert(profile,"virtues",xml,"One","World",start,written,captured,sent,ZoneId.of("Europe/Amsterdam")).messages.get(0);
    String body=new String(queued.payload,StandardCharsets.UTF_8);
    check(body.contains("\"sentAt\":\""+sent+"\"")&&body.contains("\"importedAt\":\""+captured+"\"")&&body.contains("\"observationDate\":\"2026-03-01\""),"old source times, new transport instant");
    check(!old.id.equals(queued.id)&&old.topic.equals(queued.topic),"new transport identity, fixed destination");
  }

  private static void writeDamagedMetadata(Path path,PendingCharacterExports.Batch saved,
      String zone,long captureSeconds) throws Exception {
    // Structurally correct binary record with a corrupt temporal field.
    try(DataOutputStream out=new DataOutputStream(Files.newOutputStream(path))){
      out.writeInt(0x4c504531);
      out.writeUTF(saved.world);out.writeUTF(saved.character);out.writeUTF(saved.route);
      out.writeUTF(saved.id);out.writeUTF(zone);out.writeLong(saved.startedAt);
      out.writeLong(captureSeconds);out.writeInt(saved.capturedAt.getNano());out.writeInt(saved.snapshots.size());
      for(PendingCharacterExports.FileSnapshot f:saved.snapshots.values()){
        byte[] xml=f.bytes();out.writeUTF(f.group);out.writeLong(f.modifiedAt.getEpochSecond());out.writeInt(f.modifiedAt.getNano());
        out.writeInt(xml.length);out.write(xml);out.writeUTF(CompanionSnapshot.hash(xml));
      }
    }
  }

  public static void main(String[] args) throws Exception {
    retryCadence();delayedEvidence();
    Path dir=Files.createTempDirectory("lotro-pending-fixture-");
    try {
      MqttSettings settings=new MqttSettings(true,"tcp://localhost:1883","",true,15);
      String route=PendingCharacterExports.route(settings);
      PendingCharacterExports spool=new PendingCharacterExports(dir);
      PendingCharacterExports.Batch a=batch("TestA",route,1000,1),b=batch("TestB",route,2000,2),a2=batch("TestA",route,3000,3);
      check(spool.save(a,()->true)&&spool.save(b,()->true)&&spool.save(a2,()->true),"store latest for two characters");
      spool=new PendingCharacterExports(dir);
      List<PendingCharacterExports.Batch> pending=spool.list(settings);
      check(pending.size()==2&&pending.get(0).id.equals(b.id)&&pending.get(1).id.equals(a2.id),"restart durable and independent");
      check(pending.get(1).snapshots.get("quests").bytes()[0]==3&&pending.get(1).startedAt==3000&&pending.get(1).zone.equals(a2.zone),"latest exact bytes and capture time");
      check(!spool.confirmed(a),"old acknowledgment cannot delete new set");
      check(!spool.save(a,()->true),"older capture cannot overtake latest");
      check(!spool.save(batch("TestA",route,4000,4),()->false),"stopped or changed capture not persisted");
      MqttSettings sameRoute=new MqttSettings(true,"tcp://localhost:1883","",true,30);
      MqttSettings changed=new MqttSettings(true,"ssl://test.invalid:8883","",true,15);
      check(spool.list(sameRoute).size()==2&&spool.list(changed).isEmpty(),"route binding independent of interval");
      check(spool.confirmed(b)&&spool.list(settings).size()==1,"only exact confirmed set removed");
      // A damaged queue file on one character must not stop another authenticated set.
      check(spool.save(b,()->true),"another export");
      String key=CompanionSnapshot.hash(CanonicalProfile.aliasKey("Testworld","TestA").getBytes(java.nio.charset.StandardCharsets.UTF_8));
      Files.write(dir.resolve(key+".pending"),new byte[]{0});
      check(spool.list(settings).size()==1,"corrupt entry does not block other characters");
      check(spool.save(batch("TestA",route,4000,4),()->true)&&spool.list(settings).size()==2,"fresh capture replaces damaged same-character entry");
      Path damaged=dir.resolve(key+".pending");
      PendingCharacterExports.Batch a3=batch("TestA",route,5000,5);
      check(spool.save(a3,()->true),"store zone test batch");
      writeDamagedMetadata(damaged,a3,"Not/A-Real-Time-Zone",a3.capturedAt.getEpochSecond());
      check(spool.list(settings).size()==1&&spool.list(settings).get(0).id.equals(b.id),"invalid stored zone must not block other characters");
      PendingCharacterExports.Batch a4=batch("TestA",route,6000,6);
      check(spool.save(a4,()->true),"fresh capture replaces invalid zone");
      writeDamagedMetadata(damaged,a4,a4.zone,Long.MAX_VALUE);
      check(spool.list(settings).size()==1&&spool.list(settings).get(0).id.equals(b.id),"invalid stored epoch must not block other characters");
      check(spool.save(batch("TestA",route,7000,7),()->true)&&spool.list(settings).size()==2,"fresh capture replaces invalid epoch");
      // Simulate corruption AFTER the service has listed the pending sets,
      // but before cleanup of its already-confirmed upload.
      List<PendingCharacterExports.Batch> inFlight=spool.list(settings);
      PendingCharacterExports.Batch currentA=inFlight.stream().filter(x->x.character.equals("TestA")).findFirst().get();
      PendingCharacterExports.Batch currentB=inFlight.stream().filter(x->x.character.equals("TestB")).findFirst().get();
      Files.write(damaged,new byte[]{0});
      check(!spool.confirmed(currentA)&&Files.exists(damaged),"failed ACK cleanup preserves the damaged entry");
      check(spool.confirmed(currentB),"other confirmed character can still be cleared");
      check(spool.save(batch("TestA",route,8000,8),()->true)&&spool.list(settings).size()==1,"fresh capture repairs failed cleanup entry");
      System.out.println("Pending export: latest-only, independent characters, restart durable, route bound, exact ACK cleanup, corrupted entry isolation");
    }finally{
      try(java.util.stream.Stream<Path> paths=Files.walk(dir)){
        for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);
      }
    }
  }
}

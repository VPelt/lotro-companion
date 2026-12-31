package delta.games.lotro.integration.mqtt;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.time.ZoneId;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/** One restart-durable latest actual export per world/character.
 * Internal queue only; original Companion files and formats are not modified.
 * No broker credentials, no network calls, no scheduler. */
final class PendingCharacterExports {
  private static final Logger LOG=Logger.getLogger(PendingCharacterExports.class.getName());
  private static final int MAGIC=0x4c504531; // LPE1
  private static final long MAX_BYTES=32L*1024*1024;
  private static final int MAX_GROUPS=CompanionSnapshot.GROUPS.length+CompanionSnapshot.EXTRA_GROUPS.length;
  private final Path directory;

  static final class FileSnapshot {
    final String group; final Instant modifiedAt; private final byte[] xml;
    FileSnapshot(String group,long modifiedMillis,byte[] xml) {this(group,Instant.ofEpochMilli(modifiedMillis),xml);}
    FileSnapshot(String group,Instant modifiedAt,byte[] xml) {
      if(!validGroup(group)||modifiedAt==null||modifiedAt.isBefore(Instant.EPOCH)||xml==null||xml.length<1||xml.length>CompanionSnapshot.MAX_XML_BYTES)
        throw new IllegalArgumentException("Invalid snapshot");
      this.group=group;this.modifiedAt=modifiedAt;this.xml=xml.clone();
    }
    byte[] bytes(){return xml.clone();}
  }
  static final class Batch {
    final String world,character,route,id,zone; final long startedAt; final Instant capturedAt;
    final Map<String,FileSnapshot> snapshots;
    Batch(String world,String character,String route,long startedAt,long capturedAt,Collection<FileSnapshot> snapshots) {
      this(world,character,route,startedAt,Instant.ofEpochMilli(capturedAt),snapshots);
    }
    Batch(String world,String character,String route,long startedAt,Instant capturedAt,Collection<FileSnapshot> snapshots) {
      this(world,character,route,UUID.randomUUID().toString(),ZoneId.systemDefault().getId(),startedAt,capturedAt,snapshots);
    }
    private Batch(String world,String character,String route,String id,String zone,long startedAt,Instant capturedAt,Collection<FileSnapshot> snapshots) {
      if(!MqttSettings.validIdentity(character,world)||world.length()>128||character.length()>128||
          world.matches(".*[\\p{Cntrl}].*")||route==null||!route.matches("[0-9a-f]{64}")||
          id==null||!id.matches("[0-9a-f-]{36}")||startedAt<0||capturedAt==null||capturedAt.isBefore(Instant.ofEpochMilli(startedAt))||
          snapshots==null||snapshots.isEmpty()||snapshots.size()>MAX_GROUPS)
        throw new IllegalArgumentException("Invalid pending export");
      this.world=world;this.character=character;this.route=route;this.id=id;this.zone=ZoneId.of(zone).getId();
      this.startedAt=startedAt;this.capturedAt=capturedAt;
      Map<String,FileSnapshot> byGroup=new LinkedHashMap<>();
      for(FileSnapshot file:snapshots) {
        if(file==null||file.modifiedAt.isBefore(Instant.ofEpochMilli(startedAt))||file.modifiedAt.isAfter(capturedAt)||
            byGroup.put(file.group,file)!=null) throw new IllegalArgumentException("Invalid capture interval or duplicate group");
      }
      this.snapshots=Collections.unmodifiableMap(byGroup);
    }
  }

  PendingCharacterExports(Path directory) {this.directory=directory.toAbsolutePath().normalize();}
  static PendingCharacterExports inUserProfile(){
    return new PendingCharacterExports(MqttSettings.settingsFile().resolveSibling("pending-exports"));
  }
  private static boolean validGroup(String group){
    return Arrays.asList(CompanionSnapshot.GROUPS).contains(group)||Arrays.asList(CompanionSnapshot.EXTRA_GROUPS).contains(group);
  }
  private Path path(String world,String character) throws Exception{
    if(!MqttSettings.validIdentity(character,world))throw new IllegalArgumentException("Invalid identity");
    return directory.resolve(CompanionSnapshot.hash(CanonicalProfile.aliasKey(world,character).getBytes(java.nio.charset.StandardCharsets.UTF_8))+".pending");
  }
  private void prepare() throws IOException{
    Files.createDirectories(directory);
    if(Files.isSymbolicLink(directory)||!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))
      throw new IOException("Invalid pending-export directory");
  }
  private static void writeMap(DataOutputStream out,Map<String,String> values) throws IOException{
    out.writeInt(values.size());
    for(Map.Entry<String,String> e:new TreeMap<>(values).entrySet()){out.writeUTF(e.getKey());out.writeUTF(e.getValue());}
  }
  private static void writeSet(DataOutputStream out,Set<String> values) throws IOException{
    out.writeInt(values.size());for(String s:new TreeSet<>(values))out.writeUTF(s);
  }

  /** Route/identity binding, not a credential. Schedule changes need not strand queued data. */
  static String route(MqttSettings settings) throws Exception {
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
    try(DataOutputStream out=new DataOutputStream(bytes)){
      out.writeUTF(settings.broker);out.writeUTF(settings.username);out.writeUTF(settings.exportProfile);
      out.writeBoolean(settings.extended);
      CanonicalProfile p=settings.canonical;out.writeBoolean(p!=null);
      if(p!=null){
        out.writeUTF(p.producer);out.writeBoolean(p.intervalPrecision);out.writeInt(p.objectiveEvidencePageBytes);
        writeSet(out,p.intervalEvidenceGroups);writeSet(out,p.objectiveEvidenceGroups);
        writeMap(out,p.aliases);writeMap(out,p.tiers);writeMap(out,p.ranks);writeMap(out,p.guilds);writeMap(out,p.wallets);
      }
    }
    return CompanionSnapshot.hash(bytes.toByteArray());
  }

  /** Atomic replace only after a fully captured, still-valid set has been durably written. */
  synchronized boolean save(Batch batch,BooleanSupplier stillCurrent) throws Exception {
    Objects.requireNonNull(batch);Objects.requireNonNull(stillCurrent);
    if(!stillCurrent.getAsBoolean())return false;
    prepare();Path destination=path(batch.world,batch.character);
    if(Files.exists(destination,LinkOption.NOFOLLOW_LINKS)){
      if(!Files.isRegularFile(destination,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid pending destination");
      try {
        Batch previous=read(destination);
        if(previous.startedAt>batch.startedAt||previous.capturedAt.isAfter(batch.capturedAt))return false;
      } catch(IOException | IllegalArgumentException corrupt) {
        // This exact character's newer authentic capture may replace a damaged local queue entry.
        LOG.warning("New capture replaces an unreadable pending export");
      }
    }
    Path temp=Files.createTempFile(directory,"capture-",".tmp");
    try {
      try(FileOutputStream file=new FileOutputStream(temp.toFile());DataOutputStream out=new DataOutputStream(new BufferedOutputStream(file))){
        out.writeInt(MAGIC);out.writeUTF(batch.world);out.writeUTF(batch.character);out.writeUTF(batch.route);out.writeUTF(batch.id);out.writeUTF(batch.zone);
        out.writeLong(batch.startedAt);writeInstant(out,batch.capturedAt);out.writeInt(batch.snapshots.size());
        for(FileSnapshot snap:batch.snapshots.values()){
          out.writeUTF(snap.group);writeInstant(out,snap.modifiedAt);out.writeInt(snap.xml.length);out.write(snap.xml);
          out.writeUTF(CompanionSnapshot.hash(snap.xml));
        }
        out.flush();file.getFD().sync();
      }
      if(Files.size(temp)>MAX_BYTES)throw new IOException("Pending set exceeds size limit");
      if(!stillCurrent.getAsBoolean())return false;
      // Do not truncate or lose the earlier complete pending set on a failed move.
      Files.move(temp,destination,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
      return true;
    }finally{Files.deleteIfExists(temp);}
  }

  private static void writeInstant(DataOutputStream out,Instant value) throws IOException {
    out.writeLong(value.getEpochSecond());out.writeInt(value.getNano());
  }
  private static Instant readInstant(DataInputStream in) throws IOException {
    long seconds=in.readLong();int nanos=in.readInt();
    if(nanos<0||nanos>=1_000_000_000)throw new IOException("Invalid observation timestamp");
    return Instant.ofEpochSecond(seconds,nanos);
  }
  private Batch read(Path file) throws Exception {
    if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_BYTES)throw new IOException("Invalid pending export");
    try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)))){
      if(in.readInt()!=MAGIC)throw new IOException("Invalid pending export version");
      String world=in.readUTF(),character=in.readUTF(),route=in.readUTF(),id=in.readUTF(),zone=in.readUTF();
      long start=in.readLong();Instant captured=readInstant(in);int count=in.readInt();
      if(count<1||count>MAX_GROUPS)throw new IOException("Invalid snapshot count");
      List<FileSnapshot> snapshots=new ArrayList<>(count);
      for(int i=0;i<count;i++){
        String group=in.readUTF();Instant modified=readInstant(in);int len=in.readInt();
        if(len<1||len>CompanionSnapshot.MAX_XML_BYTES)throw new IOException("Invalid snapshot size");
        byte[] xml=new byte[len];in.readFully(xml);
        if(!CompanionSnapshot.hash(xml).equals(in.readUTF()))throw new IOException("Snapshot checksum mismatch");
        snapshots.add(new FileSnapshot(group,modified,xml));
      }
      if(in.read()!=-1)throw new IOException("Invalid pending export trailer");
      Batch result=new Batch(world,character,route,id,zone,start,captured,snapshots);
      if(!file.equals(path(world,character)))throw new IOException("Pending identity mismatch");
      return result;
    } catch (java.time.DateTimeException | ArithmeticException corrupt) {
      // A structurally readable file may still contain an invalid zone or
      // epoch. Classify that as a corrupt local entry, just like bad XML
      // length/checksum, so it cannot block other characters or replacement.
      throw new IOException("Invalid pending temporal metadata",corrupt);
    }
  }

  /** Return current sets only. Invalid file never masquerades as a successful upload. */
  synchronized List<Batch> list(MqttSettings settings) throws Exception {
    prepare();String expected=route(settings);List<Batch> batches=new ArrayList<>();
    try(DirectoryStream<Path> entries=Files.newDirectoryStream(directory,"*.pending")){
      for(Path file:entries){
        try {
          Batch batch=read(file);
          if(expected.equals(batch.route))batches.add(batch);
        } catch(IOException | IllegalArgumentException corrupt) {
          // Keep the damaged entry for a later same-character replacement; other characters still upload.
          LOG.warning("Pending export unavailable; other characters remain independent");
        }
      }
    }
    batches.sort(Comparator.comparing((Batch batch)->batch.capturedAt).thenComparing(batch->batch.id));
    return batches;
  }
  /** Only the exact set with a business-confirmed upload may be cleared. */
  synchronized boolean confirmed(Batch batch) throws Exception{
    Path current=path(batch.world,batch.character);
    if(!Files.exists(current,LinkOption.NOFOLLOW_LINKS))return false;
    try {
      if(!batch.id.equals(read(current).id))return false;
      return Files.deleteIfExists(current);
    } catch(IOException | IllegalArgumentException unavailable) {
      // A file can become unreadable between listing and broker confirmation.
      // Keep that entry; the other characters must still be able to finish.
      LOG.warning("Confirmed export could not be cleared; other characters remain independent");
      return false;
    }
  }
}

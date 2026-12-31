package delta.games.lotro.integration.mqtt;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** One headless synchronization cycle. No Swing, process/OS/credential access
 * or file transport of its own. The adapter must supply positively verified
 * live session identity and existing snapshot/export implementation.
 */
public final class BackgroundExportCycle {
  public static final class Session {
    private final String world, character, instance;
    public Session(String world, String character, String instance) {
      if (blank(world) || blank(character) || blank(instance))
        throw new IllegalArgumentException("Unverified session");
      this.world=world; this.character=character; this.instance=instance;
    }
    private static boolean blank(String value) {
      return value==null || value.codePoints().allMatch(Character::isWhitespace);
    }
    public String world() { return world; }
    public String character() { return character; }
    public String instance() { return instance; }
    @Override public boolean equals(Object other) {
      if(this==other) return true;
      if(!(other instanceof Session)) return false;
      Session s=(Session)other;
      return world.equals(s.world)&&character.equals(s.character)&&instance.equals(s.instance);
    }
    @Override public int hashCode() { return Objects.hash(world,character,instance); }
  }
  public static final class Capture {
    private final Session session;
    private final Object existingSnapshot;
    public Capture(Session session,Object existingSnapshot) {
      this.session=Objects.requireNonNull(session);
      this.existingSnapshot=Objects.requireNonNull(existingSnapshot);
    }
    public Session session() { return session; }
    public Object existingSnapshot() { return existingSnapshot; }
  }
  public enum Outcome { PUBLISHED, QUEUED, UNCHANGED, NO_SESSION, CHANGED_SESSION, STOPPED, IMPORT_FAILED, MQTT_FAILED, INTERRUPTED }
  public enum PublishResult { CONFIRMED, RETRYABLE, REJECTED }
  public interface Source {
    /** Exactly one positively verified logged-in character + current session.
     * Empty on logout, multiple processes or ambiguous/unavailable identity. */
    Optional<Session> current();
    /** Must use the existing importer and return the actual completed identity. */
    Optional<Capture> capture(Session expected);
  }
  public interface Publisher {
    /** Existing MQTT path; no queued replay; verify allowed before each send.
     * CONFIRMED only on existing business ACK contract, not PUBACK alone. */
    PublishResult publish(Capture capture, BooleanSupplier allowed);
  }
  @FunctionalInterface public interface Delay { void await(long millis) throws InterruptedException; }
  private final Source source;
  private final Publisher publisher;
  private final BooleanSupplier running;
  private final Delay delay;
  private final long[] retryMillis;
  public BackgroundExportCycle(Source source, Publisher publisher,
      BooleanSupplier running, Delay delay, long... retryMillis) {
    this.source=Objects.requireNonNull(source);
    this.publisher=Objects.requireNonNull(publisher);
    this.running=Objects.requireNonNull(running);
    this.delay=Objects.requireNonNull(delay);
    this.retryMillis=retryMillis.clone();
    long sum=0;
    if(this.retryMillis.length>3) throw new IllegalArgumentException("Retry bound");
    for(long ms:this.retryMillis) {
      if(ms<1 || ms>30_000) throw new IllegalArgumentException("Retry delay");
      sum+=ms;
      if(sum>30_000) throw new IllegalArgumentException("Retry window");
    }
  }
  private boolean same(Session expected) { return source.current().filter(expected::equals).isPresent(); }
  public Outcome run() {
    if(!running.getAsBoolean()) return Outcome.STOPPED;
    Optional<Session> s=source.current();
    if(!running.getAsBoolean()) return Outcome.STOPPED;
    if(!s.isPresent()) return Outcome.NO_SESSION;
    Session expected=s.get();
    Optional<Capture> data=source.capture(expected);
    if(!running.getAsBoolean()) return Outcome.STOPPED;
    boolean stillCurrent=same(expected);
    if(!running.getAsBoolean()) return Outcome.STOPPED;
    if(!stillCurrent) return Outcome.CHANGED_SESSION;
    if(!data.isPresent()) return Outcome.IMPORT_FAILED;
    if(!data.get().session().equals(expected)) return Outcome.CHANGED_SESSION;
    Capture captured=data.get();
    // Native session discovery can block while SCM Stop revokes the guard.
    // Check the running state again after discovery, before any send.
    BooleanSupplier allowed=()->running.getAsBoolean() && same(expected) && running.getAsBoolean();
    for(int attempt=0;;attempt++) {
      if(!running.getAsBoolean()) return Outcome.STOPPED;
      stillCurrent=same(expected);
      if(!running.getAsBoolean()) return Outcome.STOPPED;
      if(!stillCurrent) return Outcome.CHANGED_SESSION;
      PublishResult sent=publisher.publish(captured,allowed);
      if(sent==PublishResult.CONFIRMED) return Outcome.PUBLISHED;
      if(!running.getAsBoolean()) return Outcome.STOPPED;
      stillCurrent=same(expected);
      if(!running.getAsBoolean()) return Outcome.STOPPED;
      if(!stillCurrent) return Outcome.CHANGED_SESSION;
      if(sent!=PublishResult.RETRYABLE || attempt>=retryMillis.length) return Outcome.MQTT_FAILED;
      try { delay.await(retryMillis[attempt]); }
      catch(InterruptedException ex) { Thread.currentThread().interrupt(); return Outcome.INTERRUPTED; }
      // Never re-send old data after logout/switch or stop during backoff.
    }
  }
}

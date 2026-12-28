package delta.games.lotro.integration.mqtt;

import delta.games.lotro.gui.clientImport.PeriodicImportSchedule;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Headless lifecycle for ONE SCM service process. The service main thread calls
 * run(); the native SCM control handler calls requestStop(). This class does not
 * start a thread, process, GUI, timer or native importer of its own.
 */
public final class SingleProcessServiceLoop {
  private static final Logger LOG=Logger.getLogger(SingleProcessServiceLoop.class.getName());
  static final int INTERVAL_MINUTES=15;

  @FunctionalInterface public interface Cycle {
    BackgroundExportCycle.Outcome run(BooleanSupplier active);
  }
  @FunctionalInterface interface Waiter {
    void await(Object signal,long millis) throws InterruptedException;
  }

  private final Cycle cycle;
  private final LongSupplier monotonic;
  private final Waiter waiter;
  private final Object signal=new Object();
  private final AtomicBoolean entered=new AtomicBoolean();
  private volatile boolean stopping;
  private volatile BackgroundExportCycle.Outcome lastOutcome;

  public SingleProcessServiceLoop(Cycle cycle) {
    this(cycle,System::nanoTime,(monitor,millis)->monitor.wait(millis));
  }

  SingleProcessServiceLoop(Cycle cycle,LongSupplier monotonic,Waiter waiter) {
    this.cycle=Objects.requireNonNull(cycle);
    this.monotonic=Objects.requireNonNull(monotonic);
    this.waiter=Objects.requireNonNull(waiter);
  }

  /** No new publication may begin after stop; an in-flight call must return. */
  public void requestStop() {
    stopping=true;
    synchronized(signal) { signal.notifyAll(); }
  }

  public boolean isStopping() { return stopping; }
  public BackgroundExportCycle.Outcome lastOutcome() { return lastOutcome; }

  /** Reuses the existing completion-to-start scheduling rule; no catch-up/replay. */
  public void run() {
    if(!entered.compareAndSet(false,true))
      throw new IllegalStateException("Service loop already entered");
    PeriodicImportSchedule schedule=new PeriodicImportSchedule();
    schedule.configure(true,INTERVAL_MINUTES,monotonic.getAsLong());
    try {
      while(!stopping) {
        if(schedule.beginIfDue(monotonic.getAsLong())) {
          try {
            if(!stopping) lastOutcome=cycle.run(()->!stopping);
          } catch(RuntimeException|LinkageError failure) {
            // Diagnostics must not expose character information or credentials.
            lastOutcome=BackgroundExportCycle.Outcome.IMPORT_FAILED;
            LOG.warning("Background import cycle failed ("+failure.getClass().getSimpleName()+")");
          } finally {
            schedule.finish(monotonic.getAsLong());
          }
        } else {
          synchronized(signal) {
            if(!stopping) {
              long millis=TimeUnit.SECONDS.toMillis(schedule.secondsUntilNext(monotonic.getAsLong()));
              waiter.await(signal,Math.max(1,millis));
            }
          }
        }
      }
    } catch(InterruptedException interrupted) {
      requestStop();
      Thread.currentThread().interrupt();
    } finally {
      schedule.stop();
      requestStop();
    }
  }
}

package delta.games.lotro.gui.clientImport;

import java.util.concurrent.TimeUnit;

/** EDT-owned schedule; every outcome retries after the configured completion-to-start interval. */
public final class PeriodicImportSchedule {
  private boolean armed,busy;
  private long intervalNanos,nextDue;

  public boolean isArmed() { return armed; }
  public boolean isBusy() { return busy; }

  public void configure(boolean enabled,int minutes,long now) {
    if(minutes<1) throw new IllegalArgumentException("Invalid interval");
    intervalNanos=TimeUnit.MINUTES.toNanos(minutes);
    armed=enabled;
    nextDue=now; // initial start/resume is immediate, unless another import is running
  }

  public boolean beginIfDue(long now) {
    if(!armed||busy||now-nextDue<0) return false;
    busy=true;
    return true;
  }

  public void finish(long now) {
    if(!busy) return;
    busy=false;
    if(armed) nextDue=now+intervalNanos;
  }

  public void stop() { armed=false; }

  public long secondsUntilNext(long now) {
    if(!armed||busy) return 0;
    long remaining=nextDue-now;
    return remaining<=0?0:TimeUnit.NANOSECONDS.toSeconds(remaining-1)+1;
  }
}

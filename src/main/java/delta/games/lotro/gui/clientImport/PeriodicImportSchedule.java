package delta.games.lotro.gui.clientImport;

import java.util.concurrent.TimeUnit;

/** EDT-owned schedule; time is monotonic and the interval starts after completion. */
final class PeriodicImportSchedule {
  static final int[] INTERVALS={5,10,15,30,60};
  private boolean armed,busy;
  private long intervalNanos,nextDue;

  boolean isArmed() { return armed; }
  boolean isBusy() { return busy; }

  void arm(int minutes,long now) {
    if(busy||armed) throw new IllegalStateException("Import already active");
    boolean valid=false;
    for(int value:INTERVALS) if(value==minutes) valid=true;
    if(!valid) throw new IllegalArgumentException("Invalid interval");
    intervalNanos=TimeUnit.MINUTES.toNanos(minutes);
    nextDue=now+intervalNanos;
    armed=true;
  }

  boolean beginManual() {
    if(busy||armed) return false;
    busy=true;
    return true;
  }

  boolean beginIfDue(long now) {
    if(!armed||busy||now-nextDue<0) return false;
    busy=true;
    return true;
  }

  void finish(boolean success,long now) {
    if(!busy) return;
    busy=false;
    if(!success) armed=false;
    if(armed) nextDue=now+intervalNanos;
  }

  void stop() { armed=false; } // A running native import is not forcibly interrupted.

  long secondsUntilNext(long now) {
    if(!armed||busy) return 0;
    long remaining=nextDue-now;
    return remaining<=0?0:TimeUnit.NANOSECONDS.toSeconds(remaining-1)+1;
  }
}

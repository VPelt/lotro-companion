package delta.games.lotro.gui.clientImport;

import java.util.concurrent.TimeUnit;

/** Pure scheduler tests; no game client, broker or Swing timer required. */
public final class PeriodicImportScheduleSelfTest {
  public static void main(String[] args) {
    long minute=TimeUnit.MINUTES.toNanos(1);
    PeriodicImportSchedule schedule=new PeriodicImportSchedule();
    check(!schedule.beginIfDue(10*minute),"never starts without explicit arm");
    check(schedule.beginManual(),"manual can start when idle");
    check(!schedule.beginManual(),"no overlapping manual import");
    check(!schedule.beginIfDue(10*minute),"no automatic while manual busy");
    schedule.finish(true,0);
    schedule.arm(10,0);
    check(schedule.secondsUntilNext(0)==600,"initial countdown");
    check(!schedule.beginManual(),"manual blocked while automatic armed");
    check(!schedule.beginIfDue(10*minute-1),"not early");
    check(schedule.beginIfDue(10*minute),"starts once when due");
    check(!schedule.beginIfDue(20*minute),"no overlapping automatic import");
    schedule.finish(true,12*minute);
    check(!schedule.beginIfDue(20*minute),"interval is after completion, not original start");
    check(schedule.beginIfDue(22*minute),"next due after completion");
    schedule.stop();
    check(schedule.isBusy()&&!schedule.isArmed(),"stop waits for current import");
    schedule.finish(true,23*minute);
    check(!schedule.beginIfDue(100*minute),"stopped run does not restart timer");
    schedule.arm(5,100*minute);
    check(schedule.beginIfDue(105*minute),"can explicitly re-arm");
    schedule.finish(false,106*minute);
    check(!schedule.isArmed()&&!schedule.isBusy(),"failure pauses");
    try { schedule.arm(1,0); throw new AssertionError("unsafe interval accepted"); }
    catch(IllegalArgumentException expected) {}
    System.out.println("PeriodicImportScheduleSelfTest passed");
  }

  private static void check(boolean value,String label) {
    if(!value) throw new AssertionError(label);
  }
}

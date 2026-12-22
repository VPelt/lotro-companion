package delta.games.lotro.gui.clientImport;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/** Pure scheduler and unambiguous process-selection tests. */
public final class PeriodicImportScheduleSelfTest {
  public static void main(String[] args) {
    long minute=TimeUnit.MINUTES.toNanos(1);
    PeriodicImportSchedule schedule=new PeriodicImportSchedule();
    check(!schedule.beginIfDue(10*minute),"never starts without explicit enable");
    schedule.configure(true,10,0);
    check(schedule.secondsUntilNext(0)==0,"start immediately");
    check(schedule.beginIfDue(0),"first import starts");
    check(!schedule.beginIfDue(20*minute),"no overlapping automatic import");
    schedule.finish(12*minute); // success or failure: retry after interval
    check(schedule.isArmed(),"failure does not silently disable sync");
    check(schedule.secondsUntilNext(12*minute)==600,"interval starts after completion");
    check(!schedule.beginIfDue(20*minute),"not early");
    check(schedule.beginIfDue(22*minute),"next due after completion");
    schedule.configure(false,10,22*minute);
    check(schedule.isBusy()&&!schedule.isArmed(),"stop waits for current import");
    schedule.finish(23*minute);
    check(!schedule.beginIfDue(100*minute),"stopped run does not restart timer");
    schedule.configure(true,5,100*minute);
    check(schedule.beginIfDue(100*minute),"re-enable immediately");
    schedule.configure(true,15,101*minute);
    check(!schedule.beginIfDue(120*minute),"settings change cannot overlap current job");
    schedule.finish(102*minute);
    check(schedule.secondsUntilNext(102*minute)==900,"updated interval applies after completion");
    check(ClientImportRunner.uniqueProcess(Collections.emptyList())==null,"no client");
    check("Dwarrin".equals(ClientImportRunner.uniqueProcess(Arrays.asList("Dwarrin"))),"one client");
    check(ClientImportRunner.uniqueProcess(Arrays.asList("Dwarrin","Dwarrark"))==null,"never guess");
    System.out.println("PeriodicImportScheduleSelfTest passed");
  }

  private static void check(boolean value,String label) {
    if(!value) throw new AssertionError(label);
  }
}

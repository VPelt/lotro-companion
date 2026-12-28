package delta.games.lotro.integration.mqtt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class SingleProcessServiceLoopSelfTest {
  private static void req(boolean value,String what) {if(!value)throw new AssertionError(what);}
  public static void main(String[] args) {
    AtomicLong time=new AtomicLong();
    List<Long> ticks=new ArrayList<>();
    final SingleProcessServiceLoop[] loop=new SingleProcessServiceLoop[1];
    loop[0]=new SingleProcessServiceLoop(active->{
      req(active.getAsBoolean(),"active guard"); ticks.add(time.get());
      if(ticks.size()==3) {
        loop[0].requestStop();
        req(!active.getAsBoolean(),"stop revokes guard during cycle");
        return BackgroundExportCycle.Outcome.STOPPED;
      }
      // Two minutes of ordinary import time; next starts 15m after completion.
      time.addAndGet(TimeUnit.MINUTES.toNanos(2));
      return ticks.size()==1?BackgroundExportCycle.Outcome.NO_SESSION:BackgroundExportCycle.Outcome.PUBLISHED;
    },time::get,(signal,millis)->time.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis)));
    loop[0].run();
    req(ticks.equals(Arrays.asList(0L,TimeUnit.MINUTES.toNanos(17),TimeUnit.MINUTES.toNanos(34))),"cadence and no replay");
    req(loop[0].isStopping()&&loop[0].lastOutcome()==BackgroundExportCycle.Outcome.STOPPED,"stopped");
    try{loop[0].run();throw new AssertionError("parallel/restart accepted");}catch(IllegalStateException expected){}

    SingleProcessServiceLoop stopped=new SingleProcessServiceLoop(active->{throw new AssertionError("pre-stopped ran");});
    stopped.requestStop(); stopped.run();

    final int[] cycles={0};
    loop[0]=new SingleProcessServiceLoop(active->{cycles[0]++;return BackgroundExportCycle.Outcome.NO_SESSION;},
        time::get,(signal,millis)->loop[0].requestStop());
    loop[0].run();
    req(cycles[0]==1,"stop while waiting skips next cycle");
    System.out.println("SingleProcessServiceLoop: cadence, guard, duplicate-start, pre-stop, wait-stop passed");
  }
}

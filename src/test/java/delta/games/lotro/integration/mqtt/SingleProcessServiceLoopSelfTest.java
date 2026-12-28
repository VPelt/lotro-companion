package delta.games.lotro.integration.mqtt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;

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
    // SCM may start on boot, but a disabled or unreadable desired state must
    // prevent the first import and every subsequent guarded publication.
    final int[] gated={0};
    SingleProcessServiceLoop.Cycle never=active->{
      gated[0]++;
      throw new AssertionError("disabled or unreadable intent dispatched");
    };
    SingleProcessServiceLoop disabled=new SingleProcessServiceLoop(never,()->false,time::get,
        (signal,millis)->{throw new AssertionError("disabled wait");});
    req(!disabled.mayRun(),"disabled at SCM START_PENDING");
    disabled.run();
    req(disabled.isStopping(),"disabled service returned");
    SingleProcessServiceLoop unreadable=new SingleProcessServiceLoop(never,()->{
      throw new IllegalStateException("synthetic read error");
    },time::get,(signal,millis)->{throw new AssertionError("unreadable wait");});
    unreadable.run();
    req(unreadable.isStopping()&&gated[0]==0,"unreadable fails closed");
    AtomicBoolean desired=new AtomicBoolean(true);
    int[] imports={0};
    loop[0]=new SingleProcessServiceLoop(active->{
      req(active.getAsBoolean(),"enabled at first import");
      imports[0]++;
      desired.set(false); // explicit persisted stop even if native STOP is unconfirmed
      req(!active.getAsBoolean(),"persisted disabled revokes publication");
      return BackgroundExportCycle.Outcome.STOPPED;
    },desired::get,time::get,(signal,millis)->{throw new AssertionError("stopped wait");});
    loop[0].run();
    desired.set(true);
    req(imports[0]==1 && !loop[0].mayRun(),"stopped host cannot silently resume");
    System.out.println("SingleProcessServiceLoop: cadence, guard, lifecycle, persisted intent passed");
  }
}

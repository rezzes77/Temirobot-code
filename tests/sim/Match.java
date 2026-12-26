package tests.sim;

import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Ranking;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import tests.sim.Journal.Event;
import tests.sim.Robot.State;
import tests.sim.Scenario.Fault;
import static tests.sim.Arena.*;

/** Deterministic stepped game. Time = 0:30 + 0:08 + 2:00. Rest can outlast the scoreboard. */
final class Match {
    interface Monitor extends Journal { void sample(Match game,int ms); }
    final Scenario s;
    final Field field;
    final AutoPilot auto;
    final VirtualCamera camera;
    final Pilot[] pilots=new Pilot[4];
    final Journal log;
    private final Monitor monitor;
    private boolean fault;
    private int lastTransfer;
    int t,autoTicks,transitionTicks,driverTicks,quietTicks,stoppedTicks,commands;
    final int[] rp={-1,-1};
    Ranking.Outcome playoff;
    boolean complete;
    long digest=17;
    Match(Scenario config,Monitor input) {
        s=config; monitor=input; log=monitor==null?Journal.QUIET:monitor;
        field=new Field(s,log);
        camera=new VirtualCamera(field,monitor!=null);
        auto=new AutoPilot(field,camera);
        for (int i=0;i<4;i++) pilots[i]=new Pilot(field,i);
    }
    private void phase() {
        switch (t) {
            case 0: log.record(t,Event.START,6,s.profile.ordinal()); break;
            case MatchTimer.AUTO_MS:
                check(auto.planner.terminal() && !auto.planner.offered() && auto.planner.goal()==null,"auto deadline");
                verifyQuiet();
                field.assess(t);
                log.record(t,Event.TRANSITION,6,0);
                for (Robot bot:field.robots) bot.stop(State.TRANSITION);
                break;
            case MatchTimer.DRIVER_START:
                verifyQuiet();
                log.record(t,Event.TELEOP,6,0);
                for (Pilot p:pilots) p.startDriver(t);
                break;
            case MatchTimer.OPEN_FLOWER_MS: log.record(t,Event.OPEN,6,0); break;
            case MatchTimer.END_MS:
                verifyQuiet();
                field.assess(t);
                log.record(t,Event.END,6,0);
                for (Robot bot:field.robots) bot.stop(State.END);
                break;
            default: break;
        }
    }
    private void decisions() {
        boolean active=s.fault(s.fault,t);
        if (fault!=active) {
            log.record(t,active?Event.FAULT:Event.RECOVER,s.main,s.fault.ordinal());
            fault=active;
        }
        camera.read(t);
        if (t<MatchTimer.AUTO_MS) {
            autoTicks++;
            auto.decide(t);
            for (int i=0;i<4;i++) if (i!=s.main) pilots[i].support(t);
        } else if (t<MatchTimer.DRIVER_START) transitionTicks++;
        else if (t<MatchTimer.END_MS) {
            driverTicks++;
            field.human(t);
            // Alternate priority every 0.1 s. The ordering is independent of replay / rendering.
            int first=(t/MS)&3;
            for (int j=0;j<4;j++) {
                int id=(first+j)&3;
                pilots[id].driver(t,pilots[id^1]);
            }
        }
        boolean autoMode=t<MatchTimer.AUTO_MS;
        boolean activeTime=MatchTimer.allowsMotion(t,autoMode);
        if (!activeTime) { verifyQuiet(); quietTicks++; }
        if ((autoMode && auto.planner.terminal()) || (t>=MatchTimer.DRIVER_START && pilots[s.main].stopped())) {
            check(field.robots[s.main].quiet(),"terminal output"); stoppedTicks++;
        }
        if (activeTime) camera.capture(t);
    }
    private void verifyQuiet() {
        for (Robot bot:field.robots) check(bot.quiet(),"nonzero after period");
    }
    private void integrate() {
        boolean autonomous=t<MatchTimer.AUTO_MS;
        if (!MatchTimer.allowsMotion(t,autonomous)) return;
        for (int i=0;i<4;i++) {
            int id=(i+t/MS)&3;
            Robot bot=field.robots[id];
            if (bot.cmdV!=0 || bot.cmdW!=0) commands++;
            boolean prior=bot.blocked;
            bot.move(field.robots,autonomous,bot.main && s.fault(Fault.JAM,t),bot.main && s.fault(Fault.SLIP,t));
            if (bot.blocked && !prior) log.record(t+MS,Event.BLOCK,id,0);
            if (!bot.quiet()) field.moves++;
        }
        if (autonomous) auto.measured(t+MS);
    }
    private void finish() {
        field.finalizeScores();
        Score red=field.score(0),blue=field.score(1);
        if (s.kind==Kind.QUALIFICATION) {
            rp[0]=Ranking.qualification(red,blue,Ranking.STANDARD);
            rp[1]=Ranking.qualification(blue,red,Ranking.STANDARD);
        } else playoff=Ranking.playoff(red.total,blue.total,Ranking.Dq.NONE);
        complete=true;
        log.record(t,Event.SETTLED,6,t-MatchTimer.END_MS);
        check(autoTicks*MS==MatchTimer.AUTO_MS && transitionTicks*MS==MatchTimer.TRANSITION_MS
            && driverTicks*MS==MatchTimer.TELEOP_MS,"match clocks");
        check(auto.endedAt>=0 && auto.endedAt<MatchTimer.AUTO_MS && stoppedTicks>0,"no stop");
        check(quietTicks>=MatchTimer.TRANSITION_MS/MS+1,"missing transition");
        check(rp[0]<=6 && rp[1]<=6 && (s.kind==Kind.QUALIFICATION)==(rp[0]>=0),"RP");
    }
    private void audit() {
        if (field.transferCount!=lastTransfer || t%1000==0) {
            field.audit();
            lastTransfer=field.transferCount;
        }
        for (Robot bot:field.robots) {
            digest=31*digest+Math.round(bot.pose.x*1000);
            digest=31*digest+Math.round(bot.pose.y*1000);
            digest=31*digest+Math.round(bot.pose.heading*10000);
            digest=31*digest+bot.state.ordinal()*33L+bot.size;
        }
        if (complete) digest=31*digest+field.score(0).total*1000L+field.score(1).total;
    }
    Match run() {
        check(!complete,"match already complete");
        try {
            for (t=0;t<=MatchTimer.END_MS+12000;t+=MS) {
                if (t>0) field.evolve(t);
                phase(); decisions();
                if (t>=MatchTimer.END_MS && !field.unsettled()) finish();
                audit();
                if (monitor!=null && (t%200==0 || complete)) monitor.sample(this,t);
                if (complete) return this;
                integrate();
            }
            throw new IllegalStateException("settling timeout");
        } catch (RuntimeException failure) {
            throw new IllegalStateException("scenario="+s+" t="+t,failure);
        }
    }
}

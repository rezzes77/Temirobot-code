package tests.sim;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Ranking;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Reason;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Stage;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import tests.sim.Journal.Event;
import tests.sim.Scenario.Fault;
import tests.sim.Scenario.Variant;
import static tests.sim.Arena.*;

/** Full-game contracts on the same code path as the desktop and batch runners. */
public final class MatchSuite {
    private static int checks,games,recordings;
    private static void ok(boolean valid,String label) {
        if (!valid) throw new AssertionError(label+" #"+checks);
        checks++;
    }
    static void contract(Match game) {
        Scenario s=game.s;
        Robot b=game.field.robots[s.main];
        Reason cause=game.auto.planner.reason();
        Reason detour=game.auto.planner.detour();
        check(game.complete && !game.field.unsettled() && game.auto.planner.terminal(),"incomplete game");
        check(game.t>=MatchTimer.END_MS && game.auto.endedAt<=MatchTimer.AUTO_MS-AutoPilot.LIMITS.stopMs,"time budget");
        check(game.auto.attempts<=4 && game.auto.attempts<=game.auto.planner.offers(),"AUTO limit");
        check(game.auto.attempts==0 || s.profile==Profile.BALANCED,"offer outside Balanced");
        check(game.field.checks>=158 && game.quietTicks>=81,"missing checks");
        for (int i=0;i<2;i++) {
            Score a=game.field.score(i),other=game.field.score(1-i);
            Robot one=game.field.robots[2*i],two=game.field.robots[2*i+1];
            check(a.leave==3*((one.leave?1:0)+(two.leave?1:0)),"LEAVE");
            check(a.autoPark==5*((one.parkAuto?1:0)+(two.parkAuto?1:0)),"AUTO park");
            check(a.telePark==5*((one.parkTele?1:0)+(two.parkTele?1:0)),"TeleOp park");
            check(a.total==a.auto+a.tele+a.credit && a.tips==game.field.hives[i].tips && a.complete,"score");
            int rp=(a.total>other.total?3:a.total==other.total?1:0)+(a.mobility>=16?1:0)
                +(a.tips>=4?1:0)+(a.tips>=7?1:0);
            check(game.rp[i]==(s.kind==Kind.PLAYOFF?-1:rp),"RP assessment");
            if (s.kind==Kind.PLAYOFF && a.total==other.total)
                check(game.playoff==Ranking.Outcome.ADDITIONAL_MATCH,"playoff draw");
        }
        for (Robot r:game.field.robots) check(r.quiet(),"active command");
        if (s.variant==Variant.DRIVE_ONLY) {
            check(!b.movedAuto && !b.leave && !b.parkAuto && cause==Reason.SENSOR && game.auto.endedAt==0
                && b.tries==0 && b.attempts==0 && b.size==4,"unverified setup");
            return;
        }
        if (s.variant==Variant.HIVE_ONLY)
            check(b.flowers==0 && game.field.robots[s.main+1].flowers==0,"flower opt-out");
        switch (s.fault) {
            case CAMERA: case STALE:
                check(game.auto.attempts==0 && game.camera.dropped>=500,"camera fallback");
                if (s.profile==Profile.BALANCED) check(detour==Reason.NO_VIEW,"missing view");
                break;
            case IMU:
                if (s.profile==Profile.BALANCED || s.profile==Profile.NAVIGATION)
                    check(detour==Reason.IMU_LIMIT && game.auto.attempts==0,"IMU limit");
                break;
            case ENCODER: check(cause==Reason.SENSOR,"encoder stop"); break;
            case JAM: check(cause==Reason.STALLED,"stalled"); break;
            case CANCEL: check(cause==Reason.CANCEL,"cancel"); break;
            case BLOCKED: check(cause==Reason.BLOCKED,"obstacle"); break;
            case ACK:
                if (game.auto.planner.offers()>0) check(cause==Reason.LATE_ACK && game.auto.planner.offers()==1,"lost ACK");
                break;
            case DRIVER: check(game.pilots[s.main].forced(),"driver stop"); break;
            case ENTRY:
                if (b.tries>0) check(game.pilots[s.main].forced() && !b.load.exact()
                        && b.load.high()==4 && b.tries==1 && b.picks==0,"lost entry");
                break;
            case SCALE: check(cause==Reason.DIVERGENCE && game.auto.attempts==0,"gross encoder scale"); break;
            case SLIP: case NONE: break;
            default: throw new AssertionError("unhandled");
        }
    }
    private static final class Watch implements Match.Monitor {
        int at=-1,events,lastSample=-1,start,end,exit,seen,main;
        final int[] hits=new int[4],offers=new int[4];
        final Pose2[] rest=new Pose2[4];
        private final Scenario s;
        Watch(Scenario s) { this.s=s; main=s.main; }
        @Override public void record(int t,Event e,int who,int value) {
            ok(t>=at && who>=0 && who<=6,"event order");
            if (e==Event.START) start++;
            if (e==Event.END) end++;
            if (e==Event.SETTLED) exit++;
            if (e==Event.TRANSFER || e==Event.ATTEMPT || e==Event.PICK || e==Event.FLOWER || e==Event.OFFER)
                ok(MatchTimer.allowsMotion(t,t<MatchTimer.AUTO_MS),"powered event");
            if (e==Event.HIT) hits[who]++;
            if (e==Event.FLOWER) ok(MatchTimer.lastMinute(t),"flower timing");
            if (e==Event.OFFER) {
                ok(who==main && t<MatchTimer.AUTO_MS-700 && ++offers[who]==value,"numbered offer");
            }
            at=t; events++;
        }
        @Override public void sample(Match m,int t) {
            ok(t>lastSample && (t%200==0 || m.complete),"monotonic sample");
            lastSample=t; seen++;
            if (t==30000) for (Robot b:m.field.robots) rest[b.id]=b.pose;
            if (t>=30000 && t<=38000) for (Robot b:m.field.robots)
                ok(b.quiet() && b.pose==rest[b.id],"drive during transition");
            if (t>=158000) for (Robot b:m.field.robots) ok(b.quiet(),"settling output");
            if (t>=78000 && s.fault==Fault.DRIVER) ok(m.field.robots[main].quiet(),"pad lost");
            VirtualCamera cam=m.camera;
            if (cam.valid()) ok(t-cam.at()==MS,"virtual delay");
            else ok(cam.cluster==null && cam.count()==0,"unavailable means empty");
            if (cam.stable()) {
                Alliance side=AprilTagLocalization.alliance(cam.cluster.first);
                ok(side==team(m.s.side) && !cam.cluster.fixedLandmark() && cam.cluster.captureMs==t-MS,"cluster");
            }
            for (int i=0;i<cam.count();i++) {
                int[] a=cam.target(i);
                ok(a[1]>=0 && a[1]<320 && a[2]>=0 && a[2]<240 && a[3]>0 && a[4]>=0 && a[4]<=100,"projection");
                ok(a[0]>=0 ? a[0]<TOTAL : AprilTagLocalization.group(-a[0])>=0,"identity");
            }
            for (Robot robot:m.field.robots) {
                ok(robot.size<=BioBuzz.CAPACITY && robot.load.low()<=robot.size
                    && robot.load.high()>=robot.size,"custody");
                ok(robot.hits==hits[robot.id],"arrival tally");
            }
            m.field.audit();
        }
    }
    private static Match run(Scenario s,boolean replay) {
        try {
            Match game=new Match(s,null).run();
            games++; contract(game);
            ok(game.autoTicks==300 && game.driverTicks==1200 && game.transitionTicks==80,"phase counts");
            if (replay) {
                Watch w=new Watch(s);
                Match other=new Match(s,w).run();
                recordings++;
                contract(other);
                ok(other.digest==game.digest && game.t==other.t && w.events>=20 && w.seen>=791,"identical trajectories");
                ok(Arrays.equals(other.rp,game.rp) && w.start==1 && w.end==1 && w.exit==1,"identical finish");
                ok(w.offers[s.main]==game.auto.planner.offers(),"tokens");
            }
            return game;
        } catch (RuntimeException|AssertionError ex) { throw new AssertionError(s.toString(),ex); }
    }

    private static void regressions() {
        int[] cases={1,7,8,14,23,134,187,1234};
        for (int seed:cases) for (Profile p:Profile.values()) {
            Match game=run(new Scenario(seed,seed%2,p,Kind.QUALIFICATION,Fault.NONE,Variant.BASE),false);
            ok(game.auto.planner.stage()==Stage.DONE && game.field.robots[game.s.main].parkAuto,"regression "+seed+" "+p);
        }
        int veto=0;
        for (int seed=1;seed<=150;seed++) {
            Match m=run(new Scenario(seed,seed%2,Profile.BALANCED,Kind.QUALIFICATION,Fault.NONE,Variant.BASE),false);
            if (m.auto.planner.detour()==Reason.VETO) {
                ok(m.auto.attempts+1==m.auto.planner.offers() && m.field.robots[m.s.main].parkAuto,"veto park"); veto++;
            }
        }
        ok(veto>0,"positive refusal exercised");
    }
    public static void main(String[] args) {
        for (int side=0;side<2;side++) for (Profile p:Profile.values()) {
            for (Fault f:Fault.values())
                run(new Scenario(911+side,side,p,side==0?Kind.QUALIFICATION:Kind.PLAYOFF,f,Variant.BASE),true);
            for (Variant v:Variant.values())
                run(new Scenario(8127+side,side,p,side==0?Kind.PLAYOFF:Kind.QUALIFICATION,Fault.NONE,v),false);
        }
        regressions();
        System.out.println("MatchSuite PASS checks="+checks+" games="+games+" repeated="+recordings+" faultModes="+Fault.values().length);
    }
}

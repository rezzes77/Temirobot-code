package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.core.Route;
import org.firstinspires.ftc.teamcode.navigation.BoundedPid;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Motion;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Point;
import org.firstinspires.ftc.teamcode.rules.Ranking;
import org.firstinspires.ftc.teamcode.strategy.AutoSelection;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Course;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Frame;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Limits;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Reason;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Stage;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Intent;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Situation;

public final class StrategyTest {
    private static int checks;
    private static final Point POINT=new Point(60,110,3), PARK=new Point(30,250,4);
    private static final Pose2 STOP=new Pose2(60,110,0), END=new Pose2(30,250,0);
    private static final Course RED=new Course(Alliance.RED,PARK,POINT);
    private static final Limits LIMITS=new Limits(7000,1600,500,1400,1000,150,8,.22);
    private static void ok(boolean v,String label) {
        if (!v) throw new AssertionError(label+" #"+checks);
        checks++;
    }
    private static void bad(Runnable f) {
        try { f.run(); throw new AssertionError("accepted corrupt data"); }
        catch (IllegalArgumentException e) { checks++; }
    }
    private static Frame frame(long t) {
        Frame f=new Frame();
        f.pose=STOP;
        f.poseAt=t; f.tagAt=t;
        f.encoders=f.imu=f.clear=f.stationary=f.tagStable=f.atTarget=true;
        f.tag=34; f.pollen=4; f.confidence=.95; f.sigmaCm=2; f.sigmaYaw=.02;
        return f;
    }
    private static AutonomousManager auto(Profile p) {
        return new AutonomousManager(p,RED,LIMITS);
    }
    private static AutonomousManager balanced(long base) {
        AutonomousManager a=auto(Profile.BALANCED);
        ok(a.stage()==Stage.SETUP && a.goal()==null,"passive");
        ok(a.step(base,frame(base))==Stage.ROUTE && a.goal()==POINT,"start");
        ok(a.step(base+100,frame(base+100))==Stage.ROUTE,"settle");
        ok(a.step(base+200,frame(base+200))==Stage.OBSERVE && a.goal()==null,"observe");
        return a;
    }
    private static void profiles() {
        bad(()->new Course(Alliance.UNKNOWN,PARK));
        bad(()->new AutonomousManager(Profile.NAVIGATION,new Course(Alliance.RED,PARK),LIMITS));
        bad(()->new Limits(7000,1600,500,1400,1000,150,Double.NaN,.22));
        Point[] points={POINT,new Point(90,90,5)};
        Course blue=new Course(Alliance.BLUE,PARK,points);
        points[0]=null;
        ok(blue.waypoint(0)==POINT && blue.length()==2,"immutable waypoints");
        AutonomousManager a=auto(Profile.CONSERVATIVE);
        a.step(0,frame(0)); a.step(100,frame(100)); a.step(200,frame(200));
        ok(a.stage()==Stage.PARK && a.goal()==PARK && a.offers()==0,"no opportunity");
        for (int t=300;t<=400;t+=100) { Frame f=frame(t); f.pose=END; a.step(t,f); }
        ok(a.stage()==Stage.DONE && a.goal()==null && a.detour()==null,"park achieved");
        ok(a.cancel()==Stage.DONE && a.step(-1,null)==Stage.DONE && !a.offered(),"terminal immutable");
        a=new AutonomousManager(Profile.NAVIGATION,blue,LIMITS);
        a.step(0,frame(0)); a.step(100,frame(100)); a.step(200,frame(200));
        ok(a.index()==1 && a.goal()==points[1],"new goal");
        Frame gap=frame(300); gap.imu=false;
        ok(a.step(300,gap)==Stage.PARK && a.detour()==Reason.IMU_LIMIT,"IMU fallback");
        a=auto(Profile.PARKING);
        ok(a.step(0,frame(0))==Stage.PARK && a.goal()==PARK,"no intermediate");
        for (int t=100;t<=1500;t+=100) a.step(t,frame(t));
        ok(a.reason()==Reason.STALLED && a.terminal(),"no progress");
        a=balanced(20600);
        ok(a.step(20900,frame(20900))==Stage.PARK && a.detour()==Reason.BUDGET,"cycle equality");
        a=auto(Profile.BALANCED);
        ok(a.step(22500,frame(22500))==Stage.PARK && a.detour()==Reason.BUDGET,"park equality");
        for (Profile p:Profile.values()) {
            a=auto(p);
            ok(a.step(29500,frame(29500))==Stage.STOP && a.reason()==Reason.TIME_LIMIT,"guard "+p);
        }
        ok(!StrategyEngine.fits(9100,1600,7000,500) && Route.budget(9101,1600,7000,500),"strict margin");
        ok(!Route.budget(Long.MAX_VALUE,-1,7000,500) && !Route.budget(5,Integer.MAX_VALUE,Integer.MAX_VALUE,8),"overflow");
    }

    private static void viewAndToken() {
        AutonomousManager a=balanced(0);
        Frame f=frame(300);
        a.step(300,f);
        f.poseAt=400;
        ok(a.step(400,f)==Stage.OBSERVE && !a.offered(),"duplicate");
        f=frame(450); f.tag=31;
        ok(a.step(450,f)==Stage.OBSERVE,"different sticker");
        f=frame(500); f.tag=30;
        ok(a.step(500,f)==Stage.WAIT_ACK && a.offered() && a.offers()==1,"same sticker");
        ok(a.step(600,frame(600))==Stage.WAIT_ACK && !a.offered(),"one token");
        ok(a.cancel()==Stage.STOP && !a.offered() && a.goal()==null,"cancel");
        a=balanced(0);
        for (int t=300;t<=1200;t+=100) {
            f=frame(t);
            if (t==300) f.tag=45;
            if (t==400) f.tagAt=t-180;
            if (t==500) f.tagAt=t+1;
            if (t==600) f.confidence=Double.NaN;
            if (t==700) f.confidence=1.1;
            if (t==800) f.tagStable=false;
            if (t==900) f.stationary=false;
            if (t==1000) f.atTarget=false;
            a.step(t,f);
            ok(!a.offered(),"no proof");
        }
        ok(a.stage()==Stage.PARK && a.detour()==Reason.NO_VIEW && a.offers()==0,"vision recovery timeout");
        a=balanced(0);
        f=frame(300); f.pollen=-1;
        ok(a.step(300,f)==Stage.PARK && a.detour()==Reason.LOAD_LIMIT,"unknown load");
        a=balanced(0);
        for (int t=300;t<=2000;t+=100) {
            f=frame(t);
            if (t==2000) f.ack=1;
            a.step(t,f);
            if (t==400) ok(a.offered(),"opportunity");
        }
        ok(a.stage()==Stage.STOP && a.reason()==Reason.LATE_ACK,"late confirmation cannot resume");
        a=balanced(0);
        a.step(300,frame(300)); a.step(400,frame(400));
        f=frame(500); f.veto=true; f.ack=1;
        ok(a.step(500,f)==Stage.PARK && a.detour()==Reason.VETO && !a.offered(),"veto before transfer");
        a=balanced(0);
        f=frame(300); f.veto=true;
        ok(a.step(300,f)==Stage.STOP && a.reason()==Reason.BAD_ACK,"unsolicited veto");
        a=balanced(0);
        int ack=0;
        for (int t=300;t<=4000 && a.stage()!=Stage.PARK;t+=100) {
            f=frame(t); f.ack=ack; f.pollen=4-ack;
            a.step(t,f);
            if (a.offered()) ack++;
            ok(a.offers()==ack && a.goal()!=POINT,"one-at-a-time");
        }
        ok(ack==4 && a.stage()==Stage.PARK && a.detour()==null,"preload cap");
    }

    private static void faults() {
        Reason[] expected={Reason.BLOCKED,Reason.SENSOR,Reason.LOST,Reason.LOST,Reason.LOST,Reason.LOST,
            Reason.LOST,Reason.BAD_ACK,Reason.CANCEL,Reason.CLOCK,Reason.CLOCK,Reason.LOST};
        for (int i=0;i<expected.length;i++) {
            AutonomousManager a=balanced(0);
            int now=300;
            Frame f=frame(now);
            switch (i) {
                case 0: f.clear=false; break;
                case 1: f.encoders=false; break;
                case 2: f.pose=null; break;
                case 3: f.sigmaYaw=.221; break;
                case 4: f.sigmaCm=Double.NaN; break;
                case 5: f.poseAt=150; break;
                case 6: f.poseAt=301; break;
                case 7: f.ack=1; break;
                case 8: f.cancel=true; break;
                case 9: now=200; break;
                case 10: now=351; break;
                default: f.pose=END;
            }
            ok(a.step(now,f)==Stage.STOP && a.reason()==expected[i],"fault "+i);
            ok(a.step(400,frame(400))==Stage.STOP && a.goal()==null && !a.offered(),"latched");
        }
        Random r=new Random(440002);
        for (int n=0;n<2000;n++) {
            AutonomousManager a=auto(Profile.values()[n%4]);
            int ack=0;
            for (int t=0;t<=30_000;t+=50+r.nextInt(80)) {
                Frame f=frame(t);
                f.pose=a.stage()==Stage.PARK && r.nextDouble()<.03 ? END : STOP;
                f.tagAt-=r.nextInt(220);
                f.tag=30+r.nextInt(16);
                f.confidence=r.nextDouble();
                f.ack=ack;
                f.cancel=r.nextDouble()<.004;
                f.clear=r.nextDouble()>.004;
                f.imu=r.nextDouble()>.01;
                f.encoders=r.nextDouble()>.003;
                a.step(t,f);
                if (a.offered()) {
                    ack++;
                    ok(t<20900 && (f.tag<38) && f.confidence>=.65 && !f.cancel,"token guards");
                }
                ok(a.offers()==ack && ack<=4,"no duplicate");
                if (a.terminal()) break;
            }
            ok(a.terminal() && !a.offered() && a.goal()==null,"bounded random finish");
        }
    }

    private static void selection() {
        AutoSelection s=new AutoSelection();
        Pad p=new Pad(); p.linked=true; p.id=4; p.x=true;
        s.apply(p,.08);
        ok(!s.locked() && s.profile()==Profile.PARKING,"start passive");
        p.x=false; s.apply(p,.08);
        p.right=true; s.apply(p,.08); s.apply(p,.08);
        ok(s.profile()==Profile.CONSERVATIVE,"edge");
        p.right=false; s.apply(p,.08);
        p.x=true; p.left=true; s.apply(p,.08);
        ok(!s.locked(),"conflict");
        p.x=p.left=false; s.apply(p,.08);
        p.x=true; s.apply(p,.08);
        ok(s.locked() && !s.description().isEmpty(),"explicit lock");
        p.id++; s.apply(p,.08);
        ok(!s.locked() && s.profile()==Profile.PARKING,"owner");
        p.x=false; s.apply(p,.08); p.left=true; s.apply(p,.08);
        ok(s.profile()==Profile.NAVIGATION,"left");
        p.b=true; s.apply(p,.08);
        ok(s.profile()==Profile.PARKING,"reset");
    }

    private static void driving() {
        WaypointFollower drive=new WaypointFollower(new BoundedPid(3,.1,.04,5,50,.05),
            new BoundedPid(6,.1,.08,1,3,.02),135);
        bad(()->new Point(0,0,Double.NaN));
        bad(()->drive.track(null,PARK,.1,false,.05));
        bad(()->drive.track(END,PARK,0,false,.05));
        Random r=new Random(167);
        for (int i=0;i<500;i++) {
            drive.reset();
            Pose2 p=new Pose2(r.nextDouble()*365,r.nextDouble()*365,r.nextDouble()*6.28);
            Point goal=new Point(r.nextDouble()*365,r.nextDouble()*365,3);
            for (int j=0;j<250;j++) {
                Motion m=drive.track(p,goal,.05,false,.05);
                ok(m.cmSec>=0 && m.cmSec<=50 && Math.abs(m.radSec)<=3,"speed");
                if (m.still()) break;
                p=p.advance(m.cmSec*.05,m.radSec*.05);
            }
            ok(goal.contains(p),"reach waypoint");
            Point face=new Point(p.x+50,p.y,3);
            for (int j=0;j<70;j++) {
                Motion m=drive.track(p,face,.05,true,.04);
                ok(m.cmSec==0,"turn in place");
                if (m.still()) break;
                p=p.advance(0,m.radSec*.05);
            }
            ok(Math.abs(p.heading)<=.04,"face target");
        }
    }
    private static void strategy() {
        Situation s=new Situation();
        s.side=Alliance.BLUE; s.freeLane=s.canPark=s.canFindPollen=s.canGetOwnNectar=s.canFillFlower=s.hiveView=true;
        s.parkEstimateMs=8000; s.cycleEstimateMs=4000;
        ok(StrategyEngine.choose(38000,s)==Intent.WAIT,"unknown");
        s.knownLoad=true;
        ok(StrategyEngine.choose(37999,s)==Intent.WAIT && StrategyEngine.choose(158000,s)==Intent.WAIT,"periods");
        ok(StrategyEngine.choose(97999,s)==Intent.GET_POLLEN && StrategyEngine.choose(98000,s)==Intent.GET_NECTAR,"minute");
        s.ownNectar=s.controlled=1;
        ok(StrategyEngine.choose(98000,s)==Intent.FLOWER,"late flower");
        s.ownNectar=0; s.pollen=1; s.tips=3;
        ok(StrategyEngine.choose(98000,s)==Intent.HIVE,"qual RP");
        s.kind=Kind.PLAYOFF;
        ok(StrategyEngine.choose(98000,s)==Intent.GET_NECTAR,"playoff");
        s.lead=-10;
        ok(StrategyEngine.choose(98000,s)==Intent.HIVE,"recover gap");
        s.kind=Kind.QUALIFICATION; s.partnerAtHive=true; s.pollen=s.controlled=4;
        ok(StrategyEngine.choose(98000,s)==Intent.WAIT,"partner wait, no fifth");
        s.mobility=11;
        ok(StrategyEngine.choose(144100,s)==Intent.PARK,"secure swarm");
        s.mobility=10;
        ok(StrategyEngine.choose(144100,s)==Intent.WAIT,"different reserve");
        ok(StrategyEngine.choose(157500,s)==Intent.PARK,"park");
        s.freeLane=false;
        ok(StrategyEngine.choose(157500,s)==Intent.WAIT,"blocked");
        ok(StrategyEngine.nextTipRp(4,Kind.QUALIFICATION,Ranking.STANDARD)==3,"second");
        ok(StrategyEngine.nextTipRp(7,Kind.QUALIFICATION,Ranking.STANDARD)==0,"both");
        ok(StrategyEngine.nextTipRp(0,Kind.PLAYOFF,Ranking.STANDARD)==0,"no bonus");
        s.freeLane=true;
        s.controlled=0; s.pollen=s.ownNectar=Integer.MAX_VALUE;
        ok(StrategyEngine.choose(38000,s)==Intent.WAIT,"invalid control");
    }

    public static void main(String[] args) {
        profiles(); viewAndToken(); faults(); selection(); driving(); strategy();
        System.out.println("StrategyTest PASS checks="+checks+" autoFuzz=2000 destinations=500 seeds=440002/167");
    }
}

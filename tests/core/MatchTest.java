package tests;

import org.firstinspires.ftc.teamcode.config.*;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.*;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import java.util.*;
import static tests.Rig.*;

/** End-to-end integration through the same Controller and write guard as the robot. */
public final class MatchTest {
    enum Fault { NONE, BLANK, NO_GATE_BALL, NO_INTAKE, NO_EXIT, LOST_CELL, LOST_POSE,
        BLOCKED, STALLED, FROZEN, FROZEN_NEAR, REPLAY, COLOR, ENTRY_NOW, JUMP, BAD_CURRENT, STOP, MULTIPLE }
    static final class Run {
        final Rig r;
        final Profile p;
        final Fault fault;
        final Plan plan;
        double x;
        boolean available=true;
        int droppedAt=-1, firstNear=-1, gateAt=-1, stopTime=-1, delivered, entryAt=-1;
        int staleObserved, trackTicks, switchDelayMs;
        String firstHalt="";
        Command prev;
        final Set<String> seen=new TreeSet<>();
        Run(Profile p, Plan plan, Fault f) {
            this.p=p; fault=f; this.plan=plan;
            Ports ports=new Ports(p,(role,n)->(role==Role.INTAKE && f==Fault.NO_INTAKE)?
                    null:device(role.name()));
            r=new Rig(ports,Mode.AUTO,plan);
            available=f!=Fault.NO_GATE_BALL;
        }

        Command tick(int t, int dt) {
            Inputs i=input(t);
            i.driver.linked=false; i.driver.b=true; i.driver.forward=Double.NaN; // ignored after START
            i.observer.y=i.observer.x=true;
            i.stop=t==stopTime;
            if (t>=200 && fault==Fault.BLOCKED)i.obstacleCm=2;
            if (t>=200 && fault==Fault.LOST_POSE)i.positionValid=false;
            double last=prev==null ? 0 : (prev.wheels[0]+prev.wheels[1])*.5;
            if(fault!=Fault.STALLED)x+=last*dt*.1;
            i.xCm=x; i.stationary=last==0;
            Mechanisms.Input m=i.sensors;
            m.atGate=available;
            if(prev!=null && prev.mech.leftTps>0) { m.leftTps=1000; m.rightTps=900; }
            m.leftTicks=t; m.rightTicks=(int)Math.round(t*.9);
            if(gateAt>=0 && t-gateAt<=80) {
                m.home=false;
                m.exit=fault!=Fault.NO_EXIT;
            }
            if (entryAt>=0) {
                m.entry=t-entryAt<=80;
                if (t-entryAt>=120) { available=true; entryAt=-1; }
            }
            boolean frozen=false;
            if(r.control.pollenMode()) {
                if(droppedAt<0)droppedAt=t;
                boolean near=t-droppedAt>=switchDelayMs+180;
                if (near && firstNear<0)firstNear=t;
                long capture=t;
                if(fault==Fault.FROZEN || fault==Fault.FROZEN_NEAR) {
                    if(fault==Fault.FROZEN) { capture=droppedAt; near=false; }
                    else if(near) capture=firstNear;
                }
                frozen=t-capture>=p.camera.maxAgeMs;
                if(frozen) staleObserved++;
                i.vision=t-droppedAt<switchDelayMs ? VisionSample.blocked("WAIT_FRAME") : pollen(capture,near);
                if(fault==Fault.MULTIPLE && t-droppedAt>=80) i.vision=VisionSample.blocked("MULTIPLE_AT_ENTRY");
                if(fault==Fault.COLOR)i.vision=VisionSample.blocked("COLOR_CONFLICT");
                if(fault==Fault.ENTRY_NOW && t-droppedAt>=40)m.entry=true;
                if(fault==Fault.BAD_CURRENT && t-droppedAt>=40)m.intakeAmps=Double.NaN;
                if(fault==Fault.REPLAY)i.vision=new VisionSample(t,droppedAt+1,1,false,true,false,0,30,-1,2,"REPLAY",.15,0,false);
            } else if(fault!=Fault.BLANK && (fault!=Fault.LOST_CELL || prev==null || !prev.mech.ready)) {
                i.vision=hive(t,p.alliance,0);
            }
            Command c=r.step(t,i);
            seen.add(c.state);seen.add(c.mech.state);
            if (c.halt && firstHalt.isEmpty())firstHalt=c.reason;
            if (c.tracking && r.control.pollenMode())trackTicks++;
            if(c.mech.feeding && (prev==null || !prev.mech.feeding)) {
                ok(prev!=null && prev.mech.ready && available,"new feed only from confirmed READY");
                delivered++;gateAt=t;available=false;
            }
            if(!available && c.mech.intake>0 && entryAt<0 && fault!=Fault.FROZEN_NEAR)entryAt=t;
            if (frozen) ok(!c.tracking && c.quiet(),"frozen approach or intake");
            if ((fault==Fault.ENTRY_NOW || fault==Fault.BAD_CURRENT) && droppedAt>0 && t>=droppedAt+40 && r.control.pollenMode())
                ok(c.quiet(),"same-tick pickup veto");
            if (fault==Fault.NO_INTAKE)
                ok(c.mech.intake==0 && c.mech.collected==0 && !c.mech.reserved && !r.control.pollenMode(),
                    "no pickup without intake");
            // With GATE_ONLY, a separately confirmed preload does not require the absent intake.
            if (fault==Fault.BLANK || fault==Fault.NO_GATE_BALL || (fault==Fault.NO_INTAKE && plan!=Plan.PRELOAD_PARK))
                ok(c.mech.gate==null && c.mech.leftTps==0 && c.mech.rightTps==0 && c.mech.intake==0,"ghost shot");
            prev=c;
            return c;
        }
        void full() {
            try {
                for(int t=0;t<=30100;t+=20)tick(t,20);
                ok(r.off() && !firstHalt.isEmpty(),"end");
            } catch (AssertionError e) {
                System.err.println(fault+" "+r.trace);
                throw e;
            }
        }
    }
    static void nominal() {
        for(Alliance a:new Alliance[]{Alliance.RED,Alliance.BLUE}) {
            for(Plan plan:Plan.values()) {
                Profile p=robot(); p.alliance=a;
                if(plan==Plan.LEAVE_PARK){
                    p.lane().tiles=4; p.lane().onboard=0;
                    p.cameraEnabled=false;p.mechanisms=new Mechanisms.Config();
                }
                Run run=new Run(p,plan,Fault.NONE);run.full();
                int shots=plan==Plan.CYCLE_PARK?2:plan==Plan.PRELOAD_PARK?1:0;
                Mechanisms.Output last=run.r.control.lastStatus();
                System.out.printf(Locale.ROOT,"%s %s %s x=%.2f new=%d exits=%d%n",
                        a,plan,run.firstHalt,run.x,last.collected,last.released);
                ok(run.delivered==shots && run.r.opens==shots && last.released==shots,"shot count "+run.seen);
                ok(last.collected==(shots==2?1:0),"pickup count");
                if(plan==Plan.HOLD)ok(run.r.prepares+run.r.writes==0,"hold");
                else ok(run.firstHalt.startsWith("ROUTE_COMPLETE") && Math.abs(run.x-p.lane().parkCm)<=1,"route");
            }
        }
    }
    static void autoFaults() {
        for(Fault f:Fault.values()) {
            if (f==Fault.NONE || f==Fault.STOP || f==Fault.JUMP)continue;
            Profile p=robot();
            Plan plan=f==Fault.LOST_POSE || f==Fault.BLOCKED || f==Fault.STALLED ? Plan.LEAVE_PARK:Plan.CYCLE_PARK;
            Run run=new Run(p,plan,f); run.full();
            Mechanisms.Output last=run.r.control.lastStatus();
            ok(run.delivered<=1 && last.collected==0,"extra cycle "+f);
            if(f==Fault.NO_EXIT)ok(last.fault && last.released==0 && run.r.opens==1,"missing exit");
            if(f==Fault.FROZEN || f==Fault.FROZEN_NEAR) ok(run.staleObserved>0 && run.trackTicks>0,"actually frozen");
            if(f==Fault.LOST_CELL || f==Fault.BLANK || f==Fault.NO_GATE_BALL)ok(run.r.opens==0,"stale/lost");
            if(f==Fault.NO_INTAKE)ok(run.r.prepares==0,"no intake prevents approach");
            if(f==Fault.COLOR || f==Fault.MULTIPLE)
                ok(run.firstHalt.equals("PICKUP_CONFLICT") && run.r.off(),"never park through a conflict");
            if(f==Fault.STALLED)ok(run.firstHalt.equals("NO_PROGRESS"),"stall");
            if(f==Fault.LOST_POSE || f==Fault.BLOCKED)ok(run.firstHalt.equals("LANE_UNSAFE"),"lane");
            System.out.printf("PASS %s %s new=%d exits=%d%n",f,run.firstHalt,last.collected,last.released);
        }
        Profile p=robot(); p.alliance=Alliance.BLUE;
        Run independent=new Run(p,Plan.PRELOAD_PARK,Fault.NO_INTAKE); independent.full();
        ok(independent.r.opens==1 && independent.r.control.lastStatus().released==1,"confirmed preload without intake");
        p.mechanisms.feeder=Mechanisms.Feeder.GATE_AND_INTAKE; p.mechanisms.pushMs=80; p.mechanisms.feedPower=.2;
        Run shared=new Run(p,Plan.PRELOAD_PARK,Fault.NO_INTAKE); shared.full();
        ok(shared.r.opens==0 && shared.r.prepares==0,"shared path without intake blocks preload");
        p=robot(); p.lane().parkSamples=0;
        ok(!Route.block(p,ports(p),Plan.CYCLE_PARK).isEmpty(),"no history");
        p=robot();p.lane().tiles=4;
        ok(!Route.block(p,ports(p),Plan.LEAVE_PARK).isEmpty(),"five assigned");
        p=robot();p.lane().cycleP95=27000;
        Run run=new Run(p,Plan.CYCLE_PARK,Fault.NONE); run.full();
        ok(run.r.opens==1 && run.firstHalt.startsWith("ROUTE_COMPLETE"),"skip marginal cycle");
        ok(!Route.budget(6000,3000,2500,500) && Route.budget(6001,3000,2500,500),"strict p95");
        ok(!Route.budget(30000,Integer.MAX_VALUE,6000,500),"overflow");
    }
    static void pickupProgress() {
        Profile p=robot();
        Run waiting=new Run(p,Plan.CYCLE_PARK,Fault.NONE);
        waiting.switchDelayMs=p.lane().stallMs+100;
        waiting.full();
        ok(waiting.r.opens==2 && waiting.firstHalt.startsWith("ROUTE_COMPLETE"),
                "waiting for camera counted as stalled drive");
        p=robot(); p.lane().stallMs=100;
        Run stalled=new Run(p,Plan.CYCLE_PARK,Fault.STALLED);
        stalled.switchDelayMs=200;
        stalled.full();
        ok(stalled.firstHalt.equals("NO_PROGRESS") && stalled.trackTicks>=5 && stalled.r.opens==1,
                "stalled pickup must stop after the first forward commands");
    }
    static void routeBudget() {
        Run baseline=new Run(robot(),Plan.CYCLE_PARK,Fault.NONE);
        int pickupStart=-1, fireAt=-1, collectAt=-1;
        for (int t=0;t<5000;t+=20) {
            Command c=baseline.tick(t,20);
            if (c.mech.feeding && fireAt<0) fireAt=t;
            if (baseline.r.control.pollenMode() && pickupStart<0) pickupStart=t;
            if (c.mech.intake>0) { collectAt=t; break; }
        }
        ok(fireAt>0 && pickupStart>fireAt && collectAt>pickupStart,"missing nominal action");
        for (boolean shot:new boolean[]{true,false}) for (boolean park:new boolean[]{true,false})
                for (int slack:new int[]{0,25}) {
            Profile p=robot();
            Lane l=p.lane();
            int first=shot?fireAt:collectAt;
            int latest=first+slack;
            if (park) {
                int duration=shot?p.mechanisms.exitTimeoutMs:p.mechanisms.maxCollectMs;
                l.parkP95=l.travelMs=30000-p.stopMarginMs-duration-latest;
                l.cycleP95=1000;
            } else if (shot) l.alignMs=latest-20; // CHECK enters PRELOAD on tick two
            else l.pickupMs=latest-pickupStart+p.mechanisms.maxCollectMs;
            Plan plan=shot?Plan.PRELOAD_PARK:Plan.CYCLE_PARK;
            Run run=new Run(p,plan,Fault.NONE);
            if (slack==0) {
                run.full();
                ok(run.r.opens==(shot?0:1) && run.r.control.lastStatus().collected==0
                        && run.firstHalt.startsWith("ROUTE_COMPLETE"),"late start consumed parking or phase time");
            } else {
                Command c=null;
                for (int t=0;t<=first;t+=20) c=run.tick(t,20);
                ok((shot?c.mech.feeding:c.mech.intake>0) && c.expiresMs==latest,
                        "first action missing lease "+shot+" "+park+" "+c.expiresMs+" expected "+latest);
                Rig delayed=new Rig(p,Mode.AUTO,plan);
                delayed.step(0,input(0));
                delayed.clock=latest;
                delayed.guard.apply(c);
                ok(delayed.guard.latched() && delayed.positions==0 && delayed.off(),"late physical write");
                // Once accepted on time, the stroke or entry may continue beyond the start cutoff.
                for (int t=first+20;t<=5000;t+=20) run.tick(t,20);
                ok(run.r.control.lastStatus().released>=1 && (shot || run.r.control.lastStatus().collected==1),
                        "start cutoff interrupted an accepted action");
            }
        }
    }
    static void time() {
        for(int t:new int[]{0,20,60,200,400,500,600,700,800,1000,1200,1500,1800,2300,29900,30000,30100}) {
            Run run=new Run(robot(),Plan.CYCLE_PARK,Fault.STOP);
            run.stopTime=t;run.full();ok(run.r.off(),"STOP "+t);
        }
        // Isolate the deadline from the loop-gap check by starting inside a full-duration TELEOP.
        for(int end:new int[]{119500,119900,120000,120800}) {
            Rig r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);r.traceIo=false;
            for(int t=0;t<119500;t+=100) {
                Inputs i=input(t);if(t>0)i.driver.forward=.8;
                r.step(t,i);
            }
            ok(r.step(end,input(end)).halt && r.off(),"tele deadline");
        }
        for(int end:new int[]{29900,30000,30700}) {
            Rig r=new Rig(robot(),Mode.AUTO,Plan.LEAVE_PARK);r.step(0,input(0));
            ok(r.step(end,input(end)).halt,"auto deadline jump");
        }
        Rig r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);r.step(0,input(0));r.step(20,input(20));
        ok(r.step(19,input(19)).halt,"clock rewind");
        r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);r.step(0,input(0));
        Inputs i=input(20); i.driver.turn=Double.NaN;ok(r.step(20,i).halt,"NaN");
    }
    static void tele() {
        for(int variant=0;variant<4;variant++) {
            Profile p=robot();p.allowManualPose=true;
            boolean manual=variant==1;
            if(manual) {p.mechanisms.ballSensor=false;p.mechanisms.manualBall=true;}
            Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD);
            boolean ready=false;
            int fired=-1;
            for(int t=0;t<=2000;t+=20) {
                Inputs i=input(t); Mechanisms.Input m=i.sensors;
                i.cameraAvailable=!manual;
                if(!manual) i.vision=hive(t,p.alliance,0);
                m.atGate=fired<0;
                if(t==360 && !manual) i.driver.up=true;
                if(t>=420) {
                    i.driver.y=true;
                    m.leftTicks=t;m.rightTicks=(int)Math.round(t*.9);
                    m.leftTps=1000;m.rightTps=900;
                    i.driver.left=manual;
                    i.driver.up=manual && t==660;
                    i.driver.x=t==440 || t>=740;
                }
                if(variant==2 && t==740)i.vision=VisionSample.none();
                if(variant==3 && t==740)i.driver.b=true;
                if(fired>=0 && t-fired<=80) {m.exit=true; m.home=false;}
                Command c=r.step(t,i);
                if(c.mech.ready)ready=true;
                if(c.mech.feeding && fired<0)fired=t;
                if(t<740)ok(r.opens==0,"early press queued");
            }
            ok(ready,"fixture never ready "+variant+" "+r.trace);
            ok(r.opens==(variant<2?1:0),"manual held/target lost "+variant+" "+r.trace);
            if(variant<2)ok(r.control.lastStatus().released==1,"one confirmed");
            Rig restart=new Rig(p,Mode.TELEOP,Plan.HOLD);restart.step(0,input(0));
            ok(!restart.step(20,input(20)).mech.exact,"no transfer");
        }
    }
    static void late() {
        for (int fireAt:new int[]{1260,1580,119480}) {
            Profile p=robot(); p.allowManualPose=true;
            if (fireAt==1260) {
                p.mechanisms.feeder=Mechanisms.Feeder.GATE_AND_INTAKE;
                p.mechanisms.pushMs=80;p.mechanisms.feedPower=.2;
            }
            Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD); r.traceIo=false;
            boolean ready=false;
            for(int t=0;t<=fireAt;t+=20) {
                Inputs i=input(t);
                i.cameraAvailable=fireAt>2000; i.sensors.atGate=true;
                if (i.cameraAvailable) i.vision=hive(t,p.alliance,0);
                i.driver.up=t==340;
                if (t>=420) {
                    i.driver.y=true; i.driver.left=!i.cameraAvailable;
                    i.sensors.leftTps=1000; i.sensors.rightTps=900;
                    i.sensors.leftTicks=t; i.sensors.rightTicks=(int)Math.round(t*.9);
                    i.driver.x=t==fireAt;
                }
                Command c=r.step(t,i);
                ready|=c.mech.ready;
                if(t==fireAt) ok(c.reason.equals("NO_STROKE_TIME"),"late refusal "+c.reason);
            }
            ok(ready && r.opens==0,"no time for stroke");
        }
    }
    static void pickup() {
        Profile p=robot(); Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD);
        for(int t=0;t<=900;t+=20) {
            Inputs i=input(t); i.driver.down=t==340;
            if(t>=400) { i.driver.rb=i.driver.right=true; i.vision=pollen(400,true); }
            if(t>=480 && t<620)i.sensors.entry=true;
            Command c=r.step(t,i);
            if(t==460)ok(c.mech.intake>0 && c.mech.reserved,"pickup armed");
            if(t>=560)ok(c.mech.intake==0,"stale stops intake");
        }
        ok(r.control.lastStatus().collected==1,"independent beam completion");
        p=robot(); Ports no=new Ports(p,(role,n)->role==Role.INTAKE?null:device(role.name()));
        r=new Rig(no,Mode.TELEOP,Plan.HOLD);
        for(int t=0;t<=2600;t+=20) {
            Inputs i=input(t);i.driver.down=t==340;i.driver.right=i.driver.rb=t>=400;
            if(t>=400)i.vision=pollen(400,true);
            Command c=r.step(t,i);
            ok(c.quiet() && c.mech.collected==0,"legacy stale missing intake");
        }
    }
    static void operator() {
        for(int variant=0;variant<3;variant++) {
            Profile p=robot();p.allowManualPose=true;
            p.mechanisms.ballSensor=false;p.mechanisms.manualBall=true;
            Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD);
            for(int t=0;t<=1140;t+=20) {
                Inputs i=input(t);i.cameraAvailable=false;
                if(t>=420) {
                    i.driver.left=i.driver.y=true;
                    i.sensors.leftTicks=t;i.sensors.rightTicks=(int)Math.round(t*.9);
                    i.sensors.leftTps=1000;i.sensors.rightTps=900;
                    i.driver.up=t==660;
                }
                r.step(t,i);
            }
            int t=1159;
            Inputs i=input(t);i.cameraAvailable=false;
            i.driver.left=i.driver.y=i.driver.x=true;
            i.driver.down=variant==1; i.driver.up=variant==2;
            i.sensors.leftTicks=t;i.sensors.rightTicks=(int)Math.round(t*.9);
            i.sensors.leftTps=1000;i.sensors.rightTps=900;
            Command c=r.control.step(t,i);
            if(variant==0) ok(c.mech.feeding && c.expiresMs==1160,"manual confirmation expiry");
            else ok(c.quiet() && !c.mech.ready,"conflicting observation");
            r.clock=1160;
            r.guard.apply(c);
            ok(r.positions==0 && r.off(),"stale confirmation reached wire");
        }
        Profile p=robot(); p.visualPickup=true;
        Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD);
        for(int t=0;t<=520;t+=20) {
            Inputs i=input(t);i.cameraAvailable=false;
            i.driver.down=t==340 || t==440;
            i.driver.rb=t>=400;
            i.driver.right=t>=400 && t!=440;
            Command c=r.step(t,i);
            if(t==420)ok(c.mech.intake>0,"manual pickup");
            if(t>=440)ok(c.quiet(),"no restart from held bumper");
        }
    }
    public static void main(String[] args) {
        nominal();autoFaults();pickupProgress();routeBudget();time();tele();late();pickup();operator();
        System.out.println("MatchTest PASS groups=9 checks="+checks);
    }
}

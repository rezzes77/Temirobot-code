package tests;

import org.firstinspires.ftc.teamcode.config.*;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.*;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import java.util.*;


/** Synthetic values live outside Android source sets. No access to hardware. */
public final class Rig implements OutputGuard.Sink, OutputGuard.Check, Session.Source {
    static long checks;
    static void ok(boolean condition,String why) {
        checks++; if (!condition) throw new AssertionError(why);
    }
    static Profile robot() {
        Profile p=Profile.unverified(); p.mechanisms=Fixture.configured();
        p.version="SIM"; p.layout=Layout.MECANUM; p.alliance=Alliance.RED;
        p.wheelEncoders=p.driveVerified=p.imuVerified=p.cameraEnabled=true; p.stillYawRate=1;
        p.driveLimit=.5; p.slewPerSec=5; p.yawToleranceDeg=3; p.rangeToleranceCm=1;
        for (Role role : Role.values()) p.confirm(role,role.name(),role==Role.FR?"ALT":"",role.name(),1);
        CameraConfig c=p.camera;
        c.calibrated=c.pollenCalibrated=true; c.fx=c.fy=550; c.cx=320; c.cy=240;
        c.cameraForwardCm=c.cameraLeftCm=c.yawDeg=c.pitchDownDeg=c.rollDeg=0;
        c.maxRangeCm=350; c.stopCm=50; c.reachCm=55; c.heightCm=20; c.intakeHalfWidthCm=5;
        for (Lane l : new Lane[]{p.red,p.blue}) {
            l.start=l==p.red ? "R1" : "B2"; l.partner="other";
            l.maximum=Plan.CYCLE_PARK; l.onboard=1; l.tiles=3; l.outsideControlled=0;
            l.placement=l.corridor=l.contactsClear=l.encoders=l.preloadPose=l.cycleVerified=true;
            l.ticksPerCm=20; l.parkCm=l==p.red?60:75; l.toleranceCm=1; l.power=.3;
            l.maxYawDeg=8; l.maxSlipCm=3; l.maxCmSec=130; l.obstacleCm=12; l.pickupLimitCm=25;
            l.travelMs=9000; l.stallMs=700; l.alignMs=3500; l.pickupMs=3000;
            l.parkP95=5300; l.cycleP95=6500; l.parkSamples=l.cycleSamples=20;
        }
        return p;
    }
    static Ports.Device device(String name) {
        return new Ports.Device(name.intern(),null,-1,name);
    }
    static Ports ports(Profile p) {
        return new Ports(p,(r,n)->device(n.equals("ALT")?"FR":n));
    }
    static VisionSample hive(long at, Alliance side, double angle) {
        return new VisionSample(at,at+1,1,true,false,true,angle,120,side==Alliance.BLUE?42:30,-1,"STABLE",0,0,false);
    }
    static VisionSample pollen(long at, boolean near) {
        return new VisionSample(at,at+1,1,false,true,false,0,near?52:85,-1,2,"POLLEN",near?0:.15,0,near);
    }
    static Inputs input(long at) {
        Inputs i=new Inputs();
        i.link=i.driver.linked=i.stationary=i.positionValid=i.cameraAvailable=true;
        i.driver.id=1;
        i.xCm=i.headingDeg=i.yawRate=0; i.obstacleCm=100;
        Mechanisms.Input m=i.sensors;
        m.sampleMs=at; m.entry=m.exit=m.atGate=false; m.home=true;
        m.leftTps=m.rightTps=0; m.intakeAmps=1;
        return i;
    }

    final Profile p;
    final Controller control;
    final OutputGuard guard;
    final Mode mode;
    long clock;
    Session session;
    java.util.function.LongSupplier liveClock;
    int writes, prepares, opens, zeros, positions, failAt=-1, failPrepare=-1, stopAt=-1;
    Role failZero;
    boolean allowed=true, badRead, released, wasOpen, checkingAfterStop;
    Inputs provided;
    final double[] power=new double[8];
    final ArrayDeque<String> trace=new ArrayDeque<>();
    boolean traceIo=true;
    public Rig(Profile p, Mode mode, Plan plan) { this(ports(p),mode,plan); }
    public Rig(Ports ports, Mode mode, Plan plan) {
        this.mode=mode; p=ports.p;
        control=new Controller(mode,ports,plan,0);
        guard=new OutputGuard(ports,this,this,mode==Mode.DRY || mode==Mode.INSPECT
            || !control.blocked().isEmpty(),mode==Mode.PORT ? p.benchRole : null,control.driveOnly());
    }
    void record(String operation) {
        if (!traceIo) return;
        trace.addLast(clock+" "+operation);
        if (trace.size()>60) trace.removeFirst();
    }
    @Override public void prepare(Role r,boolean velocity) {
        ok(!checkingAfterStop && allowed,"prepare after stop");
        prepares++;
        if (traceIo) record("init "+r);
        if (prepares==failPrepare) throw new IllegalStateException("setup");
    }
    @Override public void motor(Role r,double request,boolean velocity) {
        writes++;
        if (traceIo) record(r+" "+request+" "+velocity);
        if (request==0) { zeros++; if (r==failZero) throw new IllegalStateException("zero"); }
        else {
            ok(!checkingAfterStop && allowed,"new power after stop");
            ok((r.roller() && mode!=Mode.PORT)==velocity,"mode");
            ok(r!=Role.SPINNER,"unidentified spinner");
        }
        if (writes==failAt) throw new IllegalStateException("partial write");
        power[r.ordinal()]=request;
        if (writes==stopAt) allowed=false;
    }
    @Override public void position(double v) {
        ok(!checkingAfterStop && allowed,"servo after stop"); positions++;
        if (traceIo) record("gate "+v);
        if (v==p.mechanisms.open && !wasOpen) opens++;
        wasOpen=v==p.mechanisms.open;
    }
    @Override public boolean allowed() { return allowed; }
    @Override public long nowMs() { return liveClock==null ? clock : liveClock.getAsLong(); }
    @Override public Inputs read(long now) {
        if (badRead) throw new IllegalStateException("read");
        return provided;
    }
    @Override public void release() { ok(off(),"camera closed before stop"); released=true; }
    boolean off() { for (double x:power) if (x!=0) return false; return true; }
    Command step(long now,Inputs i) {
        clock=now;
        if (session!=null) {
            provided=i;
            Command c=session.tick(now);
            invariant(c,i);
            return c;
        }
        Command c=control.step(now,i);
        if (traceIo) record(c.state+"/"+c.mech.state+" "+c.reason);
        guard.apply(c);
        invariant(c,i);
        return c;
    }
    void invariant(Command c,Inputs i) {
        boolean dry=mode==Mode.INSPECT || mode==Mode.DRY || !control.blocked().isEmpty();
        if (dry) ok(prepares+writes+positions==0,"passive touched real hardware");
        if (c.halt || i.stop || checkingAfterStop) {
            ok(c.quiet() && off(),"STOP vector");
            checkingAfterStop=true;
        } else if (!dry) {
            ok(!guard.latched(),"unexpected latch "+guard.reason);
            for (Role r:Role.values()) if (r.motor()) {
                ok(Double.isFinite(c.demand(r)) && c.demand(r)==power[r.ordinal()],"wire != vector");
                if (!r.roller()) ok(Math.abs(c.demand(r))<=1,"power");
            }
        }
        Mechanisms.Output m=c.mech;
        ok(m.high<=4 && m.low>=0 && m.low<=m.high,"inventory");
        if (m.feeding) {
            ok(m.busy && !m.fault && m.leftTps>0 && m.rightTps>0 && i.sensors.poseOk && i.sensors.allianceOk,"feed lease");
            for(double wheel:c.wheels) ok(wheel==0,"feed moving");
        }
        if (m.intake>0 && !m.feeding) ok(m.reserved && i.sensors.safePickup && i.sensors.intakeOk,"intake without permission");
        if (c.tracking && !c.halt) ok(c.expiresMs<=i.vision.timeMs+p.camera.maxAgeMs && c.issuedMs<c.expiresMs,"vision lease");
    }
}

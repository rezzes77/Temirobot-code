package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.drive.Drive;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.scoring.GameMechanismInterface;
import org.firstinspires.ftc.teamcode.scoring.ShotTable;
import org.firstinspires.ftc.teamcode.vision.VisionSample;

/** Per START. State never crosses the AUTO to TELEOP boundary. No Android APIs. */
public final class Controller {
    public enum Mode { INSPECT, DRY, PORT, TELEOP, AUTO, NAMED, MANUAL, DUO }
    public static final int AUTO_MS=MatchTimer.AUTO_MS, TELEOP_MS=MatchTimer.TELEOP_MS;
    public static int periodMs(Mode mode) { return mode==Mode.AUTO ? AUTO_MS : TELEOP_MS; }
    private final Mode mode;
    private final boolean driveOnly;
    private final Ports ports;
    private final Profile p;
    private final Drive drive;
    private final PracticeControl practice;
    private final TeleOpManager crew;
    private final long start, deadline;
    private final GameMechanismInterface mechanisms;
    private final Route route;
    private final String blocked;
    private boolean armed, neutral, assist, field, lastLeft, lastUp, lastX, assistCancelled;
    private boolean finished;
    private int driverId=-1;
    private String haltReason;
    private long last, stillSince=-1, manualUntil=-1, jogAt=-1, epoch=-1, sequence=-1, capture=-1, mustFollow=-1;
    private final Role selected;
    private Mechanisms.Output prior=new Mechanisms.Output();
    private Layout preview=Layout.DIFFERENTIAL_4;

    public Controller(Mode mode, Ports ports, Plan plan, long now) {
        this(mode,ports,plan,now,CrewMap.STANDARD);
    }
    public Controller(Mode mode, Ports ports, Plan plan, long now,CrewMap keys) {
        this.mode=mode; this.ports=ports; this.p=ports.p; start=last=now;
        deadline=start+periodMs(mode)-p.stopMarginMs;
        drive=new Drive(p);
        practice=mode==Mode.MANUAL || mode==Mode.DUO ? new PracticeControl(ports,drive) : null;
        crew=mode==Mode.DUO && p.duoByName ? new TeleOpManager(p,practice,keys) : null;
        field=p.fieldRelative;
        selected=p.benchRole;
        boolean auto=mode==Mode.AUTO;
        driveOnly=mode==Mode.NAMED || (auto && plan==Plan.LEAVE_PARK);
        route=auto ? new Route(p,plan,start) : null;
        mechanisms=new Mechanisms(p.mechanisms,auto ? p.lane().onboard : -1,auto ? p.lane().outsideControlled : -1);
        blocked=block(plan);
    }
    public boolean driveOnly() { return driveOnly; }
    public int driverId() { return crew==null ? driverId : crew.driver(); }
    public TeleOpManager crew() { return crew; }
    public boolean manualGateEnabled() { return practice!=null && practice.gateEnabled(); }
    void clearDriveRamp() { drive.clearRamp(); }
    void manualVeto() {
        if (crew!=null) {
            crew.veto();
            prior.source="LIVE_VETO";
            prior.exact=false; prior.low=0; prior.high=BioBuzz.CAPACITY;
        }
        else if (practice!=null) practice.interrupt();
    }
    public String blocked() { return blocked; }
    public boolean pollenMode() { return route != null && route.pollenMode(); }
    public Mechanisms.Output lastStatus() { return prior; }
    private String block(Plan plan) {
        if (mode==Mode.INSPECT) return "READ_ONLY";
        if (p.wheelsByName != (mode==Mode.NAMED || mode==Mode.MANUAL || mode==Mode.DUO)
                || p.manualByName != (mode==Mode.MANUAL || mode==Mode.DUO)
                || p.duoByName != (mode==Mode.DUO)) return "PROFILE_MODE";
        if (!p.timesOk()) return "TIMING";
        if (mode==Mode.DRY) return "";
        if (!ports.conflict.isEmpty()) return ports.conflict;
        if (mode==Mode.AUTO) return Route.block(p,ports,plan);
        if (mode==Mode.PORT) return p.benchOk() ? ports.block(selected) : "BENCH_LOCK";
        return ports.driveBlock();
    }
    private Command halt(Command out, String reason) {
        finished=true; haltReason=reason; drive.reset();
        return out.stop(reason);
    }
    private boolean fresh(long now, VisionSample v) {
        if (v.timeMs <= mustFollow || v.timeMs <= 0 || v.timeMs>now || now-v.timeMs>=p.camera.maxAgeMs
            || v.sequence<=0 || v.epoch<0 || v.epoch<epoch) return false;
        if (epoch==v.epoch) {
            if (v.sequence<sequence || (v.sequence==sequence && v.timeMs!=capture)
                || (v.sequence>sequence && v.timeMs<=capture)) return false;
        } else if (v.timeMs<=capture) return false;
        sequence=v.sequence; epoch=v.epoch; capture=v.timeMs;
        return true;
    }
    private boolean ours(int id) {
        return (p.alliance==Alliance.RED && (id==30 || id==34))
            || (p.alliance==Alliance.BLUE && (id==38 || id==42));
    }
    private boolean pose(VisionSample v) {
        Mechanisms.Config c=p.mechanisms;
        ShotTable.Row chosen=ShotTable.choose(c.tested,c.chosenCm);
        return chosen!=null && chosen==ShotTable.choose(c.tested,v.rangeCm)
            && p.yawToleranceDeg>0 && p.yawToleranceDeg<=10 && p.rangeToleranceCm>=0 && p.rangeToleranceCm<=20
            && Math.abs(v.bearingDeg)<=p.yawToleranceDeg && Math.abs(v.rangeCm-c.chosenCm)<=p.rangeToleranceCm;
    }

    private boolean expired(long now) {
        return now>=deadline || now<last || now-last>p.maxTickMs || now<start;
    }
    // A cycle that is already too late must not wait on another read from the Hub.
    Command beforeRead(long now) {
        if (finished) return new Command(now).stop(haltReason);
        return expired(now) ? halt(new Command(now),"DEADLINE_OR_GAP") : null;
    }
    public Command step(long now, Inputs in) {
        Command out=new Command(now);
        long dt=now-last;
        if (finished) return out.stop(haltReason);
        if (in.stop) return halt(out,"STOP");
        if (!blocked.isEmpty()) return halt(out,blocked);
        if (!in.link) return halt(out,"LINK");
        if (in.assignedPadLost) return halt(out,"PAD_CHANGED");
        if (expired(now)) return halt(out,"DEADLINE_OR_GAP");
        last=now;
        boolean auto=mode==Mode.AUTO;
        Pad g=in.driver;
        if (crew!=null) {
            out.expiresMs=Math.min(deadline,now+p.leaseMs);
            crew.step(now,dt,deadline,in,out);
            if (out.halt) return halt(out,out.reason);
            prior=out.mech;
            return out;
        }
        if (p.wheelsByName && driverId<0 && !g.linked) {
            out.reason="ASSIGN_GP1";
            return out;
        }
        if (!auto && !g.valid()) return halt(out,"PAD");
        if (mode==Mode.TELEOP || mode==Mode.PORT) {
            if (g.id<0 || (driverId>=0 && g.id!=driverId)) return halt(out,"PAD_CHANGED");
            if (driverId<0 && g.neutral(p.deadband)) driverId=g.id;
        }
        out.expiresMs=Math.min(deadline, now+p.leaseMs);
        if (mode==Mode.NAMED) return namedDrive(dt,g,out);
        if (mode==Mode.MANUAL) {
            if (g.id<0 || (driverId>=0 && g.id!=driverId)) return halt(out,"PAD_CHANGED");
            if (driverId<0 && g.neutral(p.deadband)) driverId=g.id;
            return practice.step(now,dt,deadline,g,out);
        }
        out.simulated=mode==Mode.DRY;
        out.bench=mode==Mode.PORT ? selected : null;
        if (!armed || !neutral) {
            neutral=auto || g.neutral(p.deadband);
            if (neutral) { out.authorized=true; armed=true; stillSince=-1; }
            out.reason=neutral ? "ARMED_ZERO" : "RELEASE_ALL";
            return out;
        }
        out.authorized=true;
        if (mode==Mode.PORT) return jog(now,g,out);
        if (!auto && field && !Double.isFinite(in.headingDeg)) {
            field=false; neutral=false; drive.reset(); manualUntil=-1;
            in.sensors.cancel=true; out.reason="IMU_LOST_RELEASE"; out.authorized=false;
            // STOP this stroke, even if the driver attempts to remain stationary.
            if (prior.busy) return halt(out,"IMU_LOST");
            mechanisms.step(now, in.sensors);
            return out;
        }
        if (driveOnly) {
            route.step(now,AUTO_MS-(now-start),in,out,prior,false,false,false);
            if (out.halt) return halt(out,out.reason);
            prior=out.mech;
            prior.low=prior.high=p.lane().onboard+p.lane().outsideControlled;
            prior.source="START_ONLY";
            return out;
        }
        VisionSample v=in.vision;
        boolean usable=fresh(now,v) && in.cameraAvailable && p.cameraEnabled && ports.ok(Role.CAMERA)
                && Double.isFinite(v.bearingDeg) && v.rangeCm>0 && v.rangeCm<=p.camera.maxRangeCm;
        boolean cell=usable && v.cellStable && !v.pollenStable && ours(v.cellId) && p.camera.hiveOk()
                && Math.abs(in.yawRate)<=p.camera.maxYawRateDegSec;
        boolean pollen=usable && v.pollenStable && !v.cellStable && !v.intakeBlocked && v.trackId>=0
                && p.camera.pollenOk() && v.chaseForward>=0 && v.chaseForward<=p.camera.maxForward
                && Math.abs(v.chaseTurn)<=p.camera.maxTurn;
        Mechanisms.Input m=in.sensors;
        m.auto=auto;
        m.intakeOk=ports.intake(); m.rollersOk=ports.rollers(); m.gateOk=ports.feed();
        m.allianceOk=p.alliance==Alliance.RED || p.alliance==Alliance.BLUE;
        if (!in.stationary) stillSince=-1;
        else if (stillSince<0) stillSince=now;
        m.stationary=in.stationary && stillSince>=0 && now-stillSince>=p.settledMs;
        if (auto) {
            route.step(now,AUTO_MS-(now-start),in,out,prior,cell,pollen,cell && pose(v));
            if (out.halt) return halt(out,out.reason);
        } else {
            manual(now,dt,in,out,cell,pollen);
        }
        boolean moving=false;
        for (double value : out.wheels) if (value!=0) moving=true;
        if (moving) { stillSince=-1; m.poseOk=m.stationary=false; manualUntil=-1; }
        if (prior.busy && moving) return halt(out,"MOTION_DURING_FEED");
        if (m.fire && !prior.busy) {
            // Each independent phase transition can consume a further controller interval.
            long contact=(long)p.mechanisms.openMs+p.mechanisms.pushMs+(p.mechanisms.pushMs>0 ? 2L : 1L)*p.maxTickMs;
            long latest=deadline-p.mechanisms.exitTimeoutMs;
            if (manualUntil>now) latest=Math.min(latest,manualUntil-contact);
            if (now>=latest) { m.fire=false; out.reason="NO_STROKE_TIME"; }
            else out.expiresMs=Math.min(out.expiresMs,latest);
        }
        Mechanisms.Output result=mechanisms.step(now,m);
        out.mech=result;
        out.manualPose=result.feeding && manualUntil>now;
        out.expiresMs=Math.min(out.expiresMs,result.confirmUntil);
        if (prior.busy && !result.busy) {
            out.afterFeed=true; mustFollow=now; manualUntil=-1;
        }
        prior=result;
        if (result.fault) return halt(out,result.reason);
        if (result.busy) { drive.reset(); out.wheels=new double[4]; }
        if (auto && route.pollenMode() && (!result.canCollect
                || !(m.intakeAmps>=0 && m.intakeAmps<p.mechanisms.jamAmps)))
            out.wheels=new double[4];
        if (out.tracking) out.expiresMs=Math.min(out.expiresMs,v.timeMs+p.camera.maxAgeMs);
        if (result.busy || result.intake!=0 || result.leftTps!=0) {
            out.expiresMs=Math.min(out.expiresMs,m.sampleMs+p.mechanisms.maxSampleMs);
            if (result.feeding && manualUntil>now) out.expiresMs=Math.min(out.expiresMs,manualUntil);
        }
        if (out.expiresMs<=now) return halt(out,"EXPIRED");
        if (out.reason.isEmpty()) out.reason=result.reason;
        return out;
    }

    /** Explicit hold-to-drive. A held bumper at START or an off-centre press cannot start motion. */
    private Command namedDrive(long dt, Pad g, Command out) {
        if (g.id<0 || (driverId>=0 && g.id!=driverId)) return halt(out,"PAD_CHANGED");
        if (!g.rb || g.b) {
            drive.reset();
            armed=false;
            neutral=g.neutral(p.deadband);
            if (neutral) driverId=g.id;
            out.reason=neutral ? "PRESS_RB" : "RELEASE_ALL";
            return out;
        }
        if (!armed) {
            if (!neutral || Math.abs(g.forward)>p.deadband || Math.abs(g.strafe)>p.deadband
                    || Math.abs(g.turn)>p.deadband) {
                neutral=false;
                out.reason="RELEASE_ALL";
                return out;
            }
            armed=out.authorized=true;
            out.reason="ARMED_ZERO";
            return out;
        }
        // MyAmircode: L=stickX-stickY, R=stickX+stickY. Pads negates both axes.
        // The two-side mixer computes L=x-yaw, R=x+yaw before SDK direction flags.
        out.authorized=true;
        out.wheels=drive.manual(-g.strafe,0,-g.forward,g.lt,0,dt,false);
        out.state="DRIVE";
        out.reason="HOLD_RB";
        return out;
    }

    private void manual(long now, long dt, Inputs in, Command out, boolean cell, boolean pollen) {
        Pad g=in.driver;
        Mechanisms.Input m=in.sensors;
        if (g.b) {
            drive.reset(); neutral=false; assist=false; manualUntil=-1;
            m.cancel=true; out.reason="CANCEL"; return;
        }
        if (!g.a) assistCancelled=false;
        if (g.a && Math.abs(g.turn)>p.deadband) assistCancelled=true;
        boolean use=g.a && !assistCancelled && cell;
        if (use!=assist) { drive.reset(); assist=use; }
        double yaw=use ? Drive.clamp(in.vision.bearingDeg*.015,.3) : g.turn;
        if (use && Math.abs(in.vision.bearingDeg)<=p.yawToleranceDeg) yaw=0;
        out.tracking=use;
        out.state=use ? "ASSIST" : field ? "FIELD" : "ROBOT";
        if (mode==Mode.DRY && !p.driveOk()) {
            if (g.left) preview=Layout.DIFFERENTIAL_4;
            else if (g.right) preview=Layout.MECANUM;
            out.state="SIM "+preview;
            out.wheels=Drive.mix(preview,g.forward,g.strafe,g.turn);
            out.reason=ports.driveBlock();
        } else {
            out.wheels=drive.manual(g.forward,g.strafe,yaw,g.lt,field ? in.headingDeg : 0,dt,use);
        }
        m.collect=g.rb; m.reverse=g.lb; m.spin=g.y; m.fire=g.x && !lastX;
        m.confirmBall=g.up && !lastUp; m.confirmEmpty=g.down;
        if (g.up && g.down) m.cancel=true;
        if (g.left && !lastLeft && p.allowManualPose && !in.cameraAvailable && m.stationary
                && m.spin && !m.fire && !prior.busy && !g.a && !g.rb && !g.lb)
            manualUntil=now+p.manualPoseMs;
        if (!g.left || !m.stationary || !m.spin || g.a || in.cameraAvailable || m.cancel || g.rb || g.lb)
            manualUntil=-1;
        m.poseOk=m.stationary && ((cell && pose(in.vision)) || now<manualUntil);
        m.safePickup=(g.right && pollen && in.vision.intakeRange) || (!in.cameraAvailable && p.visualPickup && g.right);
        out.tracking|=(cell && m.poseOk && m.spin) || (m.collect && pollen);
        lastX=g.x; lastUp=g.up; lastLeft=g.left;
    }
    private Command jog(long now, Pad g, Command out) {
        out.state="PORT "+selected;
        if (selected!=p.benchRole || g.b || g.left || g.right || g.up || g.down) return halt(out,"BENCH_STOP");
        if (g.rt<.8 || !g.rb) {
            if (jogAt>=0) return halt(out,"RELEASED");
            out.reason="HOLD_RB_RT";
            return out;
        }
        if (jogAt<0) jogAt=now;
        if (now-jogAt>=p.benchMs) return halt(out,"PULSE_DONE");
        out.expiresMs=Math.min(out.expiresMs,jogAt+p.benchMs);
        if (selected==Role.GATE) out.mech.gate=p.benchServoTo;
        else out.jog=p.benchPower;
        return out;
    }
}

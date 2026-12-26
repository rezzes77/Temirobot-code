package org.firstinspires.ftc.teamcode.core;

import java.util.EnumSet;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command.Manual;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/** All actuator writes including the first mode change and emergency zero pass through this boundary. */
public final class OutputGuard {
    public interface Sink {
        void prepare(Role r, boolean velocity);
        void motor(Role r, double request, boolean velocity);
        void position(double v);
    }
    public interface Check {
        boolean allowed(); // fresh DS, STOP, current owner
        long nowMs();
        default boolean permits(Command c) { return true; }
        default boolean sameStick() { return true; }
        // Duo must supply live revalidation of BOTH gamepads. A default check cannot arm it.
        default boolean permitsDuo(Command c) { return false; }
        default boolean held(Role r) { return true; }
    }
    private final Ports ports;
    private final Profile p;
    private final Sink sink;
    private final Check check;
    private final boolean passive, driveOnly;
    private final Role bench;
    private final EnumSet<Role> motors = EnumSet.noneOf(Role.class);
    private boolean armed, latched, waitForRelease;
    private boolean manualArmed, gateEnabled, gateOpen, used;
    private long spinAt=-1, openAt=-1;
    private int transfers;
    public String reason = "";
    public int zeroFailures;

    public OutputGuard(Ports ports, Sink sink, Check check, boolean passive, Role bench) {
        this(ports,sink,check,passive,bench,false);
    }
    public OutputGuard(Ports ports, Sink sink, Check check, boolean passive, Role bench, boolean driveOnly) {
        this.driveOnly = driveOnly;
        this.ports = ports; this.p = ports.p; this.sink = sink; this.check = check;
        this.passive = passive; this.bench = bench;
        if (passive || !ports.conflict.isEmpty() || !p.timesOk()) return;
        if (bench != null) {
            if (p.benchOk() && bench == p.benchRole && ports.ok(bench) && bench.motor()) motors.add(bench);
            return;
        }
        if (ports.driveBlock().isEmpty()) for (Role r : Role.values()) if (ports.uses(r)) motors.add(r);
        if (driveOnly) return;
        if (ports.intake()) motors.add(Role.INTAKE);
        if (ports.rollers()) { motors.add(Role.LEFT); motors.add(Role.RIGHT); }
    }
    public boolean latched() { return latched; }
    private boolean current(Command c,long now) {
        long age=now-c.issuedMs;
        return c.issuedMs<=now && now<c.expiresMs && age>=0 && age<p.leaseMs;
    }
    private boolean deny(Command c,String failure,String kind) {
        stop(failure);
        // No extra read of the pad, clock or hardware for diagnostics. Format only after STOP.
        c.cutDetail=kind+"_"+transfers;
        return false;
    }
    private boolean fresh(Command c,String failure) {
        long now=check.nowMs();
        if (current(c,now)) return true;
        stop(failure);
        long age=now-c.issuedMs,window=Math.min(p.leaseMs,c.expiresMs-c.issuedMs);
        c.cutDetail=(now<c.issuedMs || age<0 ? "CLOCK" : "LEASE")+"_"+age+"_"+window+"_"+transfers;
        return false;
    }
    private boolean canWrite(Command c, String failure) {
        if (latched || c.halt || !c.authorized || c.simulated) return deny(c,failure,"BLOCK");
        if (!fresh(c,failure)) return false;
        if (bench!=null && !c.quiet() && !check.held(bench)) return deny(c,failure,"HOLD");
        boolean permitted=!waitForRelease && check.permits(c) && (!p.duoByName || check.permitsDuo(c));
        boolean changed=permitted && p.wheelsByName && !p.duoByName && c.hasWheelPower() && !check.sameStick();
        // Access to a live pad or DS can itself span the deadline. Sample the clock last.
        if (!check.allowed()) return deny(c,failure,"LIVE");
        if (!fresh(c,failure)) return false;
        if (permitted && !changed) return true;
        if (changed && !p.manualByName) {
            // In Drive alone RB still authorizes a fresh sample. Discard any partial ramp.
            if (armed) zero();
            java.util.Arrays.fill(c.wheels,0);
            c.driveSuperseded=true;
            c.authorized=false;
            c.reason="STICK_CHANGED";
            return false;
        }
        if (!p.wheelsByName) return deny(c,failure,"VETO");
        // An input can change between two hardware writes. Cancel this whole vector.
        if (!waitForRelease && armed) zero();
        if (p.manualByName) {
            c.manualVeto=true;
            spinAt=-1;
            manualArmed=gateEnabled=false;
            if (gateOpen && !latched && check.allowed() && current(c,check.nowMs())) {
                sink.position(Profile.MANUAL_HOME);
                gateOpen=false;
            }
            c.mech=new Mechanisms.Output();
            c.manual=Manual.NONE;
        } else waitForRelease=true;
        c.authorized=false;
        c.reason=p.manualByName ? "RELEASE_THEN_A" : "RELEASE_ALL";
        java.util.Arrays.fill(c.wheels,0);
        return false;
    }
    /** A named manual power command cannot be interpreted as match velocity or a bench pulse. */
    private boolean manualEnvelope(Command c) {
        Mechanisms.Output m=c.mech;
        if (driveOnly || bench!=null || !ports.driveBlock().isEmpty() || m.fault || m.busy
                || m.feeding || m.leftTps!=0 || m.rightTps!=0 || c.tracking || c.manual==null) return false;
        if (c.manual==Manual.ARM) {
            if (m.gate!=null || gateOpen) return false;
        } else if (!manualArmed && !c.quiet()) return false;
        if (c.manual==Manual.HOME && (gateEnabled || !ports.feed() || m.gate==null
                || m.gate!=Profile.MANUAL_HOME)) return false;
        for (double v:c.wheels) if (!Double.isFinite(v) || Math.abs(v)>p.driveLimit
                || (v!=0 && (c.manual!=Manual.NONE || m.gate!=null))) return false;
        if (m.intake!=0 && (!ports.intake() || c.manual!=Manual.NONE
                || (m.intake!=Profile.MANUAL_IN && m.intake!=Profile.MANUAL_OUT))) return false;
        if (c.spinning() && (!gateEnabled || !ports.feed())) return false;
        if (c.manual==Manual.OPEN) {
            return m.gate!=null && m.gate==Profile.MANUAL_OPEN && spinAt>=0
                    && c.issuedMs-spinAt>=Profile.MANUAL_X_LOCK_MS
                    && (!used || (gateOpen && c.issuedMs-openAt<Profile.MANUAL_OPEN_LIMIT_MS));
        }
        if (gateOpen && (m.gate==null || m.intake!=0)) return false;
        return m.gate==null || (ports.feed() && m.gate==Profile.MANUAL_HOME
                && (c.manual==Manual.HOME || gateOpen));
    }
    private boolean envelope(Command c) {
        if (!ports.conflict.isEmpty() || !p.timesOk() || c.bench != bench) return false;
        if (bench != null) {
            if (!p.benchOk() || !ports.ok(bench) || p.benchRole != bench) return false;
            if (bench.motor() && c.jog != 0 && c.jog != p.benchPower) return false;
            if (bench == Role.GATE && c.mech.gate != null && c.mech.gate != p.benchServoTo) return false;
            if (bench != Role.GATE && c.mech.gate != null) return false;
        } else if (c.jog != 0) return false;
        if (p.manualByName) return manualEnvelope(c);
        if (c.manual!=Manual.NONE) return false;
        for (Role r : Role.values()) if (r.motor()) {
            double v = c.demand(r);
            if (!Double.isFinite(v) || (v != 0 && !motors.contains(r))) return false;
            if (r.roller() && bench == null) {
                if (v != 0 && v != (r == Role.LEFT ? p.mechanisms.leftTarget() : p.mechanisms.rightTarget())) return false;
            } else if (Math.abs(v) > (r.wheel() && bench == null ? p.driveLimit : 1)) return false;
        }
        if (bench != null) return true;
        Mechanisms.Output m = c.mech;
        if (driveOnly && (m.gate!=null || m.feeding || m.busy)) return false;
        if (m.fault || (m.leftTps == 0) != (m.rightTps == 0)) return false;
        if (m.feeding && (!m.busy || m.gate==null || m.gate!=p.mechanisms.open || !ports.feed())) return false;
        if (m.busy) {
            if (!ports.feed() || m.leftTps<=0 || m.rightTps<=0) return false;
            for (double v : c.wheels) if (v!=0) return false;
        }
        if (m.intake!=0 && m.leftTps!=0 && (!m.feeding || m.intake!=p.mechanisms.feedPower
                || p.mechanisms.feeder!=Mechanisms.Feeder.GATE_AND_INTAKE)) return false;
        if (m.intake != 0 && m.intake != p.mechanisms.inPower && m.intake != p.mechanisms.outPower
                && !(m.feeding && m.intake == p.mechanisms.feedPower)) return false;
        if (m.gate != null) {
            if (!ports.feed() || !m.busy || !Double.isFinite(m.gate)) return false;
            if (m.gate != p.mechanisms.closed &&
                    (m.gate != p.mechanisms.open || !m.feeding || m.leftTps <= 0 || m.rightTps <= 0)) return false;
            for (double v : c.wheels) if (v != 0) return false;
        }
        return true;
    }

    public void apply(Command c) {
        if (passive || latched) return;
        transfers=0;
        try {
            if (c.halt) { stop(c.reason); return; }
            if (!c.authorized) { waitForRelease=false; if (armed) zero(); return; }
            if (!envelope(c)) { stop("OUTPUT_PROFILE"); return; }
            if (!canWrite(c,"STALE_OR_STOP")) return;
            if (!armed) {
                if (!c.quiet()) { stop("NEUTRAL_FIRST"); return; }
                armed = true;
                for (Role r : motors) {
                    if (!canWrite(c,"INIT_EXPIRED")) { stop("INIT_INTERRUPTED"); return; }
                    sink.prepare(r, r.roller() && bench == null && !p.manualByName);
                    transfers++;
                }
                if (!canWrite(c,"INIT_EXPIRED")) stop("INIT_INTERRUPTED");
                return;
            }
            for (Role r : motors) {
                if (!canWrite(c,"STALE_OR_STOP")) return;
                double value = c.demand(r);
                sink.motor(r, value, r.roller() && bench == null && !p.manualByName && value != 0);
                transfers++;
            }
            if (c.mech.gate != null && !(gateOpen && c.manual==Manual.OPEN)) {
                if (!canWrite(c,"STALE_OR_STOP")) return;
                sink.position(c.mech.gate);
                transfers++;
                if (p.manualByName) {
                    gateOpen=c.manual==Manual.OPEN;
                    if (gateOpen) { used=true; openAt=c.issuedMs; }
                }
            }
            if (!canWrite(c,"STOP_AFTER_WRITE")) return;
            if (p.manualByName) {
                if (c.manual==Manual.ARM) { manualArmed=true; gateEnabled=false; }
                if (c.manual==Manual.HOME) gateEnabled=true;
                if (c.manualDisarm) manualArmed=gateEnabled=false;
                if (!c.spinning()) { spinAt=-1; used=false; }
                else if (spinAt<0) spinAt=c.issuedMs;
            }
        } catch (RuntimeException failed) {
            stop("WRITE_" + failed.getClass().getSimpleName());
        }
    }
    private void zero() {
        for (Role r : motors) {
            try { sink.motor(r, 0, false); }
            catch (RuntimeException failed) { zeroFailures++; latched = true; reason = "ZERO_FAILED_" + r; }
        }
    }
    public void stop(String why) {
        if (!latched) reason = why;
        latched = true;
        if (armed && !passive) zero(); // independent attempts. Never home a servo on STOP.
    }
}

package org.firstinspires.ftc.teamcode.core;

import java.util.EnumSet;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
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
    private boolean canWrite(Command c, String failure) {
        long now = check.nowMs();
        if (latched || c.halt || !c.authorized || c.simulated || c.issuedMs>now
                || now>=c.expiresMs || now-c.issuedMs>=p.leaseMs || !check.allowed()
                || (bench!=null && !c.quiet() && !check.held(bench))) {
            stop(failure);
            return false;
        }
        if (!waitForRelease && check.permits(c)) return true;
        if (!p.wheelsByName) { stop(failure); return false; }
        // A bumper release can arrive between two motor writes. Zero all wheels
        // immediately and require a fresh, disarmed controller sample before retry.
        if (!waitForRelease && armed) zero();
        waitForRelease=true;
        c.authorized=false;
        c.reason="RELEASE_ALL";
        java.util.Arrays.fill(c.wheels,0);
        return false;
    }
    private boolean envelope(Command c) {
        if (!ports.conflict.isEmpty() || !p.timesOk() || c.bench != bench) return false;
        if (bench != null) {
            if (!p.benchOk() || !ports.ok(bench) || p.benchRole != bench) return false;
            if (bench.motor() && c.jog != 0 && c.jog != p.benchPower) return false;
            if (bench == Role.GATE && c.mech.gate != null && c.mech.gate != p.benchServoTo) return false;
            if (bench != Role.GATE && c.mech.gate != null) return false;
        } else if (c.jog != 0) return false;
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
        try {
            if (c.halt) { stop(c.reason); return; }
            if (!c.authorized) { waitForRelease=false; if (armed) zero(); return; }
            if (!envelope(c)) { stop("OUTPUT_PROFILE"); return; }
            if (!canWrite(c,"STALE_OR_STOP")) return;
            if (!armed) {
                if (!c.quiet()) { stop("NEUTRAL_FIRST"); return; }
                armed = true;
                for (Role r : motors) {
                    if (!canWrite(c,"INIT_EXPIRED")) return;
                    sink.prepare(r, r.roller() && bench == null);
                }
                return;
            }
            for (Role r : motors) {
                if (!canWrite(c,"STALE_OR_STOP")) return;
                double value = c.demand(r);
                sink.motor(r, value, r.roller() && bench == null && value != 0);
            }
            if (c.mech.gate != null) {
                if (!canWrite(c,"STALE_OR_STOP")) return;
                sink.position(c.mech.gate);
            }
            canWrite(c,"STOP_AFTER_WRITE");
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

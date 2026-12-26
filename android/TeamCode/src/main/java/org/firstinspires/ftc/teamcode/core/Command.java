package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/** A short lease on a complete output vector. No null-to-zero conversion for the servo. */
public final class Command {
    /** Manual and Duo use fixed power. Never put an open-loop fraction in a velocity field. */
    public enum Manual { NONE, ARM, HOME, SPIN, OPEN }
    public Manual manual=Manual.NONE;
    public boolean manualVeto, manualDisarm;
    boolean driveSuperseded;
    public boolean spinning() { return manual==Manual.SPIN || manual==Manual.OPEN; }
    public final long issuedMs;
    public long expiresMs;
    public boolean halt, simulated, authorized, tracking, afterFeed, manualPose;
    public double[] wheels = new double[4];
    public Mechanisms.Output mech = new Mechanisms.Output();
    public String state = "WAIT", reason = "";
    /** Populated only after a guard rejection and the emergency zero attempts. */
    public String cutDetail = "";
    public Role bench;
    public double jog;
    public Command(long now) { issuedMs = expiresMs = now; }
    public Command stop(String why) {
        halt = true; authorized = false; reason = why; wheels = new double[4];
        mech = new Mechanisms.Output(); jog = 0; bench = null; manual=Manual.NONE;
        return this;
    }
    public boolean hasWheelPower() {
        for (double v : wheels) if (v != 0) return true;
        return false;
    }
    public boolean quiet() {
        return !hasWheelPower() && manual==Manual.NONE && jog == 0 && mech.intake == 0
                && mech.leftTps == 0 && mech.rightTps == 0 && mech.gate == null;
    }
    public double demand(Role r) {
        if (r == bench) return jog;
        if (r.wheel()) return wheels[r.ordinal()];
        if (r == Role.INTAKE) return mech.intake;
        if (r == Role.LEFT) return spinning() ? Profile.MANUAL_LEFT : mech.leftTps;
        if (r == Role.RIGHT) return spinning() ? Profile.MANUAL_RIGHT : mech.rightTps;
        return 0;
    }
}

package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.core.Command.Manual;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.drive.Drive;
import static org.firstinspires.ftc.teamcode.config.Profile.*;

/** Driver-supervised MyAmircode practice. No sensor, inventory or speed claims. */
final class PracticeControl {
    enum Stage { NEUTRAL, CONFIRM, RELEASE, RUN }
    Stage stage() { return stage; }
    private Stage stage=Stage.NEUTRAL;
    private final Ports ports;
    private final Profile p;
    private final Drive drive;
    private long intakeAt=-1, spinAt=-1, openedAt=-1;
    private boolean reverse, lastX, used, open, gateEnabled, canHome;

    PracticeControl(Ports ports,Drive drive) {
        this.ports=ports; this.p=ports.p; this.drive=drive;
    }
    void interrupt() {
        stage=Stage.NEUTRAL;
        gateEnabled=false;
        clear();
    }
    boolean gateEnabled() { return gateEnabled; }
    private void clear() {
        drive.reset();
        intakeAt=spinAt=openedAt=-1;
        used=lastX=open=canHome=false;
    }
    private Command idle(Command c,String reason,boolean disarm) {
        if (open) c.mech.gate=MANUAL_HOME;
        clear();
        if (disarm) gateEnabled=false;
        c.manualDisarm=disarm;
        stage=disarm ? Stage.NEUTRAL : Stage.RELEASE;
        c.reason=reason;
        return c;
    }
    private boolean centered(Pad g) {
        return Math.abs(g.forward)<=p.deadband && Math.abs(g.strafe)<=p.deadband
                && Math.abs(g.turn)<=p.deadband;
    }
    Command step(long now,long dt,long deadline,Pad g,Command c) {
        c.state="MANUAL";
        boolean neutral=g.neutral(p.deadband);
        if (stage==Stage.NEUTRAL) {
            if (neutral) { stage=Stage.CONFIRM; c.authorized=true; }
            c.reason=neutral ? "PRESS_A" : "RELEASE_ALL";
            return c;
        }
        c.authorized=true;
        if (g.b) return idle(c,"CANCEL",true);
        if (stage==Stage.CONFIRM) {
            if (neutral) { c.reason="PRESS_A"; return c; }
            if (!g.a || !centered(g) || g.lt>=.1 || g.rt>=.1 || g.x || g.y || g.rb || g.lb
                    || g.up || g.down || g.left || g.right) return idle(c,"RELEASE_ALL",true);
            c.manual=Manual.ARM;
            gateEnabled=false;
            stage=Stage.RELEASE;
            c.reason="RELEASE_ALL";
            return c;
        }
        if (stage==Stage.RELEASE) {
            if (neutral) { stage=Stage.RUN; canHome=true; }
            c.reason=neutral ? "CONTROL" : "RELEASE_ALL";
            return c;
        }
        // Driving and intake alone never require a servo write. A separate fresh UP from
        // neutral gives the mentor a chance to check the feeder before engaging the pair.
        if (g.up) {
            if (!canHome || gateEnabled || !centered(g) || g.a || g.x || g.y || g.rb || g.lb
                    || g.left || g.right || g.down || g.lt>=.1 || g.rt>=.1)
                return idle(c,"RELEASE_ALL",false);
            if (!ports.feed()) return idle(c,ports.feedReason(),false);
            c.manual=Manual.HOME;
            c.mech.gate=MANUAL_HOME;
            gateEnabled=true;
            canHome=false;
            stage=Stage.RELEASE;
            c.reason="GATE_HOME_COMMAND";
            return c;
        }
        canHome=neutral;
        if (g.rb && g.lb) return idle(c,"BUMPERS_CONFLICT",false);
        if (g.y || spinAt>=0) {
            if (!g.y) {
                idle(c,"SPIN_OFF",false);
                if (neutral) stage=Stage.RUN;
                return c;
            }
            if (!centered(g) || g.rb || g.lb || g.a) return idle(c,"STOP_AND_RELEASE",false);
            if (!ports.feed()) return idle(c,ports.feedReason(),false);
            if (!gateEnabled) return idle(c,"GATE_LOCKED",false);
            return shoot(now,deadline,g,c);
        }
        if (g.x) return idle(c,"Y_FIRST",false);
        if (g.rb || g.lb) {
            if (!ports.intake()) return idle(c,ports.intakeReason(),false);
            if (intakeAt<0) { intakeAt=now; reverse=g.lb; }
            if (g.lb!=reverse) return idle(c,"RELEASE_BUMPERS",false);
            if (now-intakeAt>=MANUAL_INTAKE_MS) return idle(c,"INTAKE_LIMIT",false);
            c.mech.intake=g.rb ? MANUAL_IN : MANUAL_OUT;
            c.reason=g.rb ? "COLLECT" : "REVERSE";
        } else {
            intakeAt=-1;
            c.reason="CONTROL";
        }
        c.wheels=drive.manual(-g.strafe,0,-g.forward,g.lt,0,dt,false);
        return c;
    }
    private Command shoot(long now,long deadline,Pad g,Command c) {
        drive.reset();
        if (spinAt<0) {
            if (intakeAt>=0) return idle(c,"RELEASE_BUMPERS",false);
            spinAt=now;
        }
        long end=Math.min(deadline,spinAt+MANUAL_SPIN_MS);
        if (now>=end) return idle(c,"SPIN_LIMIT",false);
        c.manual=Manual.SPIN;
        boolean edge=g.x && !lastX;
        lastX=g.x;
        // X is the driver's fresh visual confirmation. A delay alone can never trigger a stroke.
        if (edge && !used && now-spinAt>=MANUAL_X_LOCK_MS
                && end-now>MANUAL_OPEN_LIMIT_MS+p.maxTickMs+p.leaseMs) {
            used=open=true;
            openedAt=now;
        }
        if (open && (!g.x || now-openedAt>=MANUAL_OPEN_LIMIT_MS)) {
            open=false;
            c.mech.gate=MANUAL_HOME;
        }
        if (open) {
            c.manual=Manual.OPEN;
            c.mech.gate=MANUAL_OPEN;
            c.reason="GATE_COMMAND";
        } else if (used) c.reason="RELEASE_Y";
        else if (end-now<=MANUAL_OPEN_LIMIT_MS+p.maxTickMs+p.leaseMs) c.reason="RELEASE_Y";
        else if (g.x) c.reason="RELEASE_X";
        else c.reason=now-spinAt<MANUAL_X_LOCK_MS ? "SPIN_ONLY" : "CHECK_BALL_AND_RPM";
        return c;
    }
}

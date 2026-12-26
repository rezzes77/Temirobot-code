package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.CrewMap.Key;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.core.Command.Manual;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.core.PracticeControl.Stage;
import org.firstinspires.ftc.teamcode.intake.Inventory;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/**
 * Two-person manual practice. Resolve ownership before the existing single-output controller.
 * No camera position or simulated sensor can grant a motor command here.
 */
public final class TeleOpManager {
    private final Profile p;
    private final PracticeControl manual;
    private final CrewMap keys;
    private final Inventory count=new Inventory(BioBuzz.CAPACITY,-1,-1);
    private int driver=-1,operator=-1,proposed;
    private boolean driveReady,driving,consent,countReady,collecting,spinning,opening;
    private long quietAt=-1;
    private double sampleX,sampleY;

    TeleOpManager(Profile p,PracticeControl manual,CrewMap keys) {
        if (!p.duoByName || manual==null || keys==null) throw new IllegalArgumentException("Duo profile");
        this.p=p; this.manual=manual; this.keys=keys;
    }
    public int driver() { return driver; }
    public int operator() { return operator; }
    public int proposedTotal() { return proposed; }
    public boolean canDrive() { return driving; }
    public boolean mentorHold() { return consent; }
    public String guide() { return keys.guide(); }

    private boolean centered(Pad g) {
        return Math.abs(g.forward)<=p.deadband && Math.abs(g.strafe)<=p.deadband && Math.abs(g.turn)<=p.deadband;
    }
    private boolean noSticks(Pad g) {
        return centered(g) && g.lt<.1 && g.rt<.1;
    }
    private boolean aloneA(Pad g) {
        return noSticks(g) && !g.b && !g.x && !g.y && !g.up && !g.down && !g.left && !g.right && !g.rb && !g.lb;
    }
    private boolean driveExtras(Pad d) {
        return d.x || d.y || d.up || d.down || d.left || d.right ||
                (keys.drive==Key.RB ? d.lb || d.rt>=.1 : d.rb || d.lt>=.1);
    }
    private boolean operatorAction(Pad o) { return o.rb || o.lb || o.x || o.y; }
    private void reset() {
        driveReady=driving=consent=countReady=collecting=spinning=opening=false;
        quietAt=-1;
    }
    void veto() {
        manual.interrupt(); reset();
        count.unknown("LIVE_VETO");
    }

    /** Input arrives in the same immutable-for-this-tick snapshot as link and sensor state. */
    Command step(long now,long dt,long end,Inputs in,Command c) {
        Pad d=in.driver, o=in.observer;
        c.state="DUO";
        if (driver<0) {
            if (!d.linked || !o.linked || d.id<0 || o.id<0 || d.id==o.id) return wait(c,"ASSIGN_BOTH");
            if (!d.valid() || !o.valid()) return c.stop("INVALID_PAD");
            if (!d.crewNeutral(p.deadband) || !o.crewNeutral(p.deadband)) return wait(c,"RELEASE_BOTH");
            driver=d.id; operator=o.id;
        }
        if (!owners(d,o)) return c.stop("DUO_PAD_LOST");
        sampleX=d.strafe; sampleY=d.forward;
        Pad request=new Pad();
        request.linked=true; request.id=operator;
        if (d.b || o.b) return cancel(now,dt,end,c,"CANCEL_BOTH");
        if (!d.extraClear(p.deadband) || !o.extraClear(p.deadband))
            return cancel(now,dt,end,c,"RELEASE_STICKS_TOUCH");
        if (manual.stage()!=Stage.RUN) {
            boolean both=d.neutral(p.deadband) && o.neutral(p.deadband);
            boolean confirm=manual.stage()==Stage.CONFIRM && aloneA(d) && aloneA(o);
            request.a=confirm && d.a && o.a;
            // An unmatched A may wait for the other person only after both have released.
            request.left=!both && !confirm;
            manual.step(now,dt,end,request,c);
            if (c.reason.equals("PRESS_A")) c.reason="BOTH_PRESS_A";
            if (manual.stage()==Stage.RUN) {
                driveReady=countReady=true; quietAt=now;
            }
            return report(c);
        }
        if (o.a || !noSticks(o) || driveExtras(d) || (d.a && !aloneA(d)))
            return cancel(now,dt,end,c,"INPUT_CONFLICT");
        if (d.neutral(p.deadband) && o.neutral(p.deadband)) {
            if (quietAt<0) quietAt=now;
            countReady=true;
        }
        boolean counting=o.left || o.right || o.down;
        if (counting) {
            if (!d.neutral(p.deadband) || operatorAction(o) || o.up ||
                    (o.left?1:0)+(o.right?1:0)+(o.down?1:0)!=1 || collecting || spinning)
                return cancel(now,dt,end,c,"COUNT_AT_REST");
            manual.step(now,dt,end,request,c);
            driving=consent=false;
            if (quietAt<0 || now-quietAt<p.settledMs) c.reason="WAIT_RELEASE_COUNT";
            else if (countReady) {
                if (o.down) {
                    count.operatorTotal(proposed);
                    c.reason="COUNT_CONFIRMED";
                } else {
                    proposed=Math.max(0,Math.min(BioBuzz.CAPACITY,proposed+(o.right?1:-1)));
                    count.unknown("COUNT_PENDING");
                    c.reason="DOWN_TO_CONFIRM";
                }
            } else c.reason="RELEASE_DPAD";
            countReady=false;
            return report(c);
        }
        boolean motionKey=keys.drive.held(d);
        if (!motionKey) { driving=false; driveReady=d.neutral(p.deadband); }
        else if (!driving) {
            driving=driveReady && centered(d);
            driveReady=false;
        }
        if (driving) {
            request.forward=d.forward; request.strafe=d.strafe; request.turn=d.turn;
            request.lt=keys.precision(d);
        }
        request.rb=keys.collect.held(o); request.lb=keys.reverse.held(o);
        request.y=keys.spin.held(o); request.x=keys.feed.held(o);
        request.up=o.up;
        if (motionKey || !d.neutral(p.deadband) || !o.neutral(p.deadband)) { quietAt=-1; countReady=false; }
        if (d.a && o.neutral(p.deadband) && !spinning && !collecting) consent=true;
        if (!d.a) consent=false;
        if ((request.up || request.y || request.x) && !consent)
            return cancel(now,dt,end,c,"GP1_HOLD_A_FIRST");
        if ((request.rb || request.lb) && (request.up || request.y || request.x || d.a))
            return cancel(now,dt,end,c,"MECHANISM_CONFLICT");
        if (request.rb && !collecting && !count.hasRoom())
            return cancel(now,dt,end,c,count.exact() ? "FULL" : "RECOUNT");
        if (request.y && !spinning && (!count.exact() || count.high()==0))
            return cancel(now,dt,end,c,"CHECK_BALL_COUNT");
        manual.step(now,dt,end,request,c);
        if (motionKey && !driving && c.reason.equals("CONTROL")) c.reason="CENTER_RELEASE_DRIVE";
        if (c.mech.intake==Profile.MANUAL_IN && !collecting) {
            count.reserve();
            count.unknown("CHECK_AFTER_INTAKE");
        } else if (c.mech.intake==Profile.MANUAL_OUT) count.unknown("CHECK_AFTER_REVERSE");
        if (c.manual==Manual.OPEN && !opening) count.manualFeedAttempt();
        collecting=c.mech.intake==Profile.MANUAL_IN;
        spinning=c.spinning();
        opening=c.manual==Manual.OPEN;
        if (manual.stage()!=Stage.RUN) reset();
        return report(c);
    }

    private Command cancel(long now,long dt,long end,Command c,String why) {
        Pad cancel=new Pad(); cancel.linked=cancel.b=true;
        manual.step(now,dt,end,cancel,c);
        reset();
        return wait(c,why);
    }
    private Command wait(Command c,String reason) { c.reason=reason; return report(c); }
    private Command report(Command c) {
        c.state="DUO_"+manual.stage();
        Mechanisms.Output m=c.mech;
        m.state=c.manual.name();
        m.low=count.low(); m.high=count.high(); m.exact=count.exact();
        m.source=count.source(); m.attempts=count.attempts(); m.feedAttempts=count.feedAttempts();
        // No entry/exit sensors in this profile. Both counters must remain at zero.
        return c;
    }

    public boolean owners(Pad d,Pad o) {
        return driver>=0 && operator>=0 && d.id==driver && o.id==operator && d.valid() && o.valid();
    }

    private boolean stillDriving(Pad d) {
        // The named mixer uses only the left stick. Ignore sign changes inside its dead zone.
        boolean x=Math.abs(sampleX)>p.deadband && Math.abs(d.strafe)>p.deadband;
        boolean y=Math.abs(sampleY)>p.deadband && Math.abs(d.forward)>p.deadband;
        return (x || y) && (!x || sampleX*d.strafe>0) && (!y || sampleY*d.forward>0);
    }

    /** Called again before each physical write. Never creates a command. */
    public boolean permits(Pad d,Pad o,Command c) {
        if (!owners(d,o)) return false;
        boolean wheels=false;
        for (double power:c.wheels) if (power!=0) wheels=true;
        // Cancellation/return from an already opened stroke is supervised by the existing guard.
        if (!wheels && c.manual==Manual.NONE && c.mech.intake==0) return true;
        if (d.b || o.b || !d.extraClear(p.deadband) || !o.extraClear(p.deadband)
                || !noSticks(o) || driveExtras(d)) return false;
        if (c.manual==Manual.ARM) return d.a && o.a && aloneA(d) && aloneA(o);
        if (o.a || o.left || o.right || o.down) return false;
        if (c.manual==Manual.HOME) return d.a && aloneA(d) && o.up && !operatorAction(o);
        if (o.up) return false;
        if (c.spinning()) return d.a && aloneA(d) && keys.spin.held(o)
                && !keys.collect.held(o) && !keys.reverse.held(o)
                && (c.manual!=Manual.OPEN || keys.feed.held(o));
        if (d.a || keys.spin.held(o) || keys.feed.held(o)) return false;
        if (wheels && (!keys.drive.held(d) || !driving || !stillDriving(d))) return false;
        if (c.mech.intake==Profile.MANUAL_IN) return keys.collect.held(o) && !keys.reverse.held(o);
        if (c.mech.intake==Profile.MANUAL_OUT) return keys.reverse.held(o) && !keys.collect.held(o);
        return c.mech.intake==0;
    }
}

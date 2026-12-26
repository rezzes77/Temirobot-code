package org.firstinspires.ftc.teamcode.hardware;

import com.qualcomm.robotcore.hardware.Gamepad;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Command.Manual;

/** SDK 12 copies the current report. Never compare its DS timestamp to our local nanoTime. */
public final class Pads {
    private Pads() {}
    /** T4 Manual live veto. A released button cannot start another action from a stale input snapshot. */
    public static boolean permitManual(Gamepad g,Command c,double dead) {
        if (g.getGamepadId()<0 || g.start || g.back || g.ps || g.guide || g.options || g.share) return false;
        boolean idle=true;
        for (double wheel:c.wheels) if (wheel!=0) idle=false;
        if (idle && c.manual==Manual.NONE && c.mech.intake==0) return true;
        if (g.b || g.circle) return false;
        boolean centered=Math.abs(g.left_stick_x)<=dead && Math.abs(g.left_stick_y)<=dead
                && Math.abs(g.right_stick_x)<=dead;
        boolean y=g.y || g.triangle, x=g.x || g.square;
        if (c.manual==Manual.ARM || c.manual==Manual.HOME) return !x && !y && centered
                && !g.right_bumper && !g.left_bumper && g.left_trigger<.1 && g.right_trigger<.1
                && !g.dpad_down && !g.dpad_left && !g.dpad_right
                && (c.manual==Manual.ARM ? (g.a || g.cross) && !g.dpad_up : !(g.a || g.cross) && g.dpad_up);
        if (g.dpad_up) return false;
        if (c.spinning()) return y && centered && !g.a && !g.cross && !g.left_bumper && !g.right_bumper
                && (c.manual!=Manual.OPEN || x);
        if (x || y || g.left_bumper && g.right_bumper) return false;
        if (c.mech.intake<0 && !g.right_bumper || c.mech.intake>0 && !g.left_bumper) return false;
        return idle || Math.abs(g.left_stick_x)>dead || Math.abs(g.left_stick_y)>dead;
    }
    /** Read live fields again before each powered wheel write. This check can only veto. */
    public static boolean permitDrive(Gamepad g) {
        return g.getGamepadId()>=0 && g.right_bumper && !g.b && !g.circle
            && !g.start && !g.back && !g.ps && !g.guide && !g.options && !g.share;
    }
    /** Only veto a request from the controller. A shared feed motor follows the feed interlock. */
    public static boolean permitMatch(Gamepad g,Command c,double dead) {
        if (g.getGamepadId()<0 || g.start || g.back || g.ps || g.guide || g.options || g.share) return false;
        if (c.quiet()) return true;
        if (g.b || g.circle) return false;
        if (c.mech.feeding) return permitFeed(g,c.manualPose,dead);
        boolean spin=g.y || g.triangle;
        if (c.mech.leftTps!=0 || c.mech.rightTps!=0)
            return spin && !g.left_bumper && !g.right_bumper && !g.dpad_down;
        if (c.mech.intake>0) return !spin && !g.left_bumper && g.right_bumper && g.dpad_right;
        if (c.mech.intake<0) return !spin && g.left_bumper && !g.right_bumper;
        return true;
    }
    /** A live veto between taking the snapshot and opening the gate. Never starts an action. */
    public static boolean permitFeed(Gamepad g,boolean manual,double dead) {
        return g.getGamepadId()>=0 && (g.y || g.triangle) && (!manual || g.dpad_left)
            && !g.b && !g.circle && !g.start && !g.back && !g.ps && !g.guide && !g.options && !g.share
            && !g.left_bumper && !g.right_bumper && !g.dpad_down
            && Math.abs(g.left_stick_x)<=dead && Math.abs(g.left_stick_y)<=dead && Math.abs(g.right_stick_x)<=dead;
    }
    /** One-shot compatibility helper. Repeated snapshots belong to a Reader. */
    public static void read(Gamepad source, Pad p) {
        Gamepad g=new Gamepad();
        g.copy(source);
        live(g,p);
    }
    /** One instance per OpMode and pad. Keep the SDK copy contract but reuse the expensive
     * destination with its feedback queues. Never expose it to the controller or another thread. */
    public static final class Reader {
        private final Gamepad snapshot=new Gamepad();
        public void read(Gamepad source,Pad p) {
            snapshot.copy(source);
            live(snapshot,p);
        }
    }
    /** Read into preallocated scratch only for a veto. Never grant motion from this read. */
    public static void live(Gamepad g,Pad p) {
        p.id=g.getGamepadId();
        p.linked=p.id>=0;
        p.system=g.guide || g.back || g.start || g.ps || g.options || g.share;
        p.forward=-g.left_stick_y; p.strafe=-g.left_stick_x; p.turn=-g.right_stick_x;
        p.rightY=g.right_stick_y;
        p.stickPress=g.left_stick_button || g.right_stick_button;
        p.touchPress=g.touchpad;
        p.lt=g.left_trigger; p.rt=g.right_trigger;
        p.y=g.y || g.triangle; p.x=g.x || g.square; p.a=g.a || g.cross; p.b=g.b || g.circle;
        p.rb=g.right_bumper; p.lb=g.left_bumper;
        p.up=g.dpad_up; p.down=g.dpad_down; p.left=g.dpad_left; p.right=g.dpad_right;
    }
}

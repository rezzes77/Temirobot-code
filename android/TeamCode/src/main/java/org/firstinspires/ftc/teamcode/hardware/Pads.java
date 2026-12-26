package org.firstinspires.ftc.teamcode.hardware;

import com.qualcomm.robotcore.hardware.Gamepad;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;

/** SDK 12 copies the current report. Never compare its DS timestamp to our local nanoTime. */
public final class Pads {
    private Pads() {}
    /** Read live fields again before each powered wheel write. This check can only veto. */
    public static boolean permitDrive(Gamepad g) {
        return g.getGamepadId()>=0 && g.right_bumper && !g.b && !g.circle
            && !g.start && !g.back && !g.ps && !g.guide && !g.options && !g.share;
    }
    /** A live veto between taking the snapshot and opening the gate. Never starts an action. */
    public static boolean permitFeed(Gamepad g,boolean manual,double dead) {
        return g.getGamepadId()>=0 && (g.y || g.triangle) && (!manual || g.dpad_left)
            && !g.b && !g.circle && !g.start && !g.back && !g.ps && !g.guide && !g.options && !g.share
            && !g.left_bumper && !g.right_bumper && !g.dpad_down
            && Math.abs(g.left_stick_x)<=dead && Math.abs(g.left_stick_y)<=dead && Math.abs(g.right_stick_x)<=dead;
    }
    public static void read(Gamepad source, Pad p) {
        Gamepad g=new Gamepad();
        g.copy(source);
        p.id=g.getGamepadId();
        p.linked=p.id>=0;
        p.system=g.guide || g.back || g.start || g.ps || g.options || g.share;
        p.forward=-g.left_stick_y; p.strafe=-g.left_stick_x; p.turn=-g.right_stick_x;
        p.lt=g.left_trigger; p.rt=g.right_trigger;
        p.y=g.y || g.triangle; p.x=g.x || g.square; p.a=g.a || g.cross; p.b=g.b || g.circle;
        p.rb=g.right_bumper; p.lb=g.left_bumper;
        p.up=g.dpad_up; p.down=g.dpad_down; p.left=g.dpad_left; p.right=g.dpad_right;
    }
}

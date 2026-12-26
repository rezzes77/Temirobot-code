package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;

/** Edge-triggered INIT screen. Starting without an explicit lock leaves Duo passive. */
public final class CrewSetup {
    public enum Action { NONE, CONFIRM, CLEAR }
    private int stream, first=-1, second=-1;
    private boolean mirror,locked,released;
    private String message="ASSIGN_BOTH";

    public Mode camera() { return stream==0 ? null : stream==1 ? Mode.COLORS : Mode.APRILTAG; }
    public CrewMap keys() { return mirror ? CrewMap.MIRROR : CrewMap.STANDARD; }
    public boolean locked() { return locked; }
    public String message() { return message; }
    public boolean owners(int id1,int id2) { return locked && first==id1 && second==id2; }

    private Action clear(String reason) {
        boolean previous=locked;
        locked=released=mirror=false;
        first=second=-1;
        stream=0;
        message=reason;
        return previous ? Action.CLEAR : Action.NONE;
    }
    private boolean selectable(Pad p,double dead) {
        return !(p.rb || p.lb || p.y || p.a || p.up || p.down)
            && Math.abs(p.forward)<=dead && Math.abs(p.strafe)<=dead && Math.abs(p.turn)<=dead
            && p.lt<.1 && p.rt<.1;
    }
    public Action apply(Pad d,Pad o,double dead) {
        if (!d.valid() || !o.valid() || d.id<0 || o.id<0 || d.id==o.id) return clear("ASSIGN_BOTH");
        if (d.b || o.b) return clear("RESET");
        if (first>=0 && (d.id!=first || o.id!=second)) return clear("PAD_CHANGED");
        if (locked) return Action.NONE;
        if (!d.extraClear(dead) || !o.extraClear(dead)) {
            released=false;
            message="RELEASE_STICKS_TOUCH";
            return Action.NONE;
        }
        if (d.neutral(dead) && o.neutral(dead)) {
            first=d.id; second=o.id; released=true; message="GP1_X_LOCK";
            return Action.NONE;
        }
        if (!released) { message="RELEASE_BOTH"; return Action.NONE; }
        released=false;
        int buttons=(d.left?1:0)+(d.right?1:0)+(d.x?1:0)+(o.left?1:0)+(o.right?1:0);
        if (!selectable(d,dead) || !selectable(o,dead) || o.x || buttons!=1) {
            message="ONE_KEY_ONLY";
            return Action.NONE;
        }
        if (d.x) {
            locked=true;
            message="LOCKED";
            return Action.CONFIRM;
        }
        if (o.left || o.right) mirror=!mirror;
        else stream=(stream+(d.right?1:2))%3;
        message="RELEASE_BOTH";
        return Action.NONE;
    }
}

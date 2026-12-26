package org.firstinspires.ftc.teamcode.strategy;

import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;

/** Read-only strategy preview. Does not map a virtual plan to a physical Route. */
public final class AutoSelection {
    private static final Profile[] CHOICES=Profile.values();
    private int owner=-1, index=Profile.PARKING.ordinal();
    private boolean released,locked;
    private String message="ASSIGN_GP1";

    public Profile profile() { return CHOICES[index]; }
    public boolean locked() { return locked; }
    public String message() { return message; }
    public String description() {
        switch (profile()) {
            case BALANCED: return "View stable CELL, budget, park";
            case NAVIGATION: return "Multiple points, IMU, park";
            case CONSERVATIVE: return "One checkpoint then park";
            default: return "Direct park if safe";
        }
    }
    private void reset(String cause) {
        index=Profile.PARKING.ordinal();
        owner=-1;
        released=locked=false;
        message=cause;
    }
    public void apply(Pad pad,double dead) {
        if (pad==null || !pad.valid() || pad.id<0 || !(dead>=.02 && dead<=.25)) {
            reset("ASSIGN_GP1"); return;
        }
        if (owner>=0 && pad.id!=owner) { reset("PAD_CHANGED"); return; }
        if (pad.b) { reset("RESET"); return; }
        if (locked) return;
        if (pad.neutral(dead)) {
            owner=pad.id; released=true; message="L/R   X=lock   B=reset"; return;
        }
        if (!released) { message="RELEASE_KEYS"; return; }
        released=false;
        int n=(pad.x?1:0)+(pad.left?1:0)+(pad.right?1:0);
        if (n!=1 || pad.rb || pad.lb || pad.y || pad.a || pad.up || pad.down
                || pad.lt>=.1 || pad.rt>=.1 || Math.abs(pad.forward)>dead
                || Math.abs(pad.strafe)>dead || Math.abs(pad.turn)>dead) {
            message="ONE_KEY_ONLY"; return;
        }
        if (pad.x) { locked=true; message="LOCKED PREVIEW   B=reset"; return; }
        index=(index+CHOICES.length+(pad.right?1:-1))%CHOICES.length;
        message="RELEASE_KEYS";
    }
}

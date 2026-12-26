package org.firstinspires.ftc.teamcode.config;

import org.firstinspires.ftc.teamcode.core.Inputs.Pad;

/** Immutable bindings for Duo. The cancel button, two-person consent and D-pad stay fixed. */
public final class CrewMap {
    public enum Key {
        RB, LB, Y, X;
        public boolean held(Pad p) {
            switch (this) {
                case RB: return p.rb;
                case LB: return p.lb;
                case X: return p.x;
                default: return p.y;
            }
        }
    }
    public static final CrewMap STANDARD=new CrewMap(Key.RB,Key.RB,Key.LB,Key.Y,Key.X);
    public static final CrewMap MIRROR=new CrewMap(Key.LB,Key.LB,Key.RB,Key.Y,Key.X);

    public final Key drive,collect,reverse,spin,feed;
    public CrewMap(Key drive,Key collect,Key reverse,Key spin,Key feed) {
        if ((drive!=Key.RB && drive!=Key.LB) || collect==null || reverse==null || spin==null || feed==null
                || collect==reverse || collect==spin || collect==feed
                || reverse==spin || reverse==feed || spin==feed) throw new IllegalArgumentException("Duo keys");
        this.drive=drive; this.collect=collect; this.reverse=reverse; this.spin=spin; this.feed=feed;
    }
    public double precision(Pad p) { return drive==Key.RB ? p.lt : p.rt; }
    public String guide() {
        return "1 "+drive+" drive "+(drive==Key.RB ? "LT" : "RT")+" slow | 2 "+
                collect+" in "+reverse+" out "+spin+" spin "+feed+" feed";
    }
}

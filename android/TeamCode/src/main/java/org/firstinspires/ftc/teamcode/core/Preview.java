package org.firstinspires.ftc.teamcode.core;

/** Bounded recording replacement. No reference to the Hub, no actuator calls. */
public final class Preview {
    private final Command[] recording=new Command[64];
    private int next;
    public void accept(Command command) {
        if (!command.simulated && !command.quiet()) throw new IllegalStateException("LIVE_REQUEST");
        recording[next++ % recording.length]=command;
    }
    public Command last() { return next==0 ? null : recording[(next-1)%recording.length]; }
    public int size() { return Math.min(next,recording.length); }
}

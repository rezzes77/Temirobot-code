package org.firstinspires.ftc.teamcode.core;

/** One cycle, including cleanup on exceptions. Used by the robot and by JVM fault tests. */
public final class Session implements AutoCloseable {
    public interface Source {
        Inputs read(long now);
        void release();
    }
    private final Source source;
    private final Controller controller;
    private final OutputGuard guard;
    public Inputs latest;
    private boolean closed;
    public Session(Source source, Controller controller, OutputGuard guard) {
        this.source=source; this.controller=controller; this.guard=guard;
    }
    public Command tick(long now) {
        if (closed) return new Command(now).stop("CLOSED");
        latest=null;
        try {
            Command c=controller.beforeRead(now);
            if (c==null) {
                latest=source.read(now);
                c=controller.step(now,latest);
            }
            guard.apply(c);
            if (c.driveSuperseded) controller.clearDriveRamp();
            if (c.manualVeto) controller.manualVeto();
            if (guard.latched() && !c.halt) c.stop(guard.reason);
            return c;
        } catch (RuntimeException e) {
            guard.stop("READ_OR_STEP_"+e.getClass().getSimpleName());
            return new Command(now).stop(guard.reason);
        }
    }
    @Override public void close() {
        if (closed) return;
        closed=true;
        try { guard.stop("END"); }
        finally { source.release(); }
    }
}

package org.firstinspires.ftc.teamcode.core;

/** Persist one short event over the 175–200 ms DS refresh interval. For display only. */
public final class CrewNotice {
    private static final long WINDOW=1400;
    private String recent="";
    private boolean veto;
    private long until=-1;
    public void remember(long now,Command c) {
        if (c.halt || (c.manual==Command.Manual.ARM && !c.manualVeto)) {
            until=-1;
            return;
        }
        // A late input cancellation can fall entirely between two display frames. Do not
        // replace it with a routine release hint before a new arm, STOP or its timeout.
        if (now<until && !c.manualVeto && (veto || "RELEASE_ALL".equals(c.reason))) return;
        if (c.manualVeto || c.manualDisarm || c.manual==Command.Manual.HOME || c.manual==Command.Manual.OPEN
                || "COUNT_CONFIRMED".equals(c.reason) || "DOWN_TO_CONFIRM".equals(c.reason)
                || "RELEASE_X".equals(c.reason) || c.reason.endsWith("_LIMIT")) {
            recent=c.reason;
            veto=c.manualVeto;
            until=now+WINDOW;
        }
    }
    public String event(long now) { return now<until ? recent : ""; }
}

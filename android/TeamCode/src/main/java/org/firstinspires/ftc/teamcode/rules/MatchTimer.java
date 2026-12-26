package org.firstinspires.ftc.teamcode.rules;

/** FIRST BIOBUZZ TU15 §10.4. Elapsed milliseconds from AUTO start in simulation.
 * On the robot two separate START signals are required. Time never starts an OpMode. */
public final class MatchTimer {
    public enum Phase { SETUP, AUTO, TRANSITION, TELEOP, END }
    public static final int AUTO_MS = 30_000;
    public static final int TRANSITION_MS = 8_000;
    public static final int TELEOP_MS = 120_000;
    public static final int DRIVER_START = AUTO_MS + TRANSITION_MS;
    public static final int END_MS = DRIVER_START + TELEOP_MS;
    public static final int OPEN_FLOWER_MS = END_MS - 60_000;

    private MatchTimer() { }

    public static Phase phase(long elapsed) {
        if (elapsed < 0) return Phase.SETUP;
        if (elapsed < AUTO_MS) return Phase.AUTO;
        if (elapsed < DRIVER_START) return Phase.TRANSITION;
        if (elapsed < END_MS) return Phase.TELEOP;
        return Phase.END;
    }

    public static int remaining(long elapsed) {
        switch (phase(elapsed)) {
            case AUTO: return AUTO_MS - (int) elapsed;
            case TRANSITION: return DRIVER_START - (int) elapsed;
            case TELEOP: return END_MS - (int) elapsed;
            default: return 0;
        }
    }

    public static boolean allowsMotion(long elapsed, boolean autonomous) {
        return phase(elapsed) == (autonomous ? Phase.AUTO : Phase.TELEOP);
    }

    /** Training clock only. During a match the primary FIELD timer is authoritative. */
    public static boolean lastMinute(long elapsed) {
        return elapsed >= OPEN_FLOWER_MS && elapsed < END_MS;
    }
}

package org.firstinspires.ftc.teamcode.vision;

/** Immutable control input. Positive bearing turns LEFT. NaN means no measurement.
 * A sample is never evidence of capture, scoring or TIP. */
public final class VisionSample {
    public final long timeMs, sequence, epoch;
    public final boolean cellStable, pollenStable, intakeBlocked;
    public final double bearingDeg, rangeCm;
    public final int cellId, trackId;
    public final String status;
    public final double chaseForward, chaseTurn;
    public final boolean intakeRange;

    public VisionSample(long timeMs, long sequence, long epoch, boolean cellStable,
                        boolean pollenStable, boolean intakeBlocked, double bearingDeg,
                        double rangeCm, int cellId, int trackId, String status,
                        double chaseForward, double chaseTurn, boolean intakeRange) {
        this.timeMs = timeMs;
        this.sequence = sequence;
        this.epoch = epoch;
        this.cellStable = cellStable;
        this.pollenStable = pollenStable;
        this.intakeBlocked = intakeBlocked;
        this.bearingDeg = bearingDeg;
        this.rangeCm = rangeCm;
        this.cellId = cellId;
        this.trackId = trackId;
        this.status = status;
        this.chaseForward = chaseForward;
        this.chaseTurn = chaseTurn;
        this.intakeRange = intakeRange;
    }

    public static VisionSample none() { return blocked("NO_CAMERA"); }

    public static VisionSample blocked(String reason) {
        return empty(-1, -1, -1, reason);
    }

    static VisionSample empty(long time, long seq, long session, String reason) {
        return new VisionSample(time, seq, session, false, false, true, Double.NaN,
                Double.NaN, -1, -1, reason, 0, 0, false);
    }
}

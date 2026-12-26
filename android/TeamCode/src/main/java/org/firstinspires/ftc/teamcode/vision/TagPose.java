package org.firstinspires.ftc.teamcode.vision;

/** FTC pose axes. Coordinate origin for a seasonal cluster is already near the opening. */
public final class TagPose {
    public final boolean cluster;
    public final int id, percent;
    public final double rightCm, forwardCm, upCm, rollDeg, yawDeg, pitchDeg;

    public TagPose(boolean cluster, int id, int percent, double rightCm, double forwardCm,
                   double upCm, double rollDeg, double yawDeg, double pitchDeg) {
        this.cluster = cluster;
        this.id = id;
        this.percent = percent;
        this.rightCm = rightCm;
        this.forwardCm = forwardCm;
        this.upCm = upCm;
        this.rollDeg = rollDeg;
        this.yawDeg = yawDeg;
        this.pitchDeg = pitchDeg;
    }

    boolean ours(String alliance) {
        return cluster && (("RED".equals(alliance) && (id == 30 || id == 34))
                || ("BLUE".equals(alliance) && (id == 38 || id == 42)));
    }

    boolean valid(int minPercent) {
        return percent >= minPercent && percent <= 100 && percent % 25 == 0
                && Math.abs(rollDeg) <= 180 && Math.abs(yawDeg) <= 180 && Math.abs(pitchDeg) <= 180
                && forwardCm > 0 && forwardCm <= 600 && Math.abs(rightCm) <= 600
                && Math.abs(upCm) <= 600;
    }
}

package org.firstinspires.ftc.teamcode.vision;

public final class TrackedBall {
    public final int id;
    public final BallColor color;
    public final double centerX;
    public final double centerY;
    public final double radiusPx;
    public final boolean partial;
    public final double visibleFraction;
    public final double confidence;
    public final double rangeCm;
    public final double bearingDeg;
    public final double groundXCm;
    public final double groundYCm;
    public final double velXCmPerSec;
    public final double velYCmPerSec;
    public final int framesSeen;
    public final boolean predicted;

    public TrackedBall(int id, BallColor color, double centerX, double centerY, double radiusPx,
                       boolean partial, double visibleFraction, double confidence,
                       double rangeCm, double bearingDeg, double groundXCm, double groundYCm,
                       double velXCmPerSec, double velYCmPerSec, int framesSeen, boolean predicted) {
        this.id = id;
        this.color = color;
        this.centerX = centerX;
        this.centerY = centerY;
        this.radiusPx = radiusPx;
        this.partial = partial;
        this.visibleFraction = visibleFraction;
        this.confidence = confidence;
        this.rangeCm = rangeCm;
        this.bearingDeg = bearingDeg;
        this.groundXCm = groundXCm;
        this.groundYCm = groundYCm;
        this.velXCmPerSec = velXCmPerSec;
        this.velYCmPerSec = velYCmPerSec;
        this.framesSeen = framesSeen;
        this.predicted = predicted;
    }

    public double speedCmPerSec() {
        return Math.hypot(velXCmPerSec, velYCmPerSec);
    }
}

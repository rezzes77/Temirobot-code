package org.firstinspires.ftc.teamcode.vision;

public final class BallDetection {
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

    public final double arcCoverage;
    public final double residualPx;
    public final double ripplePx;
    public final double colorFill;
    public final double sizeRatio;

    public BallDetection(BallColor color, double centerX, double centerY, double radiusPx,
                         boolean partial, double visibleFraction, double confidence,
                         double rangeCm, double bearingDeg, double groundXCm, double groundYCm,
                         double arcCoverage, double residualPx, double ripplePx, double colorFill,
                         double sizeRatio) {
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
        this.arcCoverage = arcCoverage;
        this.residualPx = residualPx;
        this.ripplePx = ripplePx;
        this.colorFill = colorFill;
        this.sizeRatio = sizeRatio;
    }
}

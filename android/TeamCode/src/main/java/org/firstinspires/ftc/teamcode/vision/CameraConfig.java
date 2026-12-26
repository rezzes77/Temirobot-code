package org.firstinspires.ftc.teamcode.vision;

/** Profile values, fixed before opening the portal. Measurements deliberately start unknown.
 * See docs/VISION.md. Width/height and thresholds are software choices, not calibration. */
public final class CameraConfig {
    public int width = 640, height = 480;
    public boolean calibrated, pollenCalibrated;
    public double fx = Double.NaN, fy = Double.NaN, cx = Double.NaN, cy = Double.NaN;
    public double cameraForwardCm = Double.NaN, cameraLeftCm = Double.NaN;
    public double yawDeg = Double.NaN, pitchDownDeg = Double.NaN, rollDeg = Double.NaN;
    public double heightCm = Double.NaN, stopCm = Double.NaN, reachCm = Double.NaN;
    public double intakeHalfWidthCm = Double.NaN;
    public double maxRangeCm = Double.NaN;
    public int maxAgeMs = 150, minFrames = 3, minClusterPercent = 25;
    public double rollGuardDeg = 12, maxYawRateDegSec = 15;
    public double maxForward = .20, maxTurn = .18;
    public int yellowHMin = 18, yellowHMax = 36, yellowSMin = 110, yellowVMin = 55;
    public double floorTop = .25;
    // Only for FtcCamera.lab(...), never used by the seasonal constructor.
    public int labTagId = -1;
    public double labTagSideCm = Double.NaN;

    public boolean dimensionsOk() {
        return (width == 640 && height == 480) || (width == 320 && height == 240);
    }

    public boolean lensOk() {
        return calibrated && dimensionsOk() && between(fx, width * .25, width * 5)
                && between(fy, height * .25, height * 5)
                && between(cx, .2 * width, .8 * width) && between(cy, .2 * height, .8 * height);
    }

    public boolean baseOk() {
        return lensOk() && between(cameraForwardCm, -100, 100) && between(cameraLeftCm, -100, 100)
                && between(yawDeg, -45, 45) && between(pitchDownDeg, -65, 65) && Math.abs(rollDeg) <= 2
                && between(maxRangeCm, 10, 600) && maxAgeMs > 0 && maxAgeMs <= 250
                && minFrames >= 3 && minFrames <= 30;
    }

    /** Roll test is only for an upright, level mounting verified for the HIVE. */
    public boolean hiveOk() {
        return baseOk() && Math.abs(pitchDownDeg) <= 2 && between(rollGuardDeg, 5, 45)
                && between(maxYawRateDegSec, .1, 45)
                && minClusterPercent >= 25 && minClusterPercent <= 100;
    }

    public boolean colorOk() {
        return yellowHMin >= 12 && yellowHMin < yellowHMax && yellowHMax <= 50
                && yellowSMin >= 50 && yellowSMin <= 255 && yellowVMin >= 20 && yellowVMin <= 255
                && between(floorTop, .10, .85);
    }

    public boolean pollenOk() {
        return baseOk() && colorOk() && pollenCalibrated && between(heightCm, 5, 100)
                && between(stopCm, 4, reachCm) && between(reachCm, 4, maxRangeCm)
                && between(intakeHalfWidthCm, .1, 50)
                && between(maxForward, .01, .5) && between(maxTurn, .01, .4)
                && reachVisible();
    }

    // Project a nominal ball at the measured intake reach. If the contact area is blind,
    // disable acquisition before starting an approach. The physical field check is still required.
    private boolean reachVisible() {
        double ballR = BallObservation.Kind.POLLEN.diameterCm / 2;
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDownDeg);
        double dx = reachCm - cameraForwardCm;
        double ahead = dx * Math.cos(yaw) - cameraLeftCm * Math.sin(yaw);
        double right = dx * Math.sin(yaw) + cameraLeftCm * Math.cos(yaw);
        double below = heightCm - ballR;
        double depth = ahead * Math.cos(pitch) + below * Math.sin(pitch);
        if (!(depth > ballR)) return false;
        double down = below * Math.cos(pitch) - ahead * Math.sin(pitch);
        double x = cx + fx * right / depth;
        double y = cy + fy * down / depth;
        double r = .5 * (fx + fy) * ballR / depth;
        return between(r, width / 80., width / 4.) && x - r > 1 && x + r < width - 1
                && y - r > floorTop * height + 1 && y + r < height - 1;
    }

    public boolean labOk() {
        return lensOk() && labTagId >= 0 && labTagId <= 586 && (labTagId < 30 || labTagId > 45)
                && between(labTagSideCm, 1, 100);
    }

    static boolean between(double v, double min, double max) {
        return v >= min && v <= max;
    }
}

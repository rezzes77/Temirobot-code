package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.VisionSample;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;

/** Owned by one loop iteration. All times on nanoTime / 1e6, except elapsed match ms. */
public final class Inputs {
    public static final class Pad {
        public int id=-1;
        public boolean linked, system, rb, lb, x, y, a, b, up, down, left, right;
        public double forward, strafe, turn, lt, rt;
        // Extra FTC controls are interlocks for Duo. They never generate a motion request.
        public double rightY;
        public boolean stickPress, touchPress;
        public boolean extraClear(double dead) {
            return !stickPress && !touchPress && Math.abs(turn)<=dead && Math.abs(rightY)<=dead;
        }
        public boolean crewNeutral(double dead) {
            return neutral(dead) && extraClear(dead);
        }
        public boolean valid() {
            return linked && !system && Math.abs(forward)<=1 && Math.abs(strafe)<=1 && Math.abs(turn)<=1
                && Math.abs(rightY)<=1 && lt>=0 && lt<=1 && rt>=0 && rt<=1;
        }
        public boolean neutral(double dead) {
            return valid() && Math.abs(forward)<=dead && Math.abs(strafe)<=dead && Math.abs(turn)<=dead
                && lt<.1 && rt<.1 && !(rb||lb||x||y||a||b||up||down||left||right);
        }
    }
    public final Pad driver = new Pad(), observer = new Pad();
    public final Mechanisms.Input sensors = new Mechanisms.Input();
    public VisionSample vision = VisionSample.none();
    // Read-only operator observations. Never consumed as the calibrated UVC VisionSample.
    public ColorDetections colors;
    public AprilTagLocalization.Cluster sticker;
    public long cameraAgeMs=-1;
    public String cameraNote="OFF";
    public int tagCount;
    public boolean stop, link, stationary, positionValid, cameraAvailable, assignedPadLost;
    public double xCm = Double.NaN, headingDeg = Double.NaN, yawRate = Double.NaN;
    public double obstacleCm = Double.NaN, voltage = Double.NaN;
}

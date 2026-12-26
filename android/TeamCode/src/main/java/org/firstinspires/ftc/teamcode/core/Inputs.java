package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.VisionSample;

/** Owned by one loop iteration. All times on nanoTime / 1e6, except elapsed match ms. */
public final class Inputs {
    public static final class Pad {
        public int id=-1;
        public boolean linked, system, rb, lb, x, y, a, b, up, down, left, right;
        public double forward, strafe, turn, lt, rt;
        public boolean valid() {
            return linked && !system && Math.abs(forward)<=1 && Math.abs(strafe)<=1 && Math.abs(turn)<=1
                && lt>=0 && lt<=1 && rt>=0 && rt<=1;
        }
        public boolean neutral(double dead) {
            return valid() && Math.abs(forward)<=dead && Math.abs(strafe)<=dead && Math.abs(turn)<=dead
                && lt<.1 && rt<.1 && !(rb||lb||x||y||a||b||up||down||left||right);
        }
    }
    public final Pad driver = new Pad(), observer = new Pad();
    public final Mechanisms.Input sensors = new Mechanisms.Input();
    public VisionSample vision = VisionSample.none();
    public boolean stop, link, stationary, positionValid, cameraAvailable;
    public double xCm = Double.NaN, headingDeg = Double.NaN, yawRate = Double.NaN;
    public double obstacleCm = Double.NaN, voltage = Double.NaN;
}

package org.firstinspires.ftc.teamcode.vision;

import java.util.List;

/** One candidate at a time. "TIP_PENDING" is a reason to wait, not a score. */
public final class CellSelector {
    private final CameraConfig config;
    private final String alliance;
    private final FrameClock clock = new FrameClock();
    private TagPose previous, reference;
    private long previousAt, firstAt;
    private int count;
    private VisionSample sample = VisionSample.none();
    private boolean reacquire;

    public CellSelector(CameraConfig config, String alliance) {
        this.config = config;
        this.alliance = alliance;
    }

    public void invalidate() {
        clock.invalidate();
        forget();
        sample = VisionSample.none();
    }

    private void forget() {
        if (count > 0) reacquire = true;
        previous = reference = null;
        count = 0;
    }

    private VisionSample reject(long time, long seq, long epoch, String why) {
        forget();
        sample = VisionSample.empty(time, seq, epoch, why);
        return sample;
    }

    public VisionSample observe(long now, long epoch, long seq, long time, double yawRate,
                                List<TagPose> detections) {
        FrameClock.State state = clock.update(now, epoch, seq, time, config.maxAgeMs);
        if (state == FrameClock.State.INVALID) return reject(time, seq, epoch, "FRAME_CLOCK");
        if (state == FrameClock.State.RESET) forget();
        if (!config.hiveOk()) return reject(time, seq, epoch, "HIVE_CAL");
        if (!"RED".equals(alliance) && !"BLUE".equals(alliance)) {
            return reject(time, seq, epoch, "ALLIANCE");
        }
        boolean slow = Math.abs(yawRate) <= config.maxYawRateDegSec;
        if (state == FrameClock.State.REPEATED) {
            if (!slow && !"YAW_RATE".equals(sample.status)) return reject(time, seq, epoch, "YAW_RATE");
            return sample;
        }
        TagPose best = null;
        if (detections != null) {
            for (TagPose p : detections) {
                if (p == null || !p.ours(alliance)) continue;
                if (!p.valid(config.minClusterPercent)) return reject(time, seq, epoch, "POSE_QUALITY");
                if (Math.abs(Math.abs(p.rollDeg) - 90) <= config.rollGuardDeg) {
                    return reject(time, seq, epoch, "ROLL_UNCERTAIN");
                }
                if (Math.abs(p.rollDeg) > 90) continue;
                if (best != null) return reject(time, seq, epoch, "AMBIGUOUS");
                best = p;
            }
        }
        if (best == null) return reject(time, seq, epoch, "NO_CELL");
        RobotPoint target = new RobotPoint(config, best.rightCm, best.forwardCm, best.upCm);
        if (!target.valid(config)) return reject(time, seq, epoch, "CELL_RANGE");
        if (!slow) {
            forget();
            sample = output(time, seq, epoch, target, best.id, "YAW_RATE", false);
            return sample;
        }
        if (previous != null && (previous.id != best.id
                || moved(previous, best, (time - previousAt) * .001)
                || moved(reference, best, .15))) {
            return reject(time, seq, epoch, "TIP_PENDING");
        }
        if (previous == null) {
            firstAt = time;
            reference = best;
        }
        previous = best;
        previousAt = time;
        count++;
        // Avoid treating a burst of three frames delivered in one control interval as stability.
        boolean stable = count >= config.minFrames && time - firstAt >= 80;
        if (stable) reacquire = false;
        String status = stable ? "STABLE" : (reacquire ? "REACQUIRE" : "TRACKING");
        sample = output(time, seq, epoch, target, best.id, status, stable);
        return sample;
    }

    private VisionSample output(long at, long seq, long epoch, RobotPoint p, int id,
                                String status, boolean stable) {
        return new VisionSample(at, seq, epoch, stable, false, true, p.bearing,
                p.range, id, -1, status, 0, 0, false);
    }

    static double differenceDeg(double a, double b) {
        double angle = Math.toRadians(a - b);
        return Math.abs(Math.toDegrees(Math.atan2(Math.sin(angle), Math.cos(angle))));
    }

    private static boolean moved(TagPose a, TagPose b, double dt) {
        // Small jitter allowance plus a speed bound, also checked against the initial reference.
        double angularLimit = 1.5 + 25 * dt;
        return differenceDeg(a.rollDeg, b.rollDeg) > angularLimit
                || differenceDeg(a.yawDeg, b.yawDeg) > angularLimit
                || differenceDeg(a.pitchDeg, b.pitchDeg) > angularLimit
                || Math.hypot(a.rightCm - b.rightCm, a.forwardCm - b.forwardCm) > 1.5 + 25 * dt
                || Math.abs(a.upCm - b.upCm) > 1.5 + 25 * dt;
    }
}

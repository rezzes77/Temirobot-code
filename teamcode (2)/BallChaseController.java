package org.firstinspires.ftc.teamcode;

import org.firstinspires.ftc.teamcode.vision.BallColor;
import org.firstinspires.ftc.teamcode.vision.BallDetectionConfig;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;
import java.util.List;

public final class BallChaseController {
    public static final boolean invert_x = false;
    public static final boolean invert_y = false;
    public static final boolean invert_yaw = true;
    public static final double CAMERA_YAW_RAD = 0.0;
    public static final double CAMERA_RIGHT_CM = 0.0;
    public static final double STOP_CM = 28.0;
    public static final double MAX_FORWARD = 0.80;
    private static final double NORMAL_FORWARD = 0.46;
    private static final double FAST_CONFIDENCE = 0.72;
    public static final double MAX_TURN = 0.34;
    public static final double SEARCH_POWER = 0.32;
    private static final double LOST_SECONDS = 0.32;
    private static final double NEAR_HOLD_SECONDS = 0.85;
    private static final double NEAR_CM = 48;
    static final double MAX_AGE = 0.25;

    enum State { WAIT_CAMERA, NO_TARGET, CONFIRM, HOLD, NEAR_HOLD, ALIGN, CHASE, ARRIVED }
    State state = State.WAIT_CAMERA;
    private final Pid heading = new Pid(1.38, 0.05, 0.024, 0.017, MAX_TURN);
    private final Pid lateral = new Pid(0.030, 0.002, 0.0008, 1.1, MAX_TURN);
    private final Pid distance = new Pid(0.019, 0.0008, 0.002, 1.0, MAX_FORWARD);
    private final BallDetectionConfig cfg;
    double vx, vy, omega, errX, errY, errYaw;
    int lockedId = -1;
    private int side = 1;
    private double sweepEnd, sweepDuration;
    private double lastSeen = Double.NEGATIVE_INFINITY;
    private double lastTick = Double.NaN;
    private long processed;
    private double radius, pixelX, pixelY, velocity;
    private boolean aligned;
    private double requestedForward, requestedTurn;
    private int stableFrames;
    double confidence;
    private double confirmUntil, nextConfirm;
    private boolean near;

    public BallChaseController(BallDetectionConfig cfg) {
        this.cfg = cfg;
    }

    static double wrap(double angle) {
        return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    static double clip(double value, double bound) {
        return Math.max(-bound, Math.min(bound, value));
    }

    static double slew(double actual, double desired, double amount) {
        return actual + clip(desired - actual, amount);
    }

    double left() { return (invert_x ? -vx : vx) + (invert_yaw ? -omega : omega); }
    double right() { return (invert_x ? -vx : vx) - (invert_yaw ? -omega : omega); }

    private void clearPid() {
        heading.reset();
        lateral.reset();
        distance.reset();
        requestedForward = requestedTurn = 0;
    }

    void invalidate() {
        if (state == State.ARRIVED) return;
        state = State.WAIT_CAMERA;
        vx = vy = omega = errX = errY = errYaw = 0;
        lockedId = -1;
        lastSeen = Double.NEGATIVE_INFINITY;
        confidence = confirmUntil = nextConfirm = 0;
        stableFrames = 0;
        near = false;
        aligned = false;
        clearPid();
    }

    void update(long nowNs, long captureNs, List<TrackedBall> tracks, int detectionCount) {
        double now = nowNs * 1e-9;
        double dt = Double.isNaN(lastTick) ? 0.02 : Math.max(0, Math.min(0.06, now - lastTick));
        lastTick = now;
        if (captureNs <= 0 || captureNs > nowNs || (nowNs - captureNs) * 1e-9 > MAX_AGE
                || captureNs < processed) {
            invalidate();
            return;
        }
        if (state == State.ARRIVED) return;
        if (captureNs != processed) {
            processed = captureNs;
            double sample = captureNs * 1e-9;
            TrackedBall target = select(tracks, sample);
            if (target != null) {
                follow(target, sample, now - sample);
            } else if (lockedId >= 0 && now - lastSeen < holdSeconds()) {
                state = near ? State.NEAR_HOLD : State.HOLD;
                stableFrames = 0;
                confidence = requestedForward = requestedTurn = omega = 0;
            } else if (detectionCount > 0 && (now < confirmUntil || now >= nextConfirm)) {
                if (now >= nextConfirm) {
                    confirmUntil = now + 0.16;
                    nextConfirm = now + 0.65;
                }
                state = State.CONFIRM;
                lockedId = -1;
                confidence = requestedForward = requestedTurn = omega = 0;
                stableFrames = 0;
            } else {
                search(now);
            }
        }
        if ((state == State.HOLD || state == State.NEAR_HOLD) && now - lastSeen >= holdSeconds()) search(now);
        if (state == State.CONFIRM && now >= confirmUntil) search(now);
        if (state == State.NO_TARGET) {
            if (now >= sweepEnd) {
                side = -side;
                sweepDuration = Math.min(1.8, sweepDuration + 0.40);
                sweepEnd = now + sweepDuration;
            }
            requestedTurn = side * SEARCH_POWER;
        }
        vx = state == State.CHASE ? slew(vx, requestedForward, dt * (requestedForward > vx ? 3.8 : 6.0)) : 0;
        vy = 0;
        if (state == State.ARRIVED || omega * requestedTurn <= 0) omega = 0;
        omega = slew(omega, requestedTurn, 5.0 * dt);
        if (state == State.CHASE) omega = clip(omega, vx);
        vx = Math.min(vx, 1 - Math.abs(omega));
    }

    private double holdSeconds() {
        return near ? NEAR_HOLD_SECONDS : LOST_SECONDS;
    }

    private void search(double now) {
        if (state == State.NO_TARGET) return;
        clearPid();
        state = State.NO_TARGET;
        lockedId = -1;
        confidence = 0;
        stableFrames = 0;
        near = false;
        aligned = false;
        errX = errY = errYaw = 0;
        sweepDuration = 0.40;
        sweepEnd = now + sweepDuration;
    }

    private TrackedBall select(List<TrackedBall> tracks, double time) {
        boolean keep = lockedId >= 0 && time - lastSeen < holdSeconds();
        TrackedBall best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (TrackedBall b : tracks) {
            if (b.color != BallColor.YELLOW || b.predicted || !Double.isFinite(b.centerX)
                    || !Double.isFinite(b.centerY) || !Double.isFinite(b.radiusPx)
                    || !Double.isFinite(b.confidence) || b.radiusPx < cfg.minRadiusPx) continue;
            boolean close = b.radiusPx >= cfg.ballDiameterCm * cfg.fx / (2 * NEAR_CM)
                    && b.centerY >= cfg.height * 0.45 && b.framesSeen >= 2 && b.visibleFraction >= 0.30;
            if (keep && b.id == lockedId && b.confidence >= (close ? 0.35 : cfg.targetMinConfidence - 0.06)) return b;
            if (b.confidence < (close ? 0.42 : cfg.targetMinConfidence)) continue;
            double score = b.radiusPx * b.confidence;
            if (keep) {
                double delta = Math.hypot(b.centerX - pixelX - velocity * Math.min(0.10, time - lastSeen), b.centerY - pixelY);
                if (delta > Math.max(32, radius * 0.8) || Math.abs(b.radiusPx - radius) > radius * 0.40) continue;
                score = -delta;
            }
            if (score > bestScore) {
                best = b;
                bestScore = score;
            }
        }
        return best;
    }

    private void follow(TrackedBall b, double time, double age) {
        double dt = time - lastSeen;
        boolean acquired = lockedId != b.id || dt >= LOST_SECONDS || state == State.HOLD || state == State.NEAR_HOLD;
        if (acquired) {
            clearPid();
            omega = 0;
            stableFrames = 0;
            velocity = 0;
            aligned = false;
        } else {
            velocity = 0.6 * velocity + 0.4 * clip((b.centerX - pixelX) / dt, 850);
        }
        lockedId = b.id;
        confidence = b.confidence;
        lastSeen = time;
        pixelX = b.centerX;
        pixelY = b.centerY;
        radius = b.radiusPx;
        double leadLimit = Math.min(14, Math.abs(pixelX - cfg.cx) * 0.45);
        double x = pixelX + clip(velocity * Math.min(0.05, age + 0.015), leadLimit);
        double ray = (invert_y ? -1 : 1) * Math.atan2(x - cfg.cx, cfg.fx);
        double bearing = wrap(ray + CAMERA_YAW_RAD);
        double range = 0.5 * cfg.ballDiameterCm * cfg.fx / radius;
        near = range <= NEAR_CM || (pixelY + radius >= cfg.height * 0.96 && radius >= cfg.width * 0.065);
        errY = CAMERA_RIGHT_CM + range * Math.sin(bearing);
        errYaw = wrap(Math.atan2(errY, range * Math.cos(bearing)));
        errX = range - STOP_CM;
        if (Math.abs(errYaw) > 0.025) side = errYaw > 0 ? 1 : -1;

        if (errX <= 1.0 && Math.abs(errY) < 3.0) {
            state = State.ARRIVED;
            clearPid();
            return;
        }
        double step = Math.max(0.008, Math.min(0.15, dt));
        double blend = Math.max(0, Math.min(1, (65 - range) / 35));
        double yawTurn = heading.run(errYaw, step);
        double sideTurn = lateral.run(errY, step);
        requestedTurn = yawTurn * (1 - blend) + sideTurn * blend;
        if (requestedTurn * errYaw < 0) requestedTurn = 0;
        double angle = Math.abs(errYaw);
        if (!near && angle <= 0.075 && age <= 0.12 && confidence >= FAST_CONFIDENCE) {
            stableFrames = Math.min(3, stableFrames + 1);
        } else {
            stableFrames = 0;
        }
        aligned = angle < (aligned ? 0.24 : 0.17);
        if (!aligned || errX <= 1.0) {
            state = State.ALIGN;
            requestedForward = 0;
            distance.reset();
            return;
        }
        state = State.CHASE;
        double speedLimit = stableFrames >= 3 ? MAX_FORWARD : NORMAL_FORWARD;
        double speed = Math.min(speedLimit, Math.max(0.14, distance.run(errX, step)));
        double brake = Math.min(MAX_FORWARD, 0.11 + 0.017 * errX);
        double steeringError = Math.max(0, angle - heading.deadband);
        requestedForward = Math.min(brake, speed) * (1 - 0.8 * Math.pow(steeringError / (0.24 - heading.deadband), 2));
    }

    static final class Pid {
        final double kp, ki, kd, deadband, limit;
        double integral, derivative, previous = Double.NaN;

        Pid(double kp, double ki, double kd, double deadband, double limit) {
            this.kp = kp;
            this.ki = ki;
            this.kd = kd;
            this.deadband = deadband;
            this.limit = limit;
        }

        void reset() {
            integral = derivative = 0;
            previous = Double.NaN;
        }

        double run(double error, double dt) {
            if (Math.abs(error) <= deadband) {
                reset();
                return 0;
            }
            if (error * previous < 0) reset();
            if (!Double.isNaN(previous)) derivative += 0.35 * ((error - previous) / dt - derivative);
            previous = error;
            double candidate = clip(integral + ki * error * dt, limit * 0.15);
            double pd = kp * error + kd * derivative;
            if (Math.abs(pd + candidate) < limit || (pd + candidate) * error < 0) integral = candidate;
            return clip(pd + integral, limit);
        }
    }
}

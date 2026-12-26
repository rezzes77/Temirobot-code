package org.firstinspires.ftc.teamcode.vision;

import java.util.List;

/** Temirobot BallChaseController: keep slew, PID anti-windup and target lock.
 * Removed timed sweep and blind holds. Commands are intents in robot axes, never wheel powers. */
public final class BallChaseController {
    private final CameraConfig config;
    private final FrameClock clock = new FrameClock();
    private final Pid heading, distance;
    private VisionSample sample = VisionSample.none();
    private BallObservation previous;
    private long lastAt;
    private int nextTrack, confirmed;
    private double forward, turn;

    public BallChaseController(CameraConfig c) {
        config = c;
        heading = new Pid(1.38, .05, .024, .017, c.maxTurn);
        distance = new Pid(.019, .0008, .002, 1, c.maxForward);
    }

    private void clearMotion() {
        heading.reset();
        distance.reset();
        forward = turn = 0;
        confirmed = 0;
    }

    public void invalidate() {
        clock.invalidate();
        previous = null;
        clearMotion();
        sample = VisionSample.none();
    }

    private VisionSample stop(long at, long seq, long epoch, String why) {
        previous = null;
        clearMotion();
        sample = VisionSample.empty(at, seq, epoch, why);
        return sample;
    }

    public VisionSample observe(long now, long epoch, long seq, long at, List<BallObservation> balls) {
        FrameClock.State state = clock.update(now, epoch, seq, at, config.maxAgeMs);
        if (state == FrameClock.State.INVALID) return stop(at, seq, epoch, "FRAME_CLOCK");
        if (state == FrameClock.State.REPEATED) return sample;
        if (state == FrameClock.State.RESET) stop(at, seq, epoch, "RESET");
        if (!config.colorOk() || balls == null || balls.size() > 24) return stop(at, seq, epoch, "BAD_VIEW");
        BallObservation best = null;
        double high = Double.NEGATIVE_INFINITY;
        for (BallObservation b : balls) {
            if (b == null || b.kind != BallObservation.Kind.POLLEN) {
                return stop(at, seq, epoch, "COLOR_CONFLICT");
            }
            if (!b.valid(config)) continue;
            double score = b.radius * b.quality;
            if (previous != null) {
                // Prefer continuity to size. Never steer across a jump to an unrelated ball.
                double delta = Math.hypot(b.x - previous.x, b.y - previous.y);
                if (delta > Math.max(config.width * .04, .9 * previous.radius)
                        || Math.abs(b.radius - previous.radius) > previous.radius * .35) continue;
                score = -delta - Math.abs(b.radius - previous.radius);
            }
            if (score > high) {
                best = b;
                high = score;
            }
        }
        if (best == null) return stop(at, seq, epoch, "NO_POLLEN");
        double dt = previous == null ? .02 : Math.max(.008, Math.min(.06, (at - lastAt) * .001));
        if (previous == null) nextTrack++;
        previous = best;
        lastAt = at;
        RobotPoint p = best.ground(config);
        if (p == null) {
            clearMotion();
            double hint = config.lensOk() ? Math.toDegrees(Math.atan2(config.cx - best.x, config.fx))
                    : Double.NaN;
            sample = new VisionSample(at, seq, epoch, false, false, true, hint, Double.NaN, -1,
                    nextTrack, config.pollenOk() ? "NO_RANGE" : "POLLEN_CAL", 0, 0, false);
            return sample;
        }
        // Multiple nearby objects can cross an intake together. Reserve one slot only for an isolated ball.
        for (BallObservation other : balls) {
            if (other == best) continue;
            if (Math.hypot(other.x - best.x, other.y - best.y) <= 1.35 * (best.radius + other.radius)
                    || Math.abs(other.x - config.cx) < .20 * config.width && other.y > .65 * config.height) {
                return stop(at, seq, epoch, "MULTIPLE_AT_ENTRY");
            }
        }
        boolean stable = ++confirmed >= config.minFrames;
        boolean near = stable && p.forward <= config.reachCm
                && Math.abs(p.left) <= config.intakeHalfWidthCm;
        if (stable && !near) {
            double angle = Math.toRadians(p.bearing);
            double wanted = heading.run(angle, dt);
            // A fast decrease in error can make the derivative briefly request the opposite turn.
            if (wanted * angle < 0) wanted = 0;
            if (wanted * turn <= 0) turn = 0;
            turn = slew(turn, wanted, dt * 5);
            if (Math.abs(angle) < .17 && p.forward > config.stopCm + 1) {
                double speed = distance.run(p.forward - config.stopCm, dt);
                forward = slew(forward, Math.max(0, speed), 3.8 * dt);
            } else {
                distance.reset();
                forward = 0;
            }
        } else {
            heading.reset();
            distance.reset();
            forward = turn = 0;
        }
        sample = new VisionSample(at, seq, epoch, false, stable, !stable, p.bearing, p.range,
                -1, nextTrack, !stable ? "TRACKING" : near ? "IN_REACH" : "CHASE",
                forward, turn, near);
        return sample;
    }

    static double clip(double value, double bound) {
        return Math.max(-bound, Math.min(bound, value));
    }

    static double slew(double actual, double desired, double amount) {
        return actual + clip(desired - actual, amount);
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

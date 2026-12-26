package org.firstinspires.ftc.teamcode.scoring;

/** Checks Hub velocity control. No second PID, power estimate or voltage feedforward. */
final class Rollers {
    private long since = -1, sample = -1, unstableSince = -1;
    private int lastLeft, lastRight, windowLeft, windowRight;
    private long windowAt;
    private double previousLeft, previousRight;
    private boolean stable;
    boolean leftOk, rightOk;

    void reset() {
        since = sample = unstableSince = -1;
        stable = leftOk = rightOk = false;
    }

    boolean stable() { return stable; }

    // A small window for integer encoder quantization. Promote only after real progress.
    private boolean agrees(int ticks, double velocity, long dt, double tolerance) {
        double expected = velocity * dt / 1000.0;
        return ticks >= 0 && Math.abs(ticks - expected) <= 1.0 + tolerance * expected;
    }

    String update(Mechanisms.Config c, Mechanisms.Input i, long now, boolean inStroke) {
        double left = c.leftTarget(), right = c.rightTarget();
        if (!(i.leftTps >= 0 && i.leftTps <= c.left.maxTps
                && i.rightTps >= 0 && i.rightTps <= c.right.maxTps)) return "ENCODER_RANGE";
        if (i.encoderDelayMs<0 || i.encoderDelayMs>=c.maxSampleMs) return "ENCODER_DELAY";
        long measuredAt=i.sampleMs+i.encoderDelayMs;
        if (sample >= 0 && (measuredAt < sample || measuredAt - sample > c.maxSampleMs)) {
            return "ENCODER_GAP";
        }
        if (unstableSince < 0) unstableSince = now;
        if (inStroke) {
            // During the bounded contact phase the speed may legitimately sag.
            reset();
            return "";
        }
        if (!stable && now - unstableSince >= c.maxSpinMs) return "SPIN_TIMEOUT";
        if (measuredAt == sample) {
            if (i.leftTicks != lastLeft || i.rightTicks != lastRight
                    || i.leftTps != previousLeft || i.rightTps != previousRight) return "ENCODER_REPLAY";
            return "";
        }
        previousLeft = i.leftTps;
        previousRight = i.rightTps;
        long dt = measuredAt - sample;
        double tolerance = stable ? c.leaveFraction : c.enterFraction;
        boolean previousPair = leftOk && rightOk;
        leftOk = Math.abs(i.leftTps - left) <= tolerance * left;
        rightOk = Math.abs(i.rightTps - right) <= tolerance * right;
        if (previousPair && leftOk && rightOk) {
            // Java int subtraction handles a single 32-bit counter wrap.
            if (!agrees(i.leftTicks - lastLeft, i.leftTps, dt, c.positionFraction)
                    || !agrees(i.rightTicks - lastRight, i.rightTps, dt, c.positionFraction)) {
                return "ENCODER_DELTA";
            }
        }
        sample = measuredAt;
        lastLeft = i.leftTicks;
        lastRight = i.rightTicks;
        if (!leftOk || !rightOk) {
            if (stable) unstableSince = now;
            since = -1;
            stable = false;
        } else {
            if (since < 0) {
                windowAt = since = sample;
                windowLeft = i.leftTicks;
                windowRight = i.rightTicks;
            }
            long span = sample - windowAt;
            // Integer quantization can hide a frozen counter across many tiny deltas.
            if (!agrees(i.leftTicks - windowLeft, left, span, c.positionFraction)
                    || !agrees(i.rightTicks - windowRight, right, span, c.positionFraction)) {
                return "ENCODER_WINDOW";
            }
            if (span >= c.stableMs) {
                windowAt = sample;
                windowLeft = i.leftTicks;
                windowRight = i.rightTicks;
            }
            stable = sample - since >= c.stableMs;
        }
        return "";
    }
}

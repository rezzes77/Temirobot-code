package org.firstinspires.ftc.teamcode.scoring;

import org.firstinspires.ftc.teamcode.intake.Beam;
import org.firstinspires.ftc.teamcode.intake.Inventory;

/**
 * One owner for intake, rollers and gate, one new set of commands per tick.
 * The caller validates match phase, neutral, drive ownership and the final write lease.
 * Sensor times are monotonic ms in the same domain as nowMs.
 */
public final class Mechanisms implements GameMechanismInterface {
    public enum Feeder { UNKNOWN, GATE_ONLY, GATE_AND_INTAKE }

    public static final class Encoder {
        public double counts, gear, maxTps;

        public double rpm(double ticksPerSecond) {
            double scale = counts * gear;
            return validScale(scale) ? ticksPerSecond * 60.0 / scale : Double.NaN;
        }
        public double tps(double rpm) {
            double scale = counts * gear;
            return validScale(scale) ? rpm * scale / 60.0 : Double.NaN;
        }
        private boolean validScale(double scale) {
            return counts > 0 && gear > 0 && scale > 0 && Double.isFinite(scale);
        }
        private boolean accepts(double target, int windowMs) {
            return target > 0 && target <= maxTps && maxTps <= 32767
                    && target * windowMs >= 4000; // at least 4 encoder ticks per window
        }
    }

    /** Populate once in the selected robot profile before constructing this controller. */
    public static final class Config {
        public int capacity, debounceMs, maxSampleMs, maxBeamMs;
        public boolean intakeEnabled, entrySensor, entrySeparated;
        public double inPower, outPower, jamAmps;
        public int maxCollectMs, maxReverseMs;
        public boolean rollersEnabled, independent;
        public final Encoder left = new Encoder(), right = new Encoder();
        public ShotTable.Row[] tested;
        public double chosenCm, enterFraction, leaveFraction, positionFraction;
        public int stableMs, maxSpinMs;
        public boolean feedEnabled, ballSensor, exitSensor, homeSensor, manualBall;
        public boolean oneBallVerified, verifiedHome;
        public Feeder feeder = Feeder.UNKNOWN;
        public double closed = Double.NaN, open = Double.NaN, feedPower, contactFraction;
        public int manualMs, openMs, pushMs, closeMs, recoverMs, exitTimeoutMs;

        public double leftTarget() {
            ShotTable.Row row = ShotTable.choose(tested, chosenCm);
            return row == null ? Double.NaN : left.tps(row.leftRpm);
        }
        public double rightTarget() {
            ShotTable.Row row = ShotTable.choose(tested, chosenCm);
            return row == null ? Double.NaN : right.tps(row.rightRpm);
        }
        private boolean sensorsValid() {
            return maxSampleMs > 0 && maxSampleMs <= 250 && debounceMs > 0
                    && debounceMs < maxBeamMs && maxBeamMs <= 5000;
        }
        private boolean digitalInputsValid() {
            return !(entrySensor || ballSensor || exitSensor || homeSensor) || sensorsValid();
        }
        public String intakeBlock() {
            if (!intakeEnabled) return "INTAKE_OFF";
            if (capacity <= 0) return "CAPACITY";
            if (!entrySeparated) return "ENTRY_ISOLATION";
            if (maxSampleMs <= 0 || maxSampleMs > 250 || maxCollectMs <= 0 || maxCollectMs > 5000
                    || !digitalInputsValid() || (entrySensor && maxCollectMs <= 2 * debounceMs)
                    || !(inPower > 0 && inPower <= 1 && jamAmps > 0 && Double.isFinite(jamAmps))) {
                return "INTAKE_PROFILE";
            }
            if (outPower != 0 && !(outPower >= -1 && outPower < 0 && maxReverseMs > 0
                    && maxReverseMs <= 2000)) return "REVERSE_PROFILE";
            return "";
        }
        public String rollerBlock() {
            if (!rollersEnabled) return "ROLLERS_OFF";
            if (!independent) return "INDEPENDENT_ENCODERS";
            if (!digitalInputsValid()) return "SENSOR_PROFILE";
            if (!left.accepts(leftTarget(), stableMs) || !right.accepts(rightTarget(), stableMs)) {
                return "ENCODER_TARGET";
            }
            if (!(enterFraction > 0 && enterFraction < leaveFraction && leaveFraction <= .2
                    && positionFraction > 0 && positionFraction <= .5
                    && maxSampleMs > 0 && maxSampleMs <= 250
                    && stableMs > 0 && stableMs < maxSpinMs && maxSpinMs <= 10000)) {
                return "STABILITY_PROFILE";
            }
            return "";
        }
        public String feedBlock() {
            if (!feedEnabled) return "FEED_OFF";
            if (!rollerBlock().isEmpty()) return rollerBlock();
            if (capacity <= 0) return "CAPACITY";
            if (ballSensor == manualBall || (manualBall && !(manualMs > 0 && manualMs <= 3000))) {
                return "BALL_SOURCE";
            }
            if (!exitSensor || !sensorsValid()) return "EXIT_SENSOR";
            if (!(contactFraction > 0 && contactFraction < 1 - leaveFraction)) return "CONTACT_LIMIT";
            if (!oneBallVerified || !(homeSensor || verifiedHome)
                    || !(closed >= 0 && closed <= 1 && open >= 0 && open <= 1 && open != closed)) {
                return "GATE_PROFILE";
            }
            if (feeder == Feeder.GATE_AND_INTAKE) {
                if (!intakeBlock().isEmpty() || !(feedPower > 0 && feedPower <= 1)
                        || !homeSensor || openMs <= debounceMs || pushMs <= 0) return "SHARED_PROFILE";
            } else if (feeder != Feeder.GATE_ONLY || pushMs != 0) return "FEEDER";
            if (!(openMs > 0 && closeMs > 0 && recoverMs > 0
                    && (long) openMs + pushMs + Math.max((long) closeMs + recoverMs, stableMs)
                        + debounceMs < exitTimeoutMs
                    && exitTimeoutMs <= 5000)) return "STROKE_TIMES";
            return "";
        }
    }

    public static final class Input {
        public boolean auto, stop, cancel, collect, reverse, spin, fire, confirmBall, confirmEmpty;
        public boolean safePickup, poseOk, allianceOk, intakeOk, rollersOk, gateOk, stationary;
        public Boolean entry, atGate, exit, home;
        public long sampleMs = -1;
        // Offset of the encoder pair inside this read. Never extends the sample or output lease.
        public long encoderDelayMs;
        public double leftTps = Double.NaN, rightTps = Double.NaN, intakeAmps = Double.NaN;
        public int leftTicks, rightTicks;
    }

    public static final class Output {
        public double intake, leftTps, rightTps;
        // A one-use operator observation must still be valid at the first physical write.
        public long confirmUntil = Long.MAX_VALUE;
        public Double gate; // null = NO write. Never substitute zero.
        public int low, high, collected, released, attempts, feedAttempts;
        public boolean ready, feeding, fault, canCollect, ball, reserved, busy;
        public boolean leftOk, rightOk, exact;
        public boolean entryObserved,exitObserved;
        public String state = "DISARMED", reason = "", source = "UNKNOWN";
    }

    private enum Stroke { NONE, OPEN, PUSH, CLOSE, RECOVER }
    private final Config c;
    private final Inventory inventory;
    private final Beam entry = new Beam(), ball = new Beam(), exit = new Beam(), home = new Beam();
    private final Rollers rollers = new Rollers();
    private Stroke stroke = Stroke.NONE;
    private long previous = -1, sensorTime = -1, manualSince = -1;
    private long pickupSince = -1, blockedSince = -1, reverseSince = -1;
    private long strokeSince, phaseSince, exitSince;
    private boolean fireHeld, confirmHeld, emptyHeld, wasReady, auto, stopped, neutralRequired;
    private boolean picking, pickupHeld, captured, spinning, emptyChecked;
    private boolean sawExit, sawHomeAway, sawBallLeave, pushComplete, entryObserved, exitObserved;
    private String fault = "";
    private Output out;

    public Mechanisms(Config config, int initialOnboard, int controlledOutside) {
        c = config;
        inventory = new Inventory(c.capacity, initialOnboard, controlledOutside);
    }

    @Override public Output step(long nowMs, Input i) {
        out = new Output();
        boolean fire = i.fire && !fireHeld;
        boolean confirm = i.confirmBall && !confirmHeld;
        boolean clear = i.confirmEmpty && !emptyHeld;
        fireHeld = i.fire;
        confirmHeld = i.confirmBall;
        emptyHeld = i.confirmEmpty;
        if (stopped || i.stop) {
            stopped = true;
            return finish("STOPPED", "STOP");
        }
        if (!fault.isEmpty()) return finish("FAULT", fault);
        if (nowMs < 0 || nowMs < previous) return fail("CLOCK");
        if (previous >= 0 && auto != i.auto) return fail("MODE_CHANGED");
        auto = i.auto;
        boolean active = picking || spinning || reverseSince >= 0 || stroke != Stroke.NONE;
        if (active && nowMs - previous > c.maxSampleMs) return fail("LOOP_GAP");
        previous = nowMs;
        boolean fresh = i.sampleMs >= 0 && i.sampleMs <= nowMs && nowMs - i.sampleMs <= c.maxSampleMs
                && i.sampleMs >= sensorTime;
        boolean newSample = fresh && i.sampleMs > sensorTime;
        if (!fresh && active) return fail("STALE_SENSOR");
        if (fresh) sensorTime = i.sampleMs;
        if (fresh && c.entrySensor && i.entry!=null) entryObserved=true;
        if (fresh && c.exitSensor && i.exit!=null) exitObserved=true;
        sample(entry, fresh && c.entrySensor ? i.entry : null);
        sample(ball, fresh && c.ballSensor ? i.atGate : null);
        sample(exit, fresh && c.exitSensor ? i.exit : null);
        sample(home, fresh && c.homeSensor ? i.home : null);

        if (!i.collect) pickupHeld = captured = false;
        if (!fresh || !i.stationary || i.cancel || i.collect || i.reverse || (spinning && !i.spin)
                || (c.entrySensor && !entry.is(false)) || (c.ballSensor && !ball.is(false))
                || (c.exitSensor && !exit.is(false)) || (c.homeSensor && !home.is(true))) {
            emptyChecked = false;
        }
        if (!i.spin || !i.poseOk || !i.allianceOk || !i.stationary || nowMs - manualSince >= c.manualMs) manualSince = -1;
        if (fresh && c.entrySensor) {
            String issue = observeEntry(i, nowMs);
            if (!issue.isEmpty()) return fail(issue);
        }
        if (stroke == Stroke.NONE) {
            if (exit.rose) return fail("UNEXPECTED_EXIT");
            if (exit.is(true) && inventory.exact()) inventory.unknown("EXIT_BLOCKED");
            if (ball.is(true) && inventory.exact() && !inventory.aboard()) {
                inventory.unknown("UNEXPECTED_BALL");
            }
            if (ball.fell && inventory.aboard()) {
                if (pickupSince >= 0) return fail("BALL_LOST");
                inventory.unknown("BALL_LOST");
            }
        }
        if (i.cancel || (i.confirmEmpty && (i.spin || i.fire)) || (confirm && i.fire)
                || ((clear || confirm) && (i.collect || i.reverse || picking || reverseSince>=0))
                || (i.collect && i.reverse) || ((i.collect || i.reverse) && (i.spin || i.fire))
                || (spinning && (i.collect || i.reverse))
                || (picking && (i.reverse || i.spin)) || (reverseSince >= 0 && (i.collect || i.spin))) {
            if (stroke != Stroke.NONE) return fail("INTERRUPTED");
            neutralRequired = true;
            stopPickup();
            disarm();
            reverseSince = -1;
            return finish("CANCELLED", i.cancel ? "CANCEL" : "CONFLICT");
        }
        if (neutralRequired) {
            if (!(i.collect || i.reverse || i.spin || i.fire || i.confirmBall || i.confirmEmpty)) {
                neutralRequired = false;
            }
            return finish("DISARMED", "RELEASE_CONTROLS");
        }
        if (stroke != Stroke.NONE && !i.spin) return fail("INTERRUPTED");
        boolean wasIdle = !active;
        if (!i.spin) disarm();
        if (!i.reverse) reverseSince = -1;
        if (!fresh && (i.spin || i.collect || i.reverse || clear)) {
            neutralRequired = true;
            String disabled = i.spin ? c.rollerBlock() : c.intakeBlock();
            return finish("DISARMED", disabled.isEmpty() ? "STALE_SENSOR" : disabled);
        }

        // The operator has inspected every controlled position, including the mouth.
        if (!auto && !i.spin && (clear || confirm)) {
            if (!wasIdle || !i.stationary || i.collect || i.reverse || i.fire || !newSample
                    || (i.confirmEmpty && i.confirmBall) || (c.capacity <= 0 && !clear)
                    || (c.rollersEnabled && (!i.rollersOk || i.leftTps != 0 || i.rightTps != 0))
                    || (c.entrySensor && !entry.is(false)) || (c.exitSensor && !exit.is(false))
                    || (c.homeSensor && !home.is(true))) return finish("DISARMED", "CHECK_REST");
            if (clear && (!c.ballSensor || ball.is(false))) {
                inventory.confirmEmpty();
                emptyChecked = true;
            } else if (confirm && c.ballSensor && ball.is(true)) {
                inventory.confirmOne();
                out.ball = true;
            } else {
                return finish("DISARMED", "CHECK_BALL");
            }
            pickupSince = blockedSince = -1;
            return finish("DISARMED", clear ? "EMPTY_CHECKED" : "ONE_CHECKED");
        }
        out.ball = evidence();
        out.canCollect = fresh && !i.spin && !i.reverse && !pickupHeld && inventory.hasRoom()
                && c.intakeBlock().isEmpty() && i.intakeOk && i.allianceOk && clearPath() && sharedAtRest(i)
                && i.intakeAmps >= 0 && i.intakeAmps < c.jamAmps
                && (!auto || c.entrySensor) && (!c.entrySensor || entry.is(false));
        if (i.collect || i.reverse || picking) return pickup(i, nowMs);
        if (!i.spin) {
            if (i.fire) return finish("DISARMED", "SPIN_FIRST");
            if (inventory.reserved()) return finish("VERIFY", "CHECK_LOAD");
            return finish("DISARMED", inventory.exact() ? "" : "UNKNOWN_LOAD");
        }
        return spin(i, nowMs, fire, confirm, newSample);
    }

    private void sample(Beam beam, Boolean value) {
        beam.sample(value, sensorTime, c.debounceMs, c.maxSampleMs);
    }

    /** A full isolated pulse, including a return to clear, is one entry. */
    private String observeEntry(Input i, long now) {
        if (i.entry == null && pickupSince >= 0) return "ENTRY_MISSING";
        if (entry.rose || (entry.is(true) && inventory.exact())) {
            if (pickupSince < 0 || !inventory.reserved()) {
                if (stroke != Stroke.NONE) return "ENTRY_DURING_FEED";
                inventory.unknown("UNEXPECTED_ENTRY");
            } else {
                blockedSince = now;
            }
        }
        if (pickupSince < 0) return "";
        if (blockedSince >= 0 && now - blockedSince >= c.maxBeamMs) return "ENTRY_JAM";
        if (now - pickupSince >= c.maxCollectMs) return "PICKUP_TIMEOUT";
        if (blockedSince >= 0 && entry.fell) {
            inventory.entered();
            pickupSince = blockedSince = -1;
            picking = false;
            pickupHeld = captured = i.collect;
        }
        return "";
    }

    private void stopPickup() {
        picking = false;
        // An already interrupted beam may still clear independently of camera evidence.
        if (blockedSince < 0) pickupSince = -1;
    }

    private boolean clearPath() {
        return (!c.exitSensor || exit.is(false)) && (!c.homeSensor || home.is(true));
    }

    private boolean sharedAtRest(Input i) {
        return c.feeder != Feeder.GATE_AND_INTAKE || (i.gateOk && i.rollersOk
                && (c.homeSensor ? home.is(true) : c.verifiedHome)
                && i.leftTps == 0 && i.rightTps == 0);
    }

    private Output pickup(Input i, long now) {
        if (picking && !i.intakeOk) return fail("INTAKE_MISSING");
        if (!i.reverse && (!i.collect || !i.safePickup || !i.allianceOk)) {
            stopPickup();
            pickupHeld = i.collect;
            return finish("CANCELLED", i.collect ? "UNSAFE_PICKUP" : "RELEASED");
        }
        String block = c.intakeBlock();
        if (block.isEmpty() && !i.intakeOk) block = "INTAKE_MISSING";
        if (block.isEmpty() && !clearPath()) block = "CHECK_CHANNEL";
        if (block.isEmpty() && !sharedAtRest(i)) block = "SHARED_NOT_IDLE";
        if (!block.isEmpty()) {
            if (picking || reverseSince >= 0) return fail(block);
            neutralRequired = true;
            return finish("DISARMED", block);
        }
        if (!(i.intakeAmps >= 0 && i.intakeAmps < c.jamAmps)) return fail("INTAKE_CURRENT");
        if (i.reverse) {
            if (auto || c.outPower == 0 || !i.allianceOk) {
                reverseSince = -1;
                neutralRequired = true;
                return finish("DISARMED", "REVERSE_OFF");
            }
            if (reverseSince < 0) {
                reverseSince = now;
                inventory.unknown("REVERSED");
                pickupSince = blockedSince = -1;
            }
            if (now - reverseSince >= c.maxReverseMs) {
                reverseSince = -1;
                neutralRequired = true;
                return finish("UNKNOWN", "REVERSE_LIMIT");
            }
            out.intake = c.outPower;
            out.ball = false;
            return finish("REVERSE", "CHECK_LOAD");
        }
        if (pickupHeld) return finish(captured ? "STORED" : "CANCELLED", "RELEASE_COLLECT");
        if (!picking) {
            if (!out.canCollect) {
                pickupHeld = true;
                return finish("DISARMED", !inventory.hasRoom() ? "NO_SLOT" : "CHECK_ENTRY");
            }
            inventory.reserve();
            pickupSince = now;
            picking = true;
        }
        if (now - pickupSince >= c.maxCollectMs) return fail("PICKUP_TIMEOUT");
        out.intake = c.inPower;
        out.canCollect = out.ball = false;
        return finish(blockedSince >= 0 ? "VERIFY" : "INTAKE", "");
    }

    private boolean evidence() {
        if (c.ballSensor) return ball.is(true) && inventory.aboard() && inventory.exact();
        return c.manualBall && !auto && manualSince >= 0 && inventory.aboard();
    }

    private String feedIssue(Input i) {
        String block = c.feedBlock();
        if (!block.isEmpty()) return block;
        if (!i.gateOk || (c.homeSensor && !home.is(true))) return "GATE_HOME";
        if (!i.allianceOk) return "ALLIANCE";
        if (!i.poseOk || !i.stationary) return "POSE";
        if (!exit.is(false)) return "EXIT_NOT_CLEAR";
        if (c.entrySensor && !entry.is(false)) return "CHECK_ENTRY";
        if (c.feeder == Feeder.GATE_AND_INTAKE && (!i.intakeOk ||
                !(i.intakeAmps >= 0 && i.intakeAmps < c.jamAmps))) return "SHARED_INTAKE";
        if (auto && !c.ballSensor) return "AUTO_BALL_SENSOR";
        if (!evidence() || inventory.reserved()) return "NO_BALL";
        return "";
    }

    private Output spin(Input i, long now, boolean fire, boolean confirm, boolean newSample) {
        String block = c.rollerBlock();
        if (!i.rollersOk) block = "ENCODERS_REQUIRED";
        if (block.isEmpty() && !c.feedEnabled && (auto || !emptyChecked)) block = "CHECK_EMPTY_FIRST";
        if (block.isEmpty() && c.feedEnabled && stroke == Stroke.NONE) {
            block = c.feedBlock();
            if (block.isEmpty() && (!i.gateOk || (c.homeSensor && !Boolean.TRUE.equals(i.home)))) {
                block = "GATE_HOME";
            }
            if (block.isEmpty() && !Boolean.FALSE.equals(i.exit)) block = "EXIT_NOT_CLEAR";
        }
        if (!block.isEmpty()) {
            if (spinning) return fail(block);
            neutralRequired = true;
            return finish("DISARMED", block);
        }
        if (auto && stroke == Stroke.NONE && (!c.feedBlock().isEmpty() || !i.allianceOk
                || !c.ballSensor || !evidence())) {
            disarm();
            return finish("DISARMED", c.ballSensor ? "NO_AUTO_LOAD" : "AUTO_BALL_SENSOR");
        }
        spinning = true;
        boolean contact = (stroke == Stroke.OPEN && c.feeder == Feeder.GATE_ONLY) || stroke == Stroke.PUSH;
        String issue = rollers.update(c, i, now, contact);
        if (!issue.isEmpty()) return fail(issue);
        out.leftTps = c.leftTarget();
        out.rightTps = c.rightTarget();
        out.leftOk = rollers.leftOk;
        out.rightOk = rollers.rightOk;
        if (stroke != Stroke.NONE) return advance(i, now);

        if (!rollers.stable()) {
            manualSince = -1;
            return finish(out.leftOk && out.rightOk ? "STABLE" : "SPINUP", fire ? "EARLY_FIRE" : "");
        }
        if (!auto && confirm && !i.fire && i.stationary && i.poseOk && i.allianceOk && i.gateOk && newSample
                && c.manualBall && c.feedBlock().isEmpty() && (!c.entrySensor || entry.is(false))
                && (!c.homeSensor || home.is(true)) && exit.is(false)) {
            inventory.visibleBall();
            manualSince = now;
        }
        out.ball = evidence();
        String why = feedIssue(i);
        if (!why.isEmpty()) {
            manualSince = -1;
            return finish("STABLE", why);
        }
        out.ready = true;
        if (!fire) return finish("READY", "");
        if (!newSample || !wasReady) return finish("READY", "PRESS_AGAIN");

        if (c.manualBall) out.confirmUntil = manualSince + c.manualMs;
        inventory.beginRelease();
        out.ball = out.ready = false;
        manualSince = -1;
        stroke = Stroke.OPEN;
        phaseSince = strokeSince = now;
        sawExit = pushComplete = false;
        sawHomeAway = !c.homeSensor;
        sawBallLeave = !c.ballSensor;
        exitSince = -1;
        if (c.feeder == Feeder.GATE_ONLY) rollers.reset();
        out.gate = c.open;
        out.feeding = true;
        return finish("FEED_ONE", "");
    }

    private Output advance(Input i, long now) {
        if (!i.gateOk || !i.stationary || !i.allianceOk || !c.feedBlock().isEmpty() || i.exit == null
                || (c.homeSensor && i.home == null) || (c.ballSensor && i.atGate == null)
                || (c.entrySensor && !entry.is(false))) return fail("STROKE_INTERLOCK");
        if (now - strokeSince >= c.exitTimeoutMs) return fail("EXIT_TIMEOUT");
        if (stroke == Stroke.OPEN || stroke == Stroke.PUSH) {
            if (!i.poseOk) return fail("POSE_LOST");
            if (i.leftTps < c.contactFraction * out.leftTps
                    || i.rightTps < c.contactFraction * out.rightTps) return fail("CONTACT_SPEED");
            if (c.feeder == Feeder.GATE_AND_INTAKE) {
                if (!i.intakeOk || !(i.intakeAmps >= 0 && i.intakeAmps < c.jamAmps)) {
                    return fail("SHARED_INTAKE");
                }
                if (stroke == Stroke.OPEN) {
                    // Opening the shared path must not by itself release a ball.
                    if (!rollers.stable() || i.exit || (c.ballSensor && !ball.is(true))) {
                        return fail("EARLY_RELEASE");
                    }
                } else {
                    if (!home.is(false)) return fail("GATE_NOT_OPEN");
                    if (i.exit) pushComplete = true; // even a raw edge inhibits any further push
                }
            }
        }
        if (home.is(false)) sawHomeAway = true;
        if (ball.is(false)) sawBallLeave = true;
        if (exit.rose) {
            if (sawExit) return fail("DOUBLE_EXIT");
            exitSince = now;
        }
        if (exitSince >= 0 && now - exitSince >= c.maxBeamMs) return fail("EXIT_JAM");
        if (exit.fell && exitSince >= 0) {
            inventory.exited();
            sawExit = true;
            exitSince = -1;
        }
        long elapsed = now - phaseSince;
        if (stroke == Stroke.OPEN && elapsed >= c.openMs) {
            if (c.feeder == Feeder.GATE_AND_INTAKE && !home.is(false)) return fail("GATE_NOT_OPEN");
            stroke = c.feeder == Feeder.GATE_AND_INTAKE ? Stroke.PUSH : Stroke.CLOSE;
            phaseSince = now;
        } else if (stroke == Stroke.PUSH && elapsed >= c.pushMs) {
            stroke = Stroke.CLOSE;
            phaseSince = now;
        } else if (stroke == Stroke.CLOSE && elapsed >= c.closeMs) {
            stroke = Stroke.RECOVER;
            phaseSince = now;
        } else if (stroke == Stroke.RECOVER && elapsed >= c.recoverMs && rollers.stable()
                && sawExit && exit.is(false) && sawHomeAway && (!c.homeSensor || home.is(true))
                && sawBallLeave) {
            stroke = Stroke.NONE;
            return finish("RECOVERED", "NEW_REQUEST");
        }
        if (stroke == Stroke.OPEN || stroke == Stroke.PUSH) {
            out.gate = c.open;
            out.feeding = true;
            if (stroke == Stroke.PUSH && !pushComplete) out.intake = c.feedPower;
            return finish("FEED_ONE", "");
        }
        if (stroke == Stroke.CLOSE) out.gate = c.closed;
        return finish("RECOVER", "");
    }

    private void disarm() {
        rollers.reset();
        manualSince = -1;
        spinning = false;
    }

    private Output fail(String reason) {
        fault = reason;
        if (stroke != Stroke.NONE || picking) inventory.unknown(reason);
        out = new Output();
        return finish("FAULT", reason);
    }

    private Output finish(String state, String reason) {
        out.state = state;
        out.reason = reason;
        out.fault = !fault.isEmpty();
        out.busy = !stopped && !out.fault && stroke != Stroke.NONE;
        if (c.manualBall && manualSince < 0) out.ball = false;
        out.source = inventory.source();
        out.low = inventory.low();
        out.high = inventory.high();
        out.exact = inventory.exact();
        out.reserved = inventory.reserved();
        out.collected = inventory.collected();
        out.released = inventory.released();
        out.attempts=inventory.attempts();
        out.feedAttempts=inventory.feedAttempts();
        out.entryObserved=entryObserved;
        out.exitObserved=exitObserved;
        wasReady = out.ready;
        return out;
    }
}

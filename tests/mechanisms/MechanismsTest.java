package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.intake.Beam;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms.Config;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms.Feeder;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms.Input;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms.Output;
import org.firstinspires.ftc.teamcode.scoring.ShotTable;
import org.firstinspires.ftc.teamcode.scoring.ShotTable.Row;

/** No SDK and no wall clock. Exercises production controller, not a second state model. */
public final class MechanismsTest {
    private static int checks, scenarios;
    private static final long SEED = 73012612L;

    private static void check(boolean ok, String name) {
        checks++;
        if (!ok) throw new AssertionError(name);
    }
    private static void test(String name, Runnable scenario) {
        try {
            scenario.run();
            scenarios++;
        } catch (Throwable error) {
            throw new AssertionError("Scenario " + name, error);
        }
    }
    private static boolean quiet(Output o) {
        return o.intake == 0 && o.leftTps == 0 && o.rightTps == 0 && o.gate == null && !o.feeding;
    }

    private static final class Rig {
        final Config c;
        final Input i = new Input();
        final Mechanisms machine;
        Output o;
        long now;
        double left, right;
        boolean frozen, old, terminal;
        int strokes;
        Rig(int load) { this(Fixture.configured(), load, 0); }
        Rig(Config c, int load, int outside) {
            this.c = c;
            machine = new Mechanisms(c, load, outside);
            i.intakeOk = i.rollersOk = i.gateOk = i.allianceOk = i.safePickup = i.poseOk = i.stationary = true;
            i.entry = i.exit = false;
            i.atGate = load > 0;
            i.home = true;
            i.leftTps = i.rightTps = 0;
            i.intakeAmps = 1;
        }
        Output tick(int ms) {
            now += ms;
            if (!old) i.sampleMs = now;
            if (!frozen && Double.isFinite(i.leftTps) && Double.isFinite(i.rightTps)) {
                left += ms * i.leftTps / 1000;
                right += ms * i.rightTps / 1000;
                i.leftTicks = (int) Math.round(left);
                i.rightTicks = (int) Math.round(right);
            }
            Output prev = o;
            o = machine.step(now, i);
            String at = " at " + now + " ms " + o.state + "/" + o.reason;
            check(o.low >= 0 && o.low <= o.high && o.high <= 4, "bounds" + at);
            check(Double.isFinite(o.leftTps) && Double.isFinite(o.rightTps)
                    && Math.abs(o.intake) <= 1 && o.leftTps >= 0 && o.rightTps >= 0, "range" + at);
            check((o.leftTps == 0) == (o.rightTps == 0), "both rollers" + at);
            check(!o.ready || (o.ball && i.poseOk && i.spin && i.allianceOk && o.leftOk && o.rightOk
                    && !o.busy && !o.fault), "ready interlock" + at);
            check(o.gate == null || (o.busy && (o.gate == c.open || o.gate == c.closed)), "gate" + at);
            check(!o.feeding || (i.poseOk && i.spin && i.gateOk && i.allianceOk
                    && o.leftTps > 0 && o.gate != null && o.gate == c.open), "stroke" + at);
            check(o.intake == 0 || (i.intakeOk && ((i.collect && i.safePickup)
                    || (i.reverse && !i.auto) || (o.feeding && c.feeder == Feeder.GATE_AND_INTAKE))), "intake" + at);
            if (o.feeding && (prev == null || !prev.feeding)) {
                strokes++;
                check(i.fire && prev != null && prev.ready, "fresh authorization" + at);
            }
            if (terminal || i.stop || o.fault || i.cancel) check(quiet(o), "not quiet" + at);
            terminal |= i.stop || o.fault;
            return o;
        }
        Output run(int ticks) {
            for (int k = 0; k < ticks; k++) tick(20);
            return o;
        }
        void spin() {
            i.spin = true;
            i.leftTps = 1000;
            i.rightTps = 900;
        }
        void ready() {
            spin();
            run(10);
            check(o.ready, "ready expected " + o.state + " " + o.reason);
        }
        void trigger() {
            i.fire = true;
            tick(20);
            check(o.busy && o.feeding && !o.ready, "trigger rejected " + o.reason);
        }
        void contact() {
            i.atGate = i.home = false;
            i.exit = true;
            i.leftTps = 620;
            i.rightTps = 530;
            run(4);
        }
        void recover() {
            i.home = true;
            i.exit = false;
            spin();
            run(21);
            check(!o.busy && !o.fault, "recovery failed " + o.reason);
        }
        void intake() {
            run(4);
            check(o.canCollect, "slot expected " + o.reason);
            i.collect = true;
            tick(20);
            check(o.intake > 0 && o.reserved && !o.canCollect, "reserve");
        }
        void passage() {
            i.entry = true;
            run(4);
            i.entry = false;
            run(4);
        }
        void stop() {
            i.stop = true;
            run(2);
            i.stop = false;
            i.collect = i.fire = i.spin = true;
            run(3);
            check(quiet(o), "terminal STOP");
        }
    }

    private static void unitsAndProfile() {
        Mechanisms.Encoder e = new Mechanisms.Encoder();
        e.counts = 28; e.gear = 20;
        check(e.rpm(560) == 60 && e.tps(60) == 560, "28 * 20");
        e.counts = 560; e.gear = 1;
        check(e.rpm(-560) == -60 && e.tps(-60) == -560, "560 * 1, signed");
        e.gear = 0;
        check(Double.isNaN(e.rpm(1)) && Double.isNaN(e.tps(1)), "zero gear");
        Row a = new Row("A", 100, 105, 450, 580), b = new Row("B", 110, 115, 700, 850);
        Row[] measured = {a, b};
        check(ShotTable.choose(measured, 105) == a && ShotTable.choose(measured, 110) == b, "edges");
        for (double d : new double[]{0, 99, 109, 116, Double.NaN, Double.POSITIVE_INFINITY}) {
            check(ShotTable.choose(measured, d) == null, "extrapolated untested position " + d);
        }
        check(ShotTable.choose(new Row[]{a, a}, 101) == null, "ambiguous table");
        check(ShotTable.choose(new Row[]{b, a}, 101) == null, "unsorted table");
        Config off = new Config();
        check(!off.feedBlock().isEmpty() && !off.rollerBlock().isEmpty() && !off.intakeBlock().isEmpty(), "passive");
        Config c = Fixture.configured();
        check(c.intakeBlock().isEmpty() && c.rollerBlock().isEmpty() && c.feedBlock().isEmpty(), "synthetic profile");
        c.jamAmps = 0;
        check(!c.intakeBlock().isEmpty(), "zero current threshold");
        c.intakeEnabled = false;
        check(c.feedBlock().isEmpty(), "separate gate without intake");
        c.feeder = Feeder.GATE_AND_INTAKE;
        check(!c.feedBlock().isEmpty(), "shared requires intake");
        c = Fixture.configured();
        c.tested = new Row[]{new Row("INVALID", 120, 120, 0, 900)};
        check(!c.rollerBlock().isEmpty(), "zero target");
        Rig r = new Rig(c, 1, 0);
        r.spin(); r.i.fire = true;
        r.run(20);
        check(quiet(r.o), "zero target spun");
        c = Fixture.configured();
        c.open = c.closed;
        check(!c.feedBlock().isEmpty(), "no gate travel");
        c = Fixture.configured();
        c.openMs = Integer.MAX_VALUE;
        check(!c.feedBlock().isEmpty(), "overflow");
        c = Fixture.configured();
        c.maxSampleMs = -1;
        check(!c.rollerBlock().isEmpty(), "negative age limit");
        c = Fixture.configured();
        c.feeder = Feeder.UNKNOWN;
        check(!c.feedBlock().isEmpty(), "unknown mechanism");
        c = Fixture.configured();
        c.left.gear = Double.POSITIVE_INFINITY;
        check(!c.rollerBlock().isEmpty(), "infinite gearing");
        c = Fixture.configured();
        c.exitSensor = false;
        check(!c.feedBlock().isEmpty(), "unobservable exit");
        c = Fixture.configured();
        c.left.maxTps = 800;
        check(!c.rollerBlock().isEmpty(), "unreachable target");
    }

    private static void debounce() {
        Beam b = new Beam();
        b.sample(false, 0, 30, 100);
        b.sample(false, 30, 30, 100);
        check(b.is(false) && !b.fell, "initial clear is not an event");
        b.sample(true, 40, 30, 100);
        for (int k = 0; k < 20; k++) b.sample(true, 40, 30, 100);
        check(!b.rose && !b.is(false) && !b.is(true), "duplicate sample");
        b.sample(false, 50, 30, 100);
        check(!b.is(false) && !b.fell, "bounce");
        b.sample(true, 60, 30, 100);
        b.sample(true, 90, 30, 100);
        check(b.rose && b.is(true), "qualified rise");
        b.sample(true, 90, 30, 100);
        check(!b.rose, "one event");
        b.sample(false, 90, 30, 100);
        check(!b.is(true), "raw edge same timestamp");
        b.sample(false, 300, 30, 100);
        check(!b.is(false) && !b.fell, "gap re-arms");
    }

    private static void isolatedPickups() {
        Rig r = new Rig(2);
        r.intake();
        check(r.o.low == 2 && r.o.high == 3, "reserved upper bound");
        r.i.entry = true;
        r.tick(20);
        r.i.entry = false;
        r.run(4);
        check(r.o.collected == 0 && r.o.reserved, "bounce did not count");
        r.passage();
        check(r.o.collected == 1 && r.o.low == 3 && r.o.high == 3 && quiet(r.o), "one complete pulse");
        r.run(10);
        check(r.o.collected == 1 && !r.o.reserved && quiet(r.o), "held RB cannot pick second");
        r.i.collect = false;
        r.intake();
        check(r.o.high == 4 && !r.o.canCollect, "fourth at mouth");
        r.passage();
        check(r.o.collected == 2 && r.o.low == 4 && r.o.exact, "two passages");
        r.i.collect = false;
        r.run(3);
        r.i.collect = true;
        r.run(5);
        check(quiet(r.o) && !r.o.canCollect && r.o.high == 4, "fifth prohibited");
    }

    private static void limits() {
        for (int[] pair : new int[][]{{4, 0}, {2, 2}, {0, 4}, {-1, 0}, {0, -1}, {Integer.MAX_VALUE, 1}}) {
            Config c = Fixture.configured();
            c.capacity = 10;
            Rig r = new Rig(c, pair[0], pair[1]);
            r.run(5);
            r.i.collect = true;
            r.run(10);
            check(quiet(r.o) && !r.o.canCollect, "invalid or full load");
        }
        Config c = Fixture.configured();
        c.capacity = 0;
        Rig r = new Rig(c, 0, 0);
        r.run(4); r.i.collect = true; r.run(4);
        check(quiet(r.o) && !r.o.reserved, "unknown capacity");
        c.capacity = 1;
        r = new Rig(c, 1, 0);
        r.run(4); r.i.collect = true; r.run(4);
        check(quiet(r.o) && !r.o.reserved, "mechanical limit");
        r = new Rig(0);
        r.i.entry = true;
        r.run(5);
        r.i.entry = false;
        r.run(6);
        check(!r.o.canCollect && !r.o.exact, "uncommanded ball at startup");
        r = new Rig(0);
        r.i.intakeOk = false;
        r.run(5); r.i.collect = true; r.run(60);
        check(quiet(r.o) && r.o.collected == 0 && !r.o.canCollect, "no intake");
    }

    private static void lostObservation() {
        Rig r = new Rig(0);
        r.i.auto = true;
        r.intake();
        r.i.safePickup = false;
        r.run(75);
        check(quiet(r.o) && r.o.collected == 0 && r.o.reserved, "lost camera is not a capture");
        r.i.safePickup = true;
        r.run(5);
        check(quiet(r.o), "no restart without reconciliation");
        r = new Rig(0);
        r.i.auto = true;
        r.intake();
        r.i.entry = true;
        r.run(4);
        r.i.safePickup = false;
        r.tick(20);
        check(quiet(r.o) && r.o.collected == 0, "stale frame while verifying");
        r.i.entry = false;
        r.run(4);
        check(quiet(r.o) && r.o.collected == 1 && !r.o.reserved, "independent beam");
        r = new Rig(0);
        r.i.safePickup = false;
        r.run(4); r.i.collect = true; r.run(20);
        check(quiet(r.o) && !r.o.reserved, "mixed / wrong color");
        r = new Rig(0);
        r.intake();
        r.i.intakeOk = false;
        r.tick(20);
        check(r.o.fault && quiet(r.o), "intake disconnected");
    }

    private static void jams() {
        Rig r = new Rig(0);
        r.intake();
        r.i.entry = true;
        r.run(22);
        check(r.o.fault && "ENTRY_JAM".equals(r.o.reason) && r.o.collected == 0, "two touching balls");
        r.i.entry = false; r.i.reverse = true; r.i.collect = false;
        r.run(10);
        check(quiet(r.o) && r.o.fault, "no auto retry");
        r = new Rig(0);
        r.intake();
        r.run(55);
        check(r.o.fault && "PICKUP_TIMEOUT".equals(r.o.reason), "timeout");
        for (double amps : new double[]{5, 8, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            r = new Rig(0);
            r.intake();
            r.i.intakeAmps = amps;
            r.run(2);
            check(quiet(r.o) && r.o.fault, "current " + amps);
        }
    }

    private static void reverseAndEmpty() {
        Rig r = new Rig(1);
        r.run(5);
        r.i.reverse = true;
        r.run(2);
        check(r.o.intake < 0 && !r.o.exact && !r.o.ball && r.o.low == 0, "reverse invalidates tracking");
        r.run(20);
        check(quiet(r.o), "bounded reverse");
        r.i.reverse = false;
        r.run(4);
        r.i.confirmEmpty = true;
        r.tick(20);
        check(!r.o.exact, "blocked beam denies empty");
        r.i.atGate = r.i.confirmEmpty = false;
        r.run(4);
        r.i.confirmEmpty = true;
        r.tick(20);
        check(r.o.exact && r.o.high == 0 && r.o.low == 0, "empty check");
        r.i.confirmEmpty = false;
        r.i.collect = r.i.reverse = true;
        r.run(5);
        check(quiet(r.o), "conflicting commands");
        r.i.collect = false;
        r.run(3);
        check(quiet(r.o), "conflict needs release");
    }

    private static void sensorReconciliation() {
        Rig r = new Rig(-1);
        r.i.atGate = true;
        r.run(5);
        check(!r.o.ball && !r.o.exact, "AUTO count must not leak into TELEOP");
        r.i.stationary = false;
        r.i.confirmBall = true;
        r.run(2);
        r.i.stationary = true;
        r.run(3);
        check(!r.o.exact, "held check while moving");
        r.i.confirmBall = false;
        r.tick(20);
        r.i.confirmBall = true;
        r.i.rightTps = 30;
        r.tick(20);
        check(!r.o.exact, "coasting roller");
        r.i.rightTps = 0;
        r.i.confirmBall = false;
        r.tick(20);
        r.i.confirmBall = true;
        r.run(4);
        check(r.o.exact && r.o.ball && r.o.low == 1 && r.o.collected == 0 && quiet(r.o), "one manual cross-check");
        r.i.confirmBall = false;
        r.ready();
        check(r.strokes == 0, "confirmation never fires");
        Rig next = new Rig(-1);
        next.i.auto = true;
        next.i.atGate = true;
        next.run(4);
        next.i.confirmBall = true;
        next.run(4);
        next.spin(); next.run(10);
        check(!next.o.ball && !next.o.exact && quiet(next.o), "no manual reconciliation in AUTO");
    }

    private static void velocity() {
        Rig r = new Rig(1);
        r.spin();
        r.i.rightTps = 700;
        r.run(15);
        check(!r.o.ready && r.o.leftOk && !r.o.rightOk, "right lag");
        r.i.rightTps = 900;
        r.tick(20);
        r.i.rightTps = 730;
        r.i.fire = true;
        r.tick(20);
        check(!r.o.ready && !r.o.busy, "single good tick");
        r.i.rightTps = 900;
        r.run(10);
        check(r.o.ready && r.strokes == 0, "early X consumed");
        r.i.leftTps = 950;
        r.tick(20);
        check(r.o.ready, "exit hysteresis");
        r.i.leftTps = 930;
        r.tick(20);
        check(!r.o.ready, "left lost");
        r.i.leftTps = 1000;
        r.tick(20);
        check(!r.o.ready, "continuous stability required");
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1, 1501}) {
            r = new Rig(1);
            r.ready();
            r.i.rightTps = bad;
            r.i.fire = true;
            r.run(2);
            check(r.o.fault && quiet(r.o), "bad roller speed " + bad);
        }
        r = new Rig(1);
        r.spin();
        r.i.rightTps = 0;
        r.run(65);
        check(r.o.fault && "SPIN_TIMEOUT".equals(r.o.reason), "frozen zero");
        r = new Rig(1);
        r.ready();
        r.i.rollersOk = false;
        r.i.fire = true;
        r.tick(20);
        check(r.o.fault && quiet(r.o), "encoder disconnect");
    }

    private static void encoderReadDelays() {
        Rig r = new Rig(1);
        r.spin();
        r.frozen=true;
        for (int n=1;n<=12;n++) {
            // The loop is periodic but the IMU and distance reads delay alternate samples.
            r.i.encoderDelayMs=(n%2)*8;
            int measuredAt=20*n+(int)r.i.encoderDelayMs;
            r.i.leftTicks=measuredAt;
            r.i.rightTicks=(int)Math.round(measuredAt*.9);
            r.tick(20);
            check(!r.o.fault,"variable Hub latency");
        }
        check(r.o.ready && r.strokes==0,"both rollers stable under jitter");
        r.i.encoderDelayMs=r.c.maxSampleMs;
        r.i.fire=true;
        r.tick(20);
        check(r.o.fault && r.o.reason.equals("ENCODER_DELAY") && quiet(r.o),"late pair cannot authorize");
    }

    private static void clocksAndTicks() {
        Rig r = new Rig(1);
        r.spin();
        r.frozen = true;
        r.run(3);
        check(r.o.fault && "ENCODER_DELTA".equals(r.o.reason), "velocity vs position");
        r = new Rig(1);
        r.spin();
        r.frozen = true;
        for (int n = 0; n < 160; n++) r.tick(1);
        check(r.o.fault && "ENCODER_WINDOW".equals(r.o.reason), "quantization cannot hide freeze");
        r = new Rig(1);
        r.left = r.right = Integer.MAX_VALUE - 90;
        r.ready();
        check(r.o.ready, "counter wrap");
        r.old = r.frozen = true; r.i.fire = true;
        r.tick(20);
        check(!r.o.busy, "stale velocity reuse");
        r.run(6);
        check(r.o.fault && quiet(r.o), "stale measurement");
        r = new Rig(1);
        r.ready(); r.i.fire = true;
        r.tick(-1);
        check(r.o.fault && quiet(r.o), "negative delta");
        r = new Rig(1);
        r.ready(); r.i.fire = true;
        r.tick(101);
        check(r.o.fault && quiet(r.o), "loop watchdog");
        r = new Rig(1);
        r.ready(); r.i.fire = true;
        r.old = true; r.i.sampleMs += 1000;
        r.tick(20);
        check(r.o.fault && quiet(r.o), "future sample");
    }

    private static void lastMoment() {
        for (int k = 0; k < 10; k++) {
            Rig r = new Rig(1);
            r.ready();
            r.i.fire = true;
            switch (k) {
                case 0: r.i.poseOk = false; break;
                case 1: r.i.home = false; break;
                case 2: r.i.atGate = false; break;
                case 3: r.i.exit = true; break;
                case 4: r.i.gateOk = false; break;
                case 5: r.i.allianceOk = false; break;
                case 6: r.i.entry = true; break;
                case 7: r.i.atGate = null; break;
                case 8: r.i.cancel = true; break;
                case 9: r.i.rightTps = 0; break;
                default: throw new AssertionError();
            }
            r.tick(20);
            check(!r.o.ready && !r.o.feeding && r.o.gate == null, "interlock " + k);
            r.i.poseOk = r.i.home = r.i.atGate = r.i.gateOk = r.i.allianceOk = true;
            r.i.exit = r.i.entry = r.i.cancel = false;
            r.i.rightTps = 900;
            r.run(10);
            check(r.strokes == 0, "stale request " + k);
        }
    }

    private static void oneShot() {
        Rig r = new Rig(2);
        r.ready();
        r.trigger();
        check(r.o.low == 1 && r.o.high == 2 && !r.o.exact && !r.o.ball, "in-flight bounds");
        r.contact();
        r.recover();
        check(r.o.released == 1 && r.o.low == 1 && r.o.high == 1, "confirmed release");
        r.i.atGate = true;
        r.run(25);
        check(r.strokes == 1 && r.o.ready, "held X after recovery");
        r.i.fire = false;
        r.tick(20);
        r.trigger();
        r.i.fire = false; r.tick(20);
        r.i.fire = true; r.tick(20);
        r.contact();
        r.recover();
        r.run(10);
        check(r.strokes == 2 && r.o.released == 2 && !r.o.ready && r.o.high == 0, "double click consumed");
    }

    private static void autoPreload() {
        Rig r = new Rig(Fixture.configured(), 1, 3);
        r.i.auto = true;
        r.ready();
        check(r.o.collected == 0 && r.o.high == 4 && r.o.ball, "real preload");
        r.trigger(); r.contact(); r.recover();
        check(r.o.released == 1 && r.o.collected == 0 && r.o.low == 3 && !r.o.ball, "outside only");
        r.i.fire = false;
        r.run(5);
        r.i.fire = true;
        r.run(10);
        check(r.strokes == 1 && quiet(r.o), "no timers trigger new shot");
        r = new Rig(Fixture.configured(), 0, 4);
        r.i.auto = true;
        r.spin(); r.i.fire = true;
        r.run(1500);
        check(quiet(r.o) && r.strokes == 0 && r.o.collected == 0, "30 s no onboard load");
    }

    private static void manualBall() {
        Config c = Fixture.configured();
        c.ballSensor = false;
        c.manualBall = true;
        Rig r = new Rig(c, -1, -1);
        r.i.atGate = null;
        r.spin();
        r.run(10);
        check(!r.o.ready && !r.o.ball, "manual evidence missing");
        r.i.confirmBall = true;
        r.tick(20);
        check(r.o.ready && r.o.ball && !r.o.busy, "manual evidence");
        r.run(25);
        check(!r.o.ready && !r.o.ball, "expired while held");
        r.i.confirmBall = false;
        r.tick(20);
        r.i.confirmBall = true;
        r.tick(20);
        r.i.poseOk = false;
        r.tick(20);
        r.i.poseOk = true;
        r.run(3);
        check(!r.o.ready, "pose loss destroys authorization");
        r.i.confirmBall = false;
        r.tick(20);
        r.i.confirmBall = true;
        r.tick(20);
        r.trigger(); r.contact(); r.recover();
        r.run(5);
        check(r.o.released == 1 && !r.o.ball && !r.o.ready && !r.o.exact, "one manual event only");
        r = new Rig(c, 1, 0);
        r.i.auto = true;
        r.i.atGate = null;
        r.spin(); r.run(12);
        r.i.confirmBall = true;
        r.run(3); r.i.fire = true; r.run(6);
        check(quiet(r.o) && !r.o.ready && r.strokes == 0, "manual evidence in AUTO");
    }

    private static void shared() {
        Config c = Fixture.configured();
        c.feeder = Feeder.GATE_AND_INTAKE;
        c.pushMs = 80;
        c.feedPower = .4;
        Rig r = new Rig(c, 1, 0);
        r.ready(); r.trigger();
        r.i.home = false;
        r.run(6);
        check(r.o.intake == 0 && r.o.gate == c.open, "allow gate to open first");
        r.tick(20);
        check(r.o.intake == .4 && r.o.feeding, "timed push");
        r.i.exit = true; r.i.atGate = false;
        r.run(4);
        check(r.o.intake == 0 && r.o.gate == c.closed, "no intake while closing");
        r.recover();
        check(r.o.released == 1, "shared release");
        r = new Rig(c, 1, 0);
        r.ready(); r.trigger(); r.i.intakeAmps = 6;
        r.tick(20);
        check(r.o.fault && quiet(r.o), "shared overcurrent");
        r = new Rig(c, 0, 0);
        r.i.rightTps = 5;
        r.run(4);
        r.i.collect = true;
        r.run(3);
        check(quiet(r.o) && !r.o.reserved, "shared path coasting");
    }

    private static void sharedFailClosed() {
        Config c = Fixture.configured();
        c.feeder = Feeder.GATE_AND_INTAKE;
        c.pushMs = 80;
        c.feedPower = .4;
        for (int k = 0; k < 4; k++) {
            Rig r = new Rig(c, 1, 0);
            r.ready();
            r.trigger();
            if (k != 0) r.i.home = false;
            if (k == 1) r.i.exit = true;
            if (k == 2) r.i.rightTps = 720;
            if (k == 3) r.i.atGate = false;
            r.run(7);
            check(r.o.fault && r.o.intake == 0, "shared interlock before push " + k);
        }
        Rig r = new Rig(c, 1, 0);
        r.ready(); r.trigger(); r.i.home = false;
        r.run(7);
        check(r.o.intake == c.feedPower, "initial push");
        r.i.exit = true;
        r.tick(20);
        check(r.o.intake == 0, "no push after raw exit");
        r.i.exit = false;
        r.tick(20);
        check(r.o.intake == 0, "no resumed push on exit bounce");
        r = new Rig(1);
        r.ready(); r.trigger(); r.i.leftTps = 0;
        r.tick(20);
        check(r.o.fault && quiet(r.o), "contact stall");
    }

    private static void intakeOnly() {
        Config c = new Config();
        c.capacity = 1;
        c.intakeEnabled = c.entrySeparated = true;
        c.jamAmps = 4;
        c.inPower = .25;
        c.maxSampleMs = 100;
        c.maxCollectMs = 800;
        Rig r = new Rig(c, 0, 0);
        r.intake();
        r.i.collect = false;
        r.run(6);
        check(r.o.reserved && r.o.high == 1 && r.o.low == 0 && r.o.collected == 0, "unmeasured intake");
        r.i.confirmEmpty = true;
        r.tick(20);
        check(r.o.exact && r.o.high == 0, "manual intake reconciliation");
        r = new Rig(c, 0, 0);
        r.i.auto = true;
        r.run(4); r.i.collect = true; r.run(8);
        check(!r.o.canCollect && quiet(r.o), "no auto pickup without entry sensor");
    }

    private static void emptyRollerCheck() {
        Config c = Fixture.configured();
        c.feedEnabled = false;
        c.capacity = 0;
        Rig r = new Rig(c, -1, -1);
        r.run(4);
        r.i.spin = true;
        r.tick(20);
        check(quiet(r.o), "unverified empty bench");
        r.i.spin = false;
        r.run(2);
        r.i.confirmEmpty = true;
        r.tick(20);
        check(r.o.high == 0 && !r.o.canCollect, "empty with unknown capacity");
        r.i.confirmEmpty = false;
        r.spin(); r.run(10);
        check(r.o.leftTps > 0 && !r.o.ready, "verified empty stand");
        r.i.fire = true;
        r.tick(20);
        check(!r.o.feeding && r.o.gate == null, "no fire in spin-only stage");
        r.i.fire = false;
        r.i.atGate = true;
        r.tick(20);
        check(quiet(r.o), "bench must stop on occupancy");
        r.i.atGate = false;
        r.run(5);
        check(quiet(r.o), "no automatic bench restart");
        r = new Rig(c, -1, -1);
        r.i.atGate = true;
        r.run(4);
        r.i.confirmEmpty = true;
        r.tick(20);
        r.i.confirmEmpty = false;
        r.spin(); r.run(10);
        check(quiet(r.o), "false empty rejected");
    }

    private static void inconsistentSensors() {
        Rig r = new Rig(1);
        r.i.exit = true;
        r.run(4);
        check(!r.o.canCollect && !r.o.exact, "blocked exit from initialization");
        r.i.exit = false;
        r.run(5);
        r.i.collect = true;
        r.run(4);
        check(quiet(r.o), "clear alone cannot reconcile load");
        r = new Rig(1);
        r.run(4);
        r.i.atGate = false;
        r.run(4);
        check(!r.o.ball && !r.o.exact && !r.o.canCollect, "lost ball without exit");
        r = new Rig(0);
        r.intake();
        r.i.home = false;
        r.tick(20);
        check(quiet(r.o) && r.o.fault, "gate left home during intake");
        r = new Rig(0);
        r.intake();
        r.i.exit = true;
        r.tick(20);
        check(quiet(r.o) && r.o.fault, "raw exit during intake");
        r = new Rig(1);
        r.ready();
        r.old = r.frozen = true;
        r.i.rightTps = 0;
        r.tick(20);
        check(!r.o.ready && quiet(r.o), "contradiction at same timestamp");
    }

    private static void strokeFaults() {
        for (int k = 0; k < 8; k++) {
            Rig r = new Rig(1);
            r.ready(); r.trigger();
            switch (k) {
                case 0: r.i.poseOk = false; break;
                case 1: r.i.spin = false; break;
                case 2: r.i.cancel = true; break;
                case 3: r.i.exit = null; break;
                case 4: r.i.gateOk = false; break;
                case 5: r.i.entry = true; break;
                case 6: r.i.exit = true; r.run(20); break;
                case 7: r.run(36); break;
                default: throw new AssertionError();
            }
            r.tick(20);
            check(r.o.fault && quiet(r.o) && r.o.released == 0, "interrupted " + k);
            r.i.cancel = false;
            r.i.fire = false;
            r.run(3);
            r.i.fire = true;
            r.run(5);
            check(r.strokes == 1, "unsafe retry");
        }
        Rig r = new Rig(2);
        r.ready(); r.trigger(); r.contact();
        r.i.exit = false;
        r.run(3);
        r.i.exit = true;
        r.run(4);
        check(r.o.fault && "DOUBLE_EXIT".equals(r.o.reason), "second pulse within one stroke");
        r = new Rig(2);
        r.ready(); r.trigger();
        r.i.exit = true;
        r.run(4);
        r.i.exit = false;
        r.run(40);
        check(r.o.fault && !r.o.ready, "stuck position / gate sensor");
    }

    private static void everyStop() {
        for (int k = 0; k < 10; k++) {
            Rig r = new Rig(1);
            switch (k) {
                case 0: break;
                case 1: r.intake(); break;
                case 2: r.intake(); r.i.entry = true; r.run(4); break;
                case 3: r.i.reverse = true; r.run(2); break;
                case 4: r.i.spin = true; r.run(3); break;
                case 5: r.spin(); r.run(3); break;
                case 6: r.ready(); break;
                case 7: r.ready(); r.trigger(); break;
                case 8: r.ready(); r.trigger(); r.contact(); r.run(4); break;
                case 9: r.ready(); r.trigger(); r.contact(); r.run(11); break;
                default: throw new AssertionError();
            }
            check(!r.terminal, "premature stop " + k);
            r.stop();
        }
    }

    private static void stress() {
        Random rng = new Random(SEED);
        for (int pass = 0; pass < 200; pass++) {
            Rig r = new Rig(2);
            r.ready();
            try {
                for (int t = 0; t < 70; t++) {
                    r.i.fire = rng.nextInt(3) == 0;
                    r.i.poseOk = rng.nextInt(17) > 0;
                    r.i.stop = rng.nextInt(120) == 0;
                    r.i.cancel = rng.nextInt(64) == 0;
                    r.i.leftTps = 995 + rng.nextInt(11);
                    r.i.rightTps = 895 + rng.nextInt(11);
                    if (r.o.feeding) {
                        r.i.home = r.i.atGate = false;
                        r.i.exit = true;
                    } else if (r.o.busy) {
                        r.i.home = true;
                        r.i.exit = false;
                    } else {
                        r.i.atGate = r.o.low > 0;
                    }
                    r.tick(10 + rng.nextInt(36));
                    check(r.strokes <= 2, "unconfirmed additional stroke");
                }
                r.stop();
            } catch (Throwable err) {
                throw new AssertionError("seed=" + SEED + " pass=" + pass + " nowMs=" + r.now, err);
            }
        }
    }

    public static void main(String[] args) {
        test("units and profile", MechanismsTest::unitsAndProfile);
        test("debounce", MechanismsTest::debounce);
        test("isolated pickups", MechanismsTest::isolatedPickups);
        test("limits", MechanismsTest::limits);
        test("lost observation", MechanismsTest::lostObservation);
        test("jams", MechanismsTest::jams);
        test("reverse and empty", MechanismsTest::reverseAndEmpty);
        test("reconciliation", MechanismsTest::sensorReconciliation);
        test("velocity", MechanismsTest::velocity);
        test("encoder read delays", MechanismsTest::encoderReadDelays);
        test("clocks and encoder positions", MechanismsTest::clocksAndTicks);
        test("last moment", MechanismsTest::lastMoment);
        test("one shot", MechanismsTest::oneShot);
        test("preload", MechanismsTest::autoPreload);
        test("manual ball", MechanismsTest::manualBall);
        test("shared", MechanismsTest::shared);
        test("shared premature release", MechanismsTest::sharedFailClosed);
        test("manual intake only", MechanismsTest::intakeOnly);
        test("empty roller check", MechanismsTest::emptyRollerCheck);
        test("inconsistent sensors", MechanismsTest::inconsistentSensors);
        test("stroke faults", MechanismsTest::strokeFaults);
        test("STOP", MechanismsTest::everyStop);
        test("stroke stress", MechanismsTest::stress);
        System.out.println("MechanismsTest PASS scenarios=" + scenarios + " assertions=" + checks
                + " stress=200 seed=" + SEED);
    }
}

package tests;

import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.scoring.ShotTable;

/** Synthetic numbers for JVM tests ONLY. Never install as a hardware profile. */
public final class Fixture {
    private Fixture() {}

    public static Mechanisms.Config configured() {
        Mechanisms.Config c = new Mechanisms.Config();
        c.capacity = 4;
        c.debounceMs = 30;
        c.maxSampleMs = 100;
        c.maxBeamMs = 300;
        c.intakeEnabled = c.entrySensor = c.entrySeparated = true;
        c.inPower = .3;
        c.outPower = -.2;
        c.jamAmps = 5;
        c.maxCollectMs = 1000;
        c.maxReverseMs = 300;
        c.rollersEnabled = c.independent = true;
        c.left.counts = c.right.counts = 60;
        c.left.gear = c.right.gear = 1;
        c.left.maxTps = c.right.maxTps = 1500;
        c.tested = new ShotTable.Row[] {new ShotTable.Row("SIM", 120, 120, 1000, 900)};
        c.chosenCm = 120;
        c.enterFraction = .03;
        c.leaveFraction = .06;
        c.positionFraction = .25;
        c.stableMs = 120;
        c.maxSpinMs = 1200;
        c.feedEnabled = c.ballSensor = c.exitSensor = c.homeSensor = true;
        c.oneBallVerified = true;
        c.feeder = Mechanisms.Feeder.GATE_ONLY;
        c.contactFraction = .3;
        c.closed = .32;
        c.open = .58;
        c.manualMs = 500;
        c.openMs = 140;
        c.closeMs = 100;
        c.recoverMs = 180;
        c.exitTimeoutMs = 700;
        return c;
    }
}

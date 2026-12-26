package org.firstinspires.ftc.teamcode;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.vision.BallColor;
import org.firstinspires.ftc.teamcode.vision.BallDetectionConfig;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;

public final class BallChaseControllerTest {
    private static final BallDetectionConfig CFG = BallDetectionConfig.yellowTest();

    private static TrackedBall ball(int id, int x, int radius) {
        return new TrackedBall(id, BallColor.YELLOW, x, 280, radius, false, 1,
                0.8, 50, 0, 0, 50, 0, 0, 4, false);
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void tick(BallChaseController c, int ms, TrackedBall... balls) {
        long t = ms * 1000000L;
        c.update(t, t, Arrays.asList(balls), balls.length);
        check(c.vx >= 0 && c.vy == 0 && Math.abs(c.left()) <= 1 && Math.abs(c.right()) <= 1, "limits");
        if (c.state == BallChaseController.State.CHASE) {
            check(c.left() >= 0 && c.right() >= 0, "both sides forward in CHASE");
        }
    }

    public static void main(String[] args) {
        check(Math.abs(BallChaseController.wrap(Math.PI + .2) + Math.PI - .2) < 1e-8, "wrap");
        BallChaseController c = new BallChaseController(CFG);
        tick(c, 100, ball(1, 320, 18));
        check(c.vx > 0 && c.vx <= .08 && c.left() == c.right() && c.left() > 0, "forward/ramp");
        for (int side : new int[]{-1, 1}) {
            c = new BallChaseController(CFG);
            tick(c, 100, ball(1, 320 + side * 75, 35));
            check(c.vx > 0 && c.omega * side > 0 && (c.left() - c.right()) * side < 0, "steering");
            tick(c, 140, ball(2, 320 - side * 120, 65), ball(1, 320 + side * 65, 35));
            check(c.lockedId == 1, "target lock");
            tick(c, 180, ball(2, 320 - side * 120, 65));
            check(c.state == BallChaseController.State.HOLD && c.vx == 0, "loss debounce");
            tick(c, 480);
            check(c.omega * side > 0 && c.vx == 0, "search last side");
            for (int ms = 520; ms <= 1040; ms += 40) tick(c, ms);
            check(c.omega * side < 0, "reverse sweep");
            tick(c, 1060, ball(1, 320, 30));
            check(c.omega == 0 && c.vx > 0, "cancel search on capture");
            for (int ms = 1080; ms <= 1320; ms += 20) tick(c, ms, ball(1, 320 + side * 110, 76));
            check(c.state == BallChaseController.State.CHASE && c.omega * side > 0, "near steering");
        }
        c = new BallChaseController(CFG);
        for (int ms = 100; ms <= 400; ms += 50) tick(c, ms, ball(1, 320, 32));
        double fast = c.vx;
        tick(c, 450, ball(1, 320, 88));
        check(c.vx < fast, "brake");
        tick(c, 500, ball(1, 320, 108));
        tick(c, 900);
        check(c.state == BallChaseController.State.ARRIVED && c.left() == 0 && c.right() == 0, "stop latch");
        c = new BallChaseController(CFG);
        tick(c, 100, ball(1, 320, 30));
        c.update(400000000L, 100000000L, Arrays.asList(ball(1, 320, 30)), 1);
        check(c.state == BallChaseController.State.WAIT_CAMERA && c.vx == 0 && c.omega == 0, "stale");
        c = new BallChaseController(CFG);
        c.update(100000000L, 100000000L, Arrays.<TrackedBall>asList(), 1);
        check(c.state == BallChaseController.State.CONFIRM && c.omega == 0, "wait for second detection");
        TrackedBall close = new TrackedBall(4, BallColor.YELLOW, 320, 438, 84, true, .5,
                .43, 35, 0, 0, 35, 0, 0, 2, false);
        tick(c, 160, close);
        check(c.state == BallChaseController.State.CHASE && c.lockedId == 4, "partial close ball");
        for (int ms = 200; ms < 900; ms += 40) tick(c, ms);
        check(c.state == BallChaseController.State.NEAR_HOLD && c.left() == 0 && c.right() == 0, "near loss");
        tick(c, 920, close);
        check(c.lockedId == 4 && c.vx > 0, "near reacquisition");
        tick(c, 1820);
        check(c.state == BallChaseController.State.NO_TARGET, "bounded near hold");
        TrackedBall weak = new TrackedBall(4, BallColor.YELLOW, 320, 260, 26, false, 1,
                .56, 100, 0, 0, 100, 0, 0, 6, false);
        c = new BallChaseController(CFG);
        for (int ms = 100; ms <= 500; ms += 40) tick(c, ms, weak);
        double normal = c.vx;
        tick(c, 540, ball(4, 320, 26));
        c.update(560000000L, 540000000L, Arrays.asList(ball(4, 320, 26)), 1);
        tick(c, 580, ball(4, 320, 26));
        check(c.vx == normal, "no boost on repeated frames");
        for (int ms = 620; ms <= 900; ms += 40) tick(c, ms, ball(4, 320, 26));
        check(c.vx > normal && c.vx == BallChaseController.MAX_FORWARD, "stable boost");
        BallChaseController.Pid pid = new BallChaseController.Pid(1, 1, 0, .01, .3);
        for (int i = 0; i < 100; i++) pid.run(2, .02);
        check(pid.integral == 0 && pid.run(0, .02) == 0, "anti-windup");
        System.out.println("BallChaseControllerTest PASS");
    }
}

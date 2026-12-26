package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.util.Range;

import org.firstinspires.ftc.teamcode.vision.BallVisionProcessor;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;

import java.util.Locale;

public class BallCollector {

    static final String LEFT_MOTOR = "left_drive";
    static final String RIGHT_MOTOR = "right_drive";
    static final String LEFT_BACK_MOTOR = "left_drive";
    static final String RIGHT_BACK_MOTOR = "right_drive";
    static final String INTAKE_MOTOR = "intake";
    static final DcMotorSimple.Direction LEFT_DIRECTION = DcMotorSimple.Direction.REVERSE;
    static final DcMotorSimple.Direction RIGHT_DIRECTION = DcMotorSimple.Direction.FORWARD;
    static final DcMotorSimple.Direction LEFT_BACK_DIRECTION = DcMotorSimple.Direction.REVERSE;
    static final DcMotorSimple.Direction RIGHT_BACK_DIRECTION = DcMotorSimple.Direction.FORWARD;
    static final DcMotorSimple.Direction INTAKE_DIRECTION = DcMotorSimple.Direction.FORWARD;

    static final double INTAKE_POWER = 1.0;

    static final double MAX_AUTO_DRIVE = 0.35;
    static final double MAX_AUTO_TURN = 0.30;
    static final double TURN_GAIN = 0.012;
    static final double DRIVE_GAIN = 0.008;
    static final double TURN_FIRST_DEG = 15;
    static final double COLLECT_START_CM = 30;
    static final double COLLECT_ALIGN_DEG = 6;
    static final double LOST_BELOW_CM = 45;
    static final double COLLECT_POWER = 0.30;
    static final long COLLECT_MS = 1500;
    static final long SETTLE_MS = 500;
    static final double SEARCH_TURN_POWER = 0.22;
    static final long SEARCH_TURN_MS = 350;
    static final long SEARCH_LOOK_MS = 300;
    static final int MAX_BALLS = 0;
    static final long STALE_MS = 400;

    private enum Step { SEARCH, APPROACH, COLLECT, SETTLE }

    private final DcMotor left, right, leftBack, rightBack, intake;
    private final BallVisionProcessor balls;

    private Step step = Step.SEARCH;
    private long stepAt = System.currentTimeMillis();
    private int lockedId = -1;
    private int collectedId = -1;
    private double lastRange = Double.MAX_VALUE, lastBearing = 0;
    private long lastSeenAt = 0;
    private int searchSide = 1;
    private int collected = 0;
    private long lastFrame = -1, lastFrameAt = System.currentTimeMillis();
    private String status = "";
    private double leftPower, rightPower, intakePower;

    public BallCollector(HardwareMap hardwareMap, BallVisionProcessor balls) {
        this.balls = balls;
        left = hardwareMap.get(DcMotor.class, LEFT_MOTOR);
        right = hardwareMap.get(DcMotor.class, RIGHT_MOTOR);
        leftBack = hardwareMap.get(DcMotor.class, LEFT_BACK_MOTOR);
        rightBack = hardwareMap.get(DcMotor.class, RIGHT_BACK_MOTOR);
        intake = hardwareMap.tryGet(DcMotor.class, INTAKE_MOTOR);
        left.setDirection(LEFT_DIRECTION);
        right.setDirection(RIGHT_DIRECTION);
        leftBack.setDirection(LEFT_BACK_DIRECTION);
        rightBack.setDirection(RIGHT_BACK_DIRECTION);
        for (DcMotor m : new DcMotor[]{left, right, leftBack, rightBack}) {
            m.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
            m.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        }
        if (intake != null) {
            intake.setDirection(INTAKE_DIRECTION);
            intake.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
            intake.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);
        }
        stop();
    }

    public void collectStep() {
        long now = System.currentTimeMillis();
        long frame = balls.getFrameCount();
        if (frame != lastFrame) {
            lastFrame = frame;
            lastFrameAt = now;
        }
        boolean fresh = now - lastFrameAt < STALE_MS;

        TrackedBall target = null;
        for (TrackedBall b : balls.getBalls()) {
            if (b.id == lockedId && b.id != collectedId) {
                target = b;
            }
        }
        if (target == null && step != Step.COLLECT && step != Step.SETTLE) {
            TrackedBall best = balls.getBestTarget();
            if (best != null && best.id != collectedId) {
                target = best;
            }
        }

        double drive = 0, turn = 0, in = 0;
        if (step == Step.COLLECT) {
            drive = COLLECT_POWER;
            in = INTAKE_POWER;
            status = "collecting ball #" + lockedId;
            if (now - stepAt >= COLLECT_MS) {
                setStep(Step.SETTLE, now);
            }
        } else if (step == Step.SETTLE) {
            in = INTAKE_POWER;
            status = "pulling ball #" + lockedId + " in";
            if (now - stepAt >= SETTLE_MS) {
                collected++;
                collectedId = lockedId;
                lockedId = -1;
                lastRange = Double.MAX_VALUE;
                setStep(Step.SEARCH, now);
            }
        } else if (isFull()) {
            status = "full (" + collected + " balls): stopped";
        } else if (!fresh) {
            status = "camera stalled: stopped";
        } else if (target == null) {
            if (step == Step.APPROACH && lastRange <= LOST_BELOW_CM
                    && Math.abs(lastBearing) <= TURN_FIRST_DEG && now - lastSeenAt < 500) {
                setStep(Step.COLLECT, now);
                status = "ball #" + lockedId + " went below the view: collecting";
            } else {
                if (step != Step.SEARCH) {
                    setStep(Step.SEARCH, now);
                }
                lockedId = -1;
                long t = (now - stepAt) % (SEARCH_TURN_MS + SEARCH_LOOK_MS);
                turn = t < SEARCH_TURN_MS ? searchSide * SEARCH_TURN_POWER : 0;
                status = "looking for a ball";
            }
        } else {
            step = Step.APPROACH;
            lockedId = target.id;
            lastRange = target.rangeCm;
            lastBearing = target.bearingDeg;
            lastSeenAt = now;
            searchSide = target.bearingDeg >= 0 ? 1 : -1;
            double side = Math.abs(target.bearingDeg);
            if (target.rangeCm <= COLLECT_START_CM && side <= COLLECT_ALIGN_DEG) {
                setStep(Step.COLLECT, now);
                status = "collecting ball #" + target.id;
            } else {
                turn = Range.clip(TURN_GAIN * target.bearingDeg, -MAX_AUTO_TURN, MAX_AUTO_TURN);
                double ahead = Range.clip(DRIVE_GAIN * (target.rangeCm - COLLECT_START_CM), 0, MAX_AUTO_DRIVE);
                drive = side >= TURN_FIRST_DEG ? 0 : ahead * (1 - side / TURN_FIRST_DEG);
                status = "driving to ball #" + target.id + (target.predicted ? " (not seen this frame)" : "")
                        + ": " + describe(target);
            }
        }
        apply(drive, turn, in);
    }

    public void manual(double drive, double turn, double intake) {
        long now = System.currentTimeMillis();
        setStep(Step.SEARCH, now);
        lockedId = -1;
        status = "driving by hand";
        apply(drive, turn, intake);
    }

    public void stop() {
        apply(0, 0, 0);
    }

    public boolean isFull() {
        return MAX_BALLS > 0 && collected >= MAX_BALLS;
    }

    public int getCollected() {
        return collected;
    }

    public void resetCount() {
        collected = 0;
    }

    public boolean hasIntake() {
        return intake != null;
    }

    public String getStatus() {
        return status;
    }

    public String[] telemetryLines() {
        String count = MAX_BALLS > 0 ? collected + " of " + MAX_BALLS : String.valueOf(collected);
        String powers = String.format(Locale.US, "power: left %.2f  right %.2f  intake %.2f",
                leftPower, rightPower, intakePower);
        if (intake == null) {
            return new String[]{"balls collected: " + count, powers, intakeWarning()};
        }
        return new String[]{"balls collected: " + count, powers};
    }

    public static String intakeWarning() {
        return "NO intake motor \"" + INTAKE_MOTOR + "\" in the configuration: running without intake";
    }

    public static String describe(TrackedBall b) {
        return String.format(Locale.US, "%s %.0f cm, %+.0f deg%s", b.color, b.rangeCm, b.bearingDeg,
                b.partial ? ", partly in view" : "");
    }

    private void setStep(Step s, long now) {
        step = s;
        stepAt = now;
    }

    private void apply(double drive, double turn, double in) {
        double l = drive + turn, r = drive - turn;
        double max = Math.max(1.0, Math.max(Math.abs(l), Math.abs(r)));
        leftPower = l / max;
        rightPower = r / max;
        intakePower = intake != null ? Range.clip(in, -1, 1) : 0;
        left.setPower(leftPower);
        leftBack.setPower(leftPower);
        right.setPower(rightPower);
        rightBack.setPower(rightPower);
        if (intake != null) {
            intake.setPower(intakePower);
        }
    }
}
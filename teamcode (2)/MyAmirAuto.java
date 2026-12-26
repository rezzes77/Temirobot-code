
package org.firstinspires.myamircode.teamcode;

import android.util.Size;

import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.Servo;

import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.opencv.ColorBlobLocatorProcessor;
import org.firstinspires.ftc.robotcore.external.hardware.camera.controls.ExposureControl;
import org.firstinspires.ftc.vision.opencv.ColorRange;
import org.firstinspires.ftc.vision.opencv.ImageRegion;
import org.opencv.core.RotatedRect;

import java.util.ArrayList;
import java.util.List;

@Autonomous(name = "MyAmirAuto", group = "Amir")
public class MyAmirAuto extends LinearOpMode {


    private static final String CAMERA_NAME = "Webcam 1";

    private static final int CAM_WIDTH = 320;
    private static final int CAM_HEIGHT = 240;

    private static final double MIN_BLOB_AREA = 500;
    private static final double MAX_BLOB_AREA = 50000;
    private static final double MAX_ASPECT = 1.6;

    private static final int BALLS_TO_COLLECT = 4;

    private static final long COLLECT_TIMEOUT_MS = 17000;

    private static final double APPROACH_POWER = 0.65;
    private static final double TURN_GAIN = 0.65;
    private static final double SEARCH_TURN_POWER = 0.35;

    private static final double CLOSE_Y = 180;

    private static final long PICKUP_PUSH_MS = 350;
    private static final long AFTER_PICKUP_PAUSE_MS = 100;

    private static final long CONFIRM_MS = 100;
    private static final double LOST_PICKUP_Y = 130;

    private static final long APPROACH_TIMEOUT_MS = 3000;

    private static final double SHOOTER_POWER = -1.0;
    private static final double SHOOTER_RIGHT_SCALE = 0.85;

    private static final double INTAKE_POWER = 1.0;

    private static final long SHOOTER_SPINUP_MS = 500;
    private static final long FIRE_MS = 3000;

    private static final double SERVO_HOME = 0.85;
    private static final double SERVO_ACTIVE = 0.3;

    private static final double DRIVE_POWER = 0.5;
    private static final long PARK_MS = 800;


    private DcMotor frontLeft;
    private DcMotor frontRight;
    private DcMotor backLeft;
    private DcMotor backRight;

    private DcMotor intake;
    private DcMotor shooterLeft;
    private DcMotor shooterRight;

    private Servo servo;


    private ColorBlobLocatorProcessor purpleLocator;
    private ColorBlobLocatorProcessor greenLocator;

    private VisionPortal visionPortal;

    private int rawBlobCount = 0;

    @Override
    public void runOpMode() {


        frontLeft = hardwareMap.get(DcMotor.class, "frontLeft");

        frontRight = hardwareMap.tryGet(DcMotor.class, "AmirRight");

        if (frontRight == null) {
            frontRight = hardwareMap.get(DcMotor.class, "frontRight");
        }

        backLeft = hardwareMap.get(DcMotor.class, "backLeft");
        backRight = hardwareMap.get(DcMotor.class, "backRight");

        intake = hardwareMap.get(DcMotor.class, "shooterLeft");
        shooterLeft = hardwareMap.get(DcMotor.class, "intake");
        shooterRight = hardwareMap.get(DcMotor.class, "shooterRight");

        servo = hardwareMap.get(Servo.class, "servo");

        frontLeft.setDirection(DcMotorSimple.Direction.REVERSE);
        backLeft.setDirection(DcMotorSimple.Direction.FORWARD);

        frontRight.setDirection(DcMotorSimple.Direction.FORWARD);
        backRight.setDirection(DcMotorSimple.Direction.REVERSE);

        shooterLeft.setDirection(DcMotorSimple.Direction.FORWARD);
        shooterRight.setDirection(DcMotorSimple.Direction.REVERSE);

        intake.setDirection(DcMotorSimple.Direction.FORWARD);

        frontLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        frontRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        backLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        backRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);

        intake.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);

        shooterLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);
        shooterRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);

        servo.setPosition(SERVO_HOME);

        stopAll();


        purpleLocator = new ColorBlobLocatorProcessor.Builder()
                .setTargetColorRange(ColorRange.ARTIFACT_PURPLE)
                .setContourMode(
                        ColorBlobLocatorProcessor.ContourMode.EXTERNAL_ONLY)
                .setRoi(ImageRegion.entireFrame())
                .setDrawContours(true)
                .setBlurSize(5)
                .build();

        greenLocator = new ColorBlobLocatorProcessor.Builder()
                .setTargetColorRange(ColorRange.ARTIFACT_GREEN)
                .setContourMode(
                        ColorBlobLocatorProcessor.ContourMode.EXTERNAL_ONLY)
                .setRoi(ImageRegion.entireFrame())
                .setDrawContours(true)
                .setBlurSize(5)
                .build();

        visionPortal = new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, CAMERA_NAME))
                .setCameraResolution(new Size(CAM_WIDTH, CAM_HEIGHT))
                .addProcessors(purpleLocator, greenLocator)
                .build();

        telemetry.addLine("MY AMIR AUTO READY");
        telemetry.addLine("Camera ON");
        telemetry.addLine("Press PLAY");
        telemetry.update();

        waitForStart();

        if (isStopRequested()) {
            stopAll();
            visionPortal.close();
            return;
        }

        long matchStart = System.currentTimeMillis();


        status("SEARCHING BALLS");

        int collected = collectBalls();

        visionPortal.close();

        if (!opModeIsActive()) {
            stopAll();
            return;
        }


        status("SERVO ACTIVE");

        servo.setPosition(SERVO_ACTIVE);

        sleepMs(200);

        if (!opModeIsActive()) {
            stopAll();
            return;
        }


        status("SHOOTER START");

        setShooter(SHOOTER_POWER);

        sleepMs(SHOOTER_SPINUP_MS);

        if (!opModeIsActive()) {
            stopAll();
            return;
        }


        status("FIRING BALLS");

        intake.setPower(INTAKE_POWER);

        sleepMs(FIRE_MS);


        stopAll();


        long elapsed = System.currentTimeMillis() - matchStart;

        if (opModeIsActive() && elapsed + PARK_MS < 29500) {

            status("PARKING");

            setDrive(DRIVE_POWER, DRIVE_POWER);

            sleepMs(PARK_MS);

            setDrive(0, 0);
        }

        stopAll();

        telemetry.addData("Collected", collected);
        telemetry.addLine("AUTO FINISHED");
        telemetry.update();
    }


    private int collectBalls() {

        int collected = 0;

        long start = System.currentTimeMillis();

        long seenSince = -1;
        long approachStart = -1;

        boolean approachedFar = false;

        double lastY = 0;

        intake.setPower(0);

        while (opModeIsActive()
                && collected < BALLS_TO_COLLECT
                && System.currentTimeMillis() - start < COLLECT_TIMEOUT_MS) {

            RotatedRect ball = findClosestBall();

            long now = System.currentTimeMillis();


            if (ball == null) {

                seenSince = -1;

                if (approachedFar && lastY >= LOST_PICKUP_Y) {

                    status("PICKING UP");

                    intake.setPower(INTAKE_POWER);

                    setDrive(APPROACH_POWER, APPROACH_POWER);

                    sleepMs(PICKUP_PUSH_MS);

                    setDrive(0, 0);

                    collected++;

                    approachedFar = false;
                    approachStart = -1;

                    intake.setPower(0);

                    status("BALL COLLECTED");

                    sleepMs(AFTER_PICKUP_PAUSE_MS);

                    continue;
                }

                intake.setPower(0);

                setDrive(
                        SEARCH_TURN_POWER,
                        -SEARCH_TURN_POWER
                );

                showVision("SEARCHING", collected, null);

                idle();

                continue;
            }


            if (seenSince < 0) {
                seenSince = now;
            }

            if (now - seenSince < CONFIRM_MS) {

                setDrive(
                        SEARCH_TURN_POWER,
                        -SEARCH_TURN_POWER
                );

                idle();

                continue;
            }

            double cx = ball.center.x;
            double cy = ball.center.y;

            lastY = cy;


            if (cy >= CLOSE_Y) {

                if (!approachedFar) {

                    intake.setPower(0);

                    setDrive(
                            SEARCH_TURN_POWER,
                            -SEARCH_TURN_POWER
                    );

                    showVision("IGNORING CLOSE OBJECT", collected, ball);

                    continue;
                }

                status("COLLECTING");

                intake.setPower(INTAKE_POWER);

                setDrive(APPROACH_POWER, APPROACH_POWER);

                sleepMs(PICKUP_PUSH_MS);

                setDrive(0, 0);

                collected++;

                approachedFar = false;
                approachStart = -1;

                intake.setPower(0);

                status("BALL COLLECTED");

                sleepMs(AFTER_PICKUP_PAUSE_MS);

                continue;
            }


            approachedFar = true;

            if (approachStart < 0) {
                approachStart = now;
            }

            if (now - approachStart > APPROACH_TIMEOUT_MS) {

                intake.setPower(0);

                drive(0.35, -0.35, 400);

                approachStart = -1;
                approachedFar = false;
                seenSince = -1;

                continue;
            }

            double error =
                    (cx - CAM_WIDTH / 2.0) /
                    (CAM_WIDTH / 2.0);

            double turn = error * TURN_GAIN;

            double left = clamp(APPROACH_POWER + turn);
            double right = clamp(APPROACH_POWER - turn);

            intake.setPower(INTAKE_POWER);

            setDrive(left, right);

            showVision("MOVING TO BALL", collected, ball);

            idle();
        }

        setDrive(0, 0);
        intake.setPower(0);

        telemetry.addData("TOTAL BALLS", collected);
        telemetry.update();

        return collected;
    }


    private RotatedRect findClosestBall() {

        List<ColorBlobLocatorProcessor.Blob> blobs =
                new ArrayList<>();

        blobs.addAll(purpleLocator.getBlobs());
        blobs.addAll(greenLocator.getBlobs());

        rawBlobCount = blobs.size();

        ColorBlobLocatorProcessor.Util.filterByArea(
                MIN_BLOB_AREA,
                MAX_BLOB_AREA,
                blobs
        );

        RotatedRect best = null;

        for (ColorBlobLocatorProcessor.Blob blob : blobs) {

            RotatedRect box = blob.getBoxFit();

            double w = box.size.width;
            double h = box.size.height;

            if (w <= 0 || h <= 0) {
                continue;
            }

            double aspect = w / h;

            if (aspect > MAX_ASPECT ||
                    aspect < 1.0 / MAX_ASPECT) {
                continue;
            }

            if (best == null ||
                    box.center.y > best.center.y) {

                best = box;
            }
        }

        return best;
    }


    private void setDrive(double left, double right) {

        frontLeft.setPower(left);
        backLeft.setPower(left);

        frontRight.setPower(right);
        backRight.setPower(right);
    }

    private void drive(double left, double right, long ms) {

        setDrive(left, right);

        sleepMs(ms);

        setDrive(0, 0);
    }

    private void setShooter(double power) {

        shooterLeft.setPower(power);

        shooterRight.setPower(
                power * SHOOTER_RIGHT_SCALE
        );
    }

    private double clamp(double value) {

        return Math.max(-1.0, Math.min(1.0, value));
    }

    private void stopAll() {

        setDrive(0, 0);

        intake.setPower(0);

        setShooter(0);

        servo.setPosition(SERVO_HOME);
    }

    private void sleepMs(long ms) {

        long end = System.currentTimeMillis() + ms;

        while (opModeIsActive() &&
                System.currentTimeMillis() < end) {

            idle();
        }
    }

    private void status(String message) {

        telemetry.addData("STATUS", message);

        telemetry.update();
    }

    private void showVision(
            String state,
            int collected,
            RotatedRect ball) {

        telemetry.addData("STATUS", state);

        telemetry.addData(
                "BALLS",
                "%d / %d",
                collected,
                BALLS_TO_COLLECT
        );

        telemetry.addData("RAW BLOBS", rawBlobCount);

        if (ball != null) {

            telemetry.addData(
                    "BALL POSITION",
                    "X: %.0f Y: %.0f",
                    ball.center.x,
                    ball.center.y
            );

        } else {

            telemetry.addLine("BALL NOT FOUND");
        }

        telemetry.update();
    }
}

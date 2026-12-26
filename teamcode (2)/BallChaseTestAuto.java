package org.firstinspires.ftc.teamcode;

import android.util.Size;
import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.util.RobotLog;
import java.util.Locale;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.teamcode.vision.BallDetectionConfig;
import org.firstinspires.ftc.teamcode.vision.BallVisionProcessor;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;
import org.firstinspires.ftc.vision.VisionPortal;
import java.util.List;

@Autonomous(name = "Ball Chase Test", group = "Test")
public class BallChaseTestAuto extends LinearOpMode {
    private static final double MAX_TEST_SECONDS = 60.0;
    @Override
    public void runOpMode() {
        DcMotor[] drive = findDrive();
        if (drive == null) return;
        String driveLayout = drive.length == 2 ? "2 motors (Ball Drive)" : "4 motors (MyAmircode)";
        BallDetectionConfig cfg = BallDetectionConfig.yellowTest();
        BallVisionProcessor balls = new BallVisionProcessor(cfg);
        VisionPortal portal = null;
        try {
            setDrivePower(drive, 0, 0);
            drive[0].setDirection(DcMotorSimple.Direction.REVERSE);
            drive[1].setDirection(DcMotorSimple.Direction.FORWARD);
            if (drive.length == 4) {
                drive[2].setDirection(DcMotorSimple.Direction.FORWARD);
                drive[3].setDirection(DcMotorSimple.Direction.REVERSE);
            }
            for (DcMotor motor : drive) {
                motor.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
                motor.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
            }
            telemetry.setMsTransmissionInterval(100);
            telemetry.addData("Opening", "%s %dx%d MJPEG", cfg.webcamName, cfg.width, cfg.height);
            telemetry.update();
            portal = new VisionPortal.Builder()
                    .setCamera(hardwareMap.get(WebcamName.class, cfg.webcamName))
                    .setCameraResolution(new Size(cfg.width, cfg.height))
                    .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                    .enableLiveView(false)
                    .addProcessor(balls)
                    .build();
            List<String> settings = BallVisionProcessor.applyCameraSettings(portal, cfg, this);
            BallChaseController chase = new BallChaseController(cfg);
            long startNs = 0;
            long nextLogNs = 0;
            long requireAfter = System.nanoTime();
            int errors = balls.getErrorCount();
            while (opModeInInit() || opModeIsActive()) {
                boolean active = isStarted();
                if (active && startNs == 0) {
                    startNs = System.nanoTime();
                    requireAfter = startNs;
                    chase.invalidate();
                }
                VisionPortal.CameraState camera = portal.getCameraState();
                BallVisionProcessor.Frame frame = balls.getFrameResult();
                long now = System.nanoTime();
                if (active && (isStopRequested() || now - startNs >= MAX_TEST_SECONDS * 1e9)) break;
                int currentErrors = balls.getErrorCount();
                if (camera != VisionPortal.CameraState.STREAMING || currentErrors != errors) {
                    requireAfter = now;
                    errors = currentErrors;
                }
                double ageMs = frame == null ? -1 : (now - frame.captureNanos) / 1e6;
                boolean ready = frame != null && frame.captureNanos > requireAfter
                        && ageMs >= 0 && ageMs <= BallChaseController.MAX_AGE * 1000;
                if (!ready) {
                    chase.invalidate();
                } else if (active) {
                    chase.update(now, frame.captureNanos, frame.tracks, frame.detectionCount);
                }
                if (active) {
                    if (!opModeIsActive()) break;
                    setDrivePower(drive, chase.left(), chase.right());
                }
                if (now >= nextLogNs) {
                    nextLogNs = now + 100000000L;
                    int count = ready ? frame.detectionCount : 0;
                    String line = String.format(Locale.US,
                            "state=%s err_x=%.1f err_y=%.1f err_yaw=%.3f age_ms=%.0f "
                            + "cmd_vx=%.2f cmd_vy=%.2f cmd_omega=%.2f det_count=%d id=%d conf=%.2f",
                            active ? chase.state.name() : "INIT", chase.errX, chase.errY,
                            chase.errYaw, ageMs, chase.vx, chase.vy, chase.omega, count, chase.lockedId, chase.confidence);
                    RobotLog.ii("BallChase", line);
                    telemetry.addData("Drive", driveLayout);
                    telemetry.addData("Camera", "%s %dx%d MJPEG %s", cfg.webcamName,
                            cfg.width, cfg.height, camera);
                    telemetry.addData("FPS", "%.1f", portal.getFps());
                    telemetry.addData("Vision", ready ? "READY" : "WAIT / STALE");
                    telemetry.addData("Errors", errors);
                    if (errors > 0) telemetry.addLine(balls.getLastError());
                    if (active) {
                        telemetry.addData("Seconds left", "%.1f", MAX_TEST_SECONDS - (now - startNs) * 1e-9);
                    } else {
                        for (String setting : settings) telemetry.addLine(setting);
                        TrackedBall preview = ready ? balls.getBestTarget() : null;
                        if (preview != null) {
                            telemetry.addData("YELLOW", "x=%.0f y=%.0f r=%.1f px conf=%.2f",
                                    preview.centerX, preview.centerY, preview.radiusPx, preview.confidence);
                        } else {
                            telemetry.addData("Target", "none");
                        }
                    }
                    telemetry.addLine(line);
                    telemetry.addData("L / R", "%+.2f / %+.2f", chase.left(), chase.right());
                    telemetry.update();
                }
                sleep(active ? 15 : 40);
            }
        } finally {
            try {
                stopDrive(drive);
            } finally {
                try {
                    if (portal != null) portal.close();
                } finally {
                    balls.close();
                }
            }
        }
    }

    private DcMotor[] findDrive() {
        DcMotor left = hardwareMap.tryGet(DcMotor.class, "left_drive");
        DcMotor right = hardwareMap.tryGet(DcMotor.class, "right_drive");


        DcMotor frontLeft = hardwareMap.tryGet(DcMotor.class, "frontLeft");
        DcMotor frontRight = hardwareMap.tryGet(DcMotor.class, "AmirRight");
        if (frontRight == null) {
            frontRight = hardwareMap.tryGet(DcMotor.class, "frontRight");
        }
        DcMotor backLeft = hardwareMap.tryGet(DcMotor.class, "backLeft");
        DcMotor backRight = hardwareMap.tryGet(DcMotor.class, "backRight");
        if (frontLeft != null && frontRight != null && backLeft != null && backRight != null
                && frontLeft != frontRight && frontLeft != backLeft && frontLeft != backRight
                && frontRight != backLeft && frontRight != backRight && backLeft != backRight) {
            return new DcMotor[]{frontLeft, frontRight, backLeft, backRight};
        }

        if (left != null && right != null && left != right) {
            return new DcMotor[]{left, right};
        }
        while (opModeInInit()) {
            telemetry.addLine("Drive unavailable. Check active Robot Configuration.");
            telemetry.addLine("Expected: left_drive + right_drive");
            telemetry.addLine("Or: frontLeft + AmirRight/frontRight + backLeft + backRight");
            telemetry.update();
            sleep(50);
        }
        return null;
    }

    private static void setDrivePower(DcMotor[] drive, double left, double right) {
        for (int i = 0; i < drive.length; i += 2) {
            drive[i].setPower(left);
            drive[i + 1].setPower(right);
        }
    }

    private static void stopDrive(DcMotor[] drive) {
        RuntimeException firstFailure = null;
        for (DcMotor motor : drive) {
            try {
                motor.setPower(0);
            } catch (RuntimeException failure) {
                if (firstFailure == null) firstFailure = failure;
            }
        }
        if (firstFailure != null) throw firstFailure;
    }
}



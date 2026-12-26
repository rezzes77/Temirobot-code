package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import java.util.logging.Level;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import org.firstinspires.ftc.teamcode.vision.BallDetectionConfig;
import org.firstinspires.ftc.teamcode.vision.BallVisionProcessor;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;
import org.firstinspires.ftc.vision.VisionPortal;

import java.util.List;

@TeleOp(name = "Ball Drive", group = "Drive")
public class BallDriveTeleOp extends LinearOpMode {

    static final double MAX_HAND_POWER = 1.0;

    @Override
    public void runOpMode() {
        BallDetectionConfig config = new BallDetectionConfig();
        BallVisionProcessor balls = new BallVisionProcessor(config);
        BallCollector robot = new BallCollector(hardwareMap, balls);
        VisionPortal portal = BallVisionProcessor.buildPortal(hardwareMap, config, balls);
        telemetry.setMsTransmissionInterval(100);
        telemetry.addLine("Waiting for the camera...");
        telemetry.update();
        List<String> cameraStatus = BallVisionProcessor.applyCameraSettings(portal, config, this);

        while (opModeInInit()) {
            TrackedBall t = balls.getBestTarget();
            telemetry.addData("FPS", "%.1f", portal.getFps());
            for (String s : cameraStatus) {
                telemetry.addLine(s);
            }
            if (!robot.hasIntake()) {
                telemetry.addLine(BallCollector.intakeWarning());
            }
            telemetry.addData("nearest ball", t == null ? "none" : BallCollector.describe(t));
            telemetry.addLine("Press START. Then: sticks drive, bumpers run the intake, hold A to collect balls on its own.");
            telemetry.update();
            sleep(50);
        }

        while (opModeIsActive()) {
            if (gamepad1.y) {
                robot.resetCount();
            }
            if (gamepad1.a) {
                robot.collectStep();
            } else {
                double intake = gamepad1.right_bumper ? 1 : gamepad1.left_bumper ? -1 : 0;
                robot.manual(-gamepad1.left_stick_y * MAX_HAND_POWER, gamepad1.right_stick_x * MAX_HAND_POWER,
                        intake * BallCollector.INTAKE_POWER);
            }

            TrackedBall nearest = balls.getBestTarget();
            telemetry.addLine(gamepad1.a ? robot.getStatus()
                    : "driving by hand (hold A to collect balls on its own)");
            for (String s : robot.telemetryLines()) {
                telemetry.addLine(s);
            }
            telemetry.addData("nearest ball", nearest == null ? "none" : BallCollector.describe(nearest));
            telemetry.addData("FPS", "%.1f", portal.getFps());
            telemetry.update();
            sleep(20);
        }

        robot.stop();
        portal.close();
        balls.close();
    }
}

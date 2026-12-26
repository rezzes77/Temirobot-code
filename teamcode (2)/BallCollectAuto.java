package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;

import org.firstinspires.ftc.teamcode.vision.BallDetectionConfig;
import org.firstinspires.ftc.teamcode.vision.BallVisionProcessor;
import org.firstinspires.ftc.teamcode.vision.TrackedBall;
import org.firstinspires.ftc.vision.VisionPortal;

import java.util.List;

@Autonomous(name = "Ball Collect", group = "Drive")
public class BallCollectAuto extends LinearOpMode {

    static final double TIME_LIMIT_S = 0;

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
            telemetry.addLine("Press START: the robot looks for balls and collects them on its own.");
            telemetry.update();
            sleep(50);
        }

        long start = System.currentTimeMillis();
        String end = "stopped";
        while (opModeIsActive()) {
            double seconds = (System.currentTimeMillis() - start) / 1000.0;
            if (TIME_LIMIT_S > 0 && seconds >= TIME_LIMIT_S) {
                end = "time is up";
                break;
            }
            if (robot.isFull()) {
                end = "full";
                break;
            }
            robot.collectStep();

            telemetry.addLine(robot.getStatus());
            for (String s : robot.telemetryLines()) {
                telemetry.addLine(s);
            }
            telemetry.addData("time", "%.1f s", seconds);
            telemetry.addData("FPS", "%.1f", portal.getFps());
            telemetry.update();
            sleep(20);
        }

        robot.stop();
        if (opModeIsActive()) {
            telemetry.addLine("Done (" + end + "): " + robot.getCollected() + " balls collected.");
            telemetry.update();
        }
        portal.close();
        balls.close();
        while (opModeIsActive()) {
            sleep(50);
        }
    }
}

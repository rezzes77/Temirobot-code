package org.firstinspires.ftc.teamcode.vision;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.vision.VisionPortal;

import java.util.List;
import java.util.Locale;

@TeleOp(name = "Ball Color Tuner", group = "Vision")
public class BallColorTuner extends LinearOpMode {

    @Override
    public void runOpMode() {
        BallDetectionConfig config = new BallDetectionConfig();
        BallVisionProcessor balls = new BallVisionProcessor(config);
        balls.setTunerOverlay(true);
        VisionPortal portal = BallVisionProcessor.buildPortal(hardwareMap, config, balls);

        telemetry.setMsTransmissionInterval(100);
        telemetry.setDisplayFormat(Telemetry.DisplayFormat.MONOSPACE);
        telemetry.addLine("Waiting for the camera...");
        telemetry.update();

        List<String> cameraStatus = BallVisionProcessor.applyCameraSettings(portal, config, this);

        BallColor[] all = BallColor.values();
        int selected = 0;
        int savedFrames = 0;
        boolean lastA = false, lastX = false, lastLeft = false, lastRight = false;

        while (opModeInInit() || opModeIsActive()) {
            boolean a = gamepad1.a, x = gamepad1.x, left = gamepad1.dpad_left, right = gamepad1.dpad_right;
            if (left && !lastLeft) {
                selected = (selected + all.length - 1) % all.length;
            }
            if (right && !lastRight) {
                selected = (selected + 1) % all.length;
            }
            if (a && !lastA) {
                balls.requestSample();
            }
            if (x && !lastX) {
                savedFrames++;
                portal.saveNextFrameRaw(String.format(Locale.US, "BallFrame-%04d", savedFrames));
            }
            lastA = a;
            lastX = x;
            lastLeft = left;
            lastRight = right;

            BallColor color = all[selected];
            telemetry.addLine("dpad L/R: color   A: sample   X: save frame");
            telemetry.addData("color", color);
            for (BallDetectionConfig.HsvRange r : config.colors) {
                if (r.color == color) {
                    telemetry.addData("now", r.toString());
                }
            }

            double[] s = balls.getLastSample();
            if (s == null) {
                telemetry.addLine("No sample yet. Cover the square with a ball and press A.");
            } else {
                telemetry.addData("samples", balls.getSampleCount());
                telemetry.addData("measured", "H %.0f (%+.0f..%+.0f)  S %.0f-%.0f  V %.0f-%.0f",
                        s[0], s[1], s[2], s[3], s[5], s[6], s[8]);
                telemetry.addData("suggest", BallDetector.suggestRange(color, s).toString());
            }

            telemetry.addData("saved frames", savedFrames == 0 ? "none"
                    : String.format(Locale.US, "%d, last /sdcard/VisionPortal-BallFrame-%04d.png", savedFrames, savedFrames));
            for (String line : cameraStatus) {
                telemetry.addLine(line);
            }
            telemetry.addData("balls seen", balls.getBalls().size());
            telemetry.addData("errors", "%d %s", balls.getErrorCount(), balls.getLastError());
            telemetry.update();
            sleep(50);
        }

        portal.close();
        balls.close();
    }
}

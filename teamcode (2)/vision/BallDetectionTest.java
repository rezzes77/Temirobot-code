package org.firstinspires.ftc.teamcode.vision;

import android.util.Size;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.vision.VisionPortal;

import java.util.List;
import java.util.Locale;

@TeleOp(name = "Ball Detection Test", group = "Vision")
public class BallDetectionTest extends LinearOpMode {

    @Override
    public void runOpMode() {
        BallDetectionConfig config = BallDetectionConfig.yellowTest();
        BallVisionProcessor balls = new BallVisionProcessor(config);
        VisionPortal portal = new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, config.webcamName))
                .setCameraResolution(new Size(config.width, config.height))
                .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                .enableLiveView(false)
                .addProcessor(balls)
                .build();

        telemetry.setMsTransmissionInterval(100);
        telemetry.setDisplayFormat(Telemetry.DisplayFormat.MONOSPACE);
        telemetry.addLine("Waiting for the camera...");
        telemetry.update();

        List<String> cameraStatus = BallVisionProcessor.applyCameraSettings(portal, config, this);
        double[] limit = balls.getRangeLimit();
        double[] outlineLimit = balls.getOutlineRangeLimit();

        while (opModeInInit() || opModeIsActive()) {
            List<TrackedBall> list = balls.getBalls();
            double[] ms = balls.getStageMs();

            telemetry.addData("Yellow", "%dx%d MJPEG %s", config.width, config.height, portal.getCameraState());
            telemetry.addData("FPS", "%.1f", portal.getFps());
            StringBuilder stages = new StringBuilder();
            for (int i = 0; i < ms.length; i++) {
                stages.append(String.format(Locale.US, "%s %.1f  ", BallVisionProcessor.STAGE_NAMES[i], ms[i]));
            }
            telemetry.addData("ms", stages.toString());
            telemetry.addData("errors", "%d %s", balls.getErrorCount(), balls.getLastError());
            for (String s : cameraStatus) {
                telemetry.addLine(s);
            }
            telemetry.addData("lens", balls.getCalibrationNote());
            telemetry.addData("limit", "min radius %.1f px = max range %.0f cm", limit[0], limit[1]);
            if (outlineLimit != null) {
                telemetry.addData("limit (white)", "min radius %.0f px = max range %.0f cm", outlineLimit[0], outlineLimit[1]);
            }
            if (!config.cameraMountConfigured) {
                telemetry.addLine("camera mount not set: floor size check is off");
            }

            TrackedBall target = balls.getBestTarget();
            telemetry.addData("target", target == null ? "none"
                    : String.format(Locale.US, "#%d %s %.0f cm at %+.1f deg", target.id, target.color, target.rangeCm, target.bearingDeg));

            telemetry.addData("balls", list.size());
            telemetry.addLine(" id color   cm   deg   px conf cm/s");
            for (TrackedBall b : list) {
                telemetry.addLine(String.format(Locale.US, "%3d %-6s %4.0f %+5.1f %4.0f %.2f %4.0f%s%s",
                        b.id, b.color, b.rangeCm, b.bearingDeg, b.radiusPx, b.confidence, b.speedCmPerSec(),
                        b.partial ? " PARTIAL" : "", b.predicted ? " PRED" : ""));
            }
            telemetry.update();
            sleep(50);
        }

        portal.close();
        balls.close();
    }
}

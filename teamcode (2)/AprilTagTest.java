package org.firstinspires.ftc.teamcode;

import android.util.Size;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.AngleUnit;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.apriltag.AprilTagDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagLibrary;
import org.firstinspires.ftc.vision.apriltag.AprilTagPoseFtc;
import org.firstinspires.ftc.vision.apriltag.AprilTagProcessor;
import java.util.List;

@TeleOp(name = "AprilTag Coordinates", group = "Vision")
public class AprilTagTest extends LinearOpMode {
    private static final double TAG_SIZE_CM = 8.0;
    private static final String CAMERA = "Webcam 1";

    @Override
    public void runOpMode() {
        AprilTagLibrary.Builder library = new AprilTagLibrary.Builder();
        for (int id = 30; id <= 33; id++) {
            library.addTag(id, "Tag " + id, TAG_SIZE_CM, DistanceUnit.CM);
        }
        AprilTagProcessor tags = new AprilTagProcessor.Builder()
                .setTagFamily(AprilTagProcessor.TagFamily.TAG_36h11)
                .setTagLibrary(library.build())
                .setOutputUnits(DistanceUnit.CM, AngleUnit.DEGREES)
                .setDrawTagOutline(true)
                .build();
        tags.setDecimation(1);
        VisionPortal portal = new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, CAMERA))
                .setCameraResolution(new Size(640, 480))
                .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                .enableLiveView(false)
                .addProcessor(tags)
                .build();
        try {
            telemetry.setMsTransmissionInterval(100);
            AprilTagDetection current = null;
            long received = 0;
            String status = "Waiting for frames";
            while (opModeInInit() || opModeIsActive()) {
                VisionPortal.CameraState state = portal.getCameraState();
                List<AprilTagDetection> fresh = tags.getFreshDetections();
                if (state != VisionPortal.CameraState.STREAMING) {
                    current = null;
                    status = "Waiting for camera";
                } else if (fresh != null) {
                    received = System.nanoTime();
                    current = null;
                    if (fresh.size() == 1) {
                        AprilTagDetection d = fresh.get(0);
                        if (d.id < 30 || d.id > 33) {
                            status = "Unknown ID " + d.id + " (use 30-33)";
                        } else if (d.ftcPose == null) {
                            status = "ID " + d.id + " detected, pose unavailable";
                        } else {
                            current = d;
                        }
                    } else {
                        status = fresh.isEmpty() ? "No tag" : "Multiple tags: show only one";
                    }
                } else if (System.nanoTime() - received > 350000000L) {
                    current = null;
                    status = "Waiting for fresh frames";
                }
                telemetry.addData("Camera", "%s 640x480 %s %.1f FPS", CAMERA, state, portal.getFps());
                telemetry.addData("Black square", "%.2f cm", TAG_SIZE_CM);
                if (current == null) {
                    telemetry.addData("Tag", status);
                } else {
                    AprilTagPoseFtc p = current.ftcPose;
                    double distance = Math.hypot(Math.hypot(p.x, p.y), p.z);
                    telemetry.addData("ID", current.id);
                    telemetry.addData("X right / Y forward / Z up (cm)", "%+.1f / %.1f / %+.1f", p.x, p.y, p.z);
                    telemetry.addData("Distance 3D", "%.1f cm", distance);
                    telemetry.addData("Bearing / elevation (deg)", "%+.1f / %+.1f", p.bearing, p.elevation);
                    telemetry.addData("Yaw / pitch / roll (deg)", "%+.1f / %+.1f / %+.1f", p.yaw, p.pitch, p.roll);
                }
                telemetry.update();
                sleep(40);
            }
        } finally {
            portal.close();
        }
    }
}

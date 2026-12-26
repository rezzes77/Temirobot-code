package org.firstinspires.ftc.teamcode.opmode;

import android.util.Size;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import java.util.List;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.apriltag.AprilTagClusterDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagGameDatabase;
import org.firstinspires.ftc.vision.apriltag.AprilTagProcessor;
import org.firstinspires.ftc.vision.apriltag.AprilTagSingleDetection;

/** Explicit camera opt-in. Raw identities only, including tags with no calibrated pose. */
@TeleOp(name="Temirobot VisionCheck", group="Diagnostics")
public final class VisionCheck extends DiagnosticMode {
    private VisionPortal portal;
    private AprilTagProcessor tags;
    private int releasedFor=-1, owner=-1;
    private String state="OFF";

    @Override void handleInput() {
        int id=gamepad1.getGamepadId();
        if (id<0 || (owner>=0 && owner!=id) || gamepad1.b || gamepad1.circle
                || gamepad1.start || gamepad1.back || gamepad1.guide || gamepad1.ps
                || gamepad1.share || gamepad1.options) {
            releasedFor=-1;
            if (portal!=null) release();
            return;
        }
        if (!gamepad1.a && !gamepad1.cross) { releasedFor=id; return; }
        if (releasedFor!=id) return;
        releasedFor=-1;
        if (portal!=null || !running()) return;
        WebcamName camera=inspectionCamera();
        CameraConfig c=profile().camera;
        if (camera==null) { state="Check camera name / port conflict"; return; }
        if (!c.dimensionsOk()) { state="Check resolution in profile"; return; }
        try {
            AprilTagProcessor.Builder builder=new AprilTagProcessor.Builder()
                    .setTagLibrary(AprilTagGameDatabase.getBioBuzzTagLibrary());
            if (c.lensOk()) builder.setLensIntrinsics(c.fx,c.fy,c.cx,c.cy);
            tags=builder.build();
            if (!running()) { release(); return; }
            portal=new VisionPortal.Builder().setCamera(camera)
                    .setCameraResolution(new Size(c.width,c.height))
                    .enableLiveView(false).setAutoStopLiveView(false).addProcessor(tags).build();
            owner=id;
        } catch (RuntimeException error) {
            release();
            state="Open failed / "+error.getClass().getSimpleName();
        }
    }

    @Override void report() {
        readings(Role.CAMERA);
        CameraConfig c=profile().camera;
        telemetry.addData("Profile checks","Lens %b / HIVE %b / POLLEN %b",c.lensOk(),c.hiveOk(),c.pollenOk());
        telemetry.addLine("Raw tags only. No range or aiming.");
        telemetry.addLine("After START release GP1 A/B. A opens, B closes.");
        if (portal!=null) {
            VisionPortal.CameraState current=portal.getCameraState();
            if (current==VisionPortal.CameraState.ERROR) {
                release();
                state="Camera error / check USB and resolution";
            } else {
                telemetry.addData("Camera","%s / %.1f fps",current,portal.getFps());
                if (current==VisionPortal.CameraState.STREAMING) reportTags(tags.getFreshDetections());
                return;
            }
        }
        telemetry.addData("Camera",state);
    }

    private void reportTags(List<AprilTagDetection> detections) {
        if (detections==null) { telemetry.addLine("Waiting for a fresh frame"); return; }
        telemetry.addData("Detections",detections.size());
        for (int i=0; i<Math.min(4,detections.size()); i++) {
            AprilTagDetection tag=detections.get(i);
            if (tag==null) continue;
            long age=System.nanoTime()-tag.frameAcquisitionNanoTime;
            String time=tag.frameAcquisitionNanoTime>0 && age>=0 ? age/1000000L+" ms" : "age unknown";
            if (tag instanceof AprilTagSingleDetection) {
                AprilTagSingleDetection single=(AprilTagSingleDetection)tag;
                telemetry.addData("Tag "+(i+1),"ID "+single.id+" / "+time);
            } else if (tag instanceof AprilTagClusterDetection) {
                AprilTagClusterDetection cluster=(AprilTagClusterDetection)tag;
                String name=cluster.metadata==null ? "unknown" : cluster.metadata.name;
                telemetry.addData("Cluster "+(i+1),name+" / "+cluster.percentClusterFound+"% / "+time);
            }
        }
    }

    @Override void release() {
        VisionPortal opened=portal;
        portal=null;
        tags=null;
        owner=releasedFor=-1;
        state="OFF";
        if (opened!=null) opened.close();
    }
}

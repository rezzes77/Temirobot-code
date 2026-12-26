package org.firstinspires.ftc.teamcode;

import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.robotcore.hardware.HardwareMap;
import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;
import static org.firstinspires.ftc.teamcode.BlackBallTracker.*;

public final class LimelightAdapter {
    private Limelight3A camera;
    private final Stream stream=new Stream();
    String status="not started";
    void open(HardwareMap map) {
        camera=map.get(Limelight3A.class,CAMERA);
        camera.setPollRateHz(POLL_HZ);
        camera.start();
        if (!camera.pipelineSwitch(PIPELINE)) throw new IllegalStateException("Pipeline switch failed");
    }
    Frame read(long now) {
        if (!camera.isConnected()) { status="disconnected"; return null; }
        LLResult r=camera.getLatestResult();
        if (r==null) { status="waiting for LLResult"; return null; }
        if (r.getPipelineIndex()!=PIPELINE) { status="wrong pipeline"; return null; }
        long stale=r.getStaleness();
        double capture=r.getCaptureLatency(), process=r.getTargetingLatency();
        if (stale<0 || !(capture>=0 && process>=0) || !(stale+capture+process<=FRAME_MS)) {
            status="bad latency"; return null;
        }
        Frame decoded=Frame.decode(now,stale+capture+process,r.getPipelineIndex(),
                r.isValid(),r.getPythonOutput());
        Frame f=stream.receive(now,r.getTimestamp(),decoded);
        status=f==null ? "bad packet / script 7301" : f.ageAt(now)>FRAME_MS ? "frozen" : "OK";
        return f;
    }
    void close() { if (camera!=null) camera.stop(); }
}

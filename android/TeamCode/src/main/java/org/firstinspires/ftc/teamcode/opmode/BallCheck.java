package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.hardware.limelightvision.LLStatus;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.hardware.Gamepad;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.firstinspires.ftc.teamcode.vision.LimelightBalls;

/** Camera-only diagnostic. Never uploads or edits the pipeline. */
@TeleOp(name="Temirobot BallCheck", group="Diagnostics")
public final class BallCheck extends DiagnosticMode {
    private static final String NAME="limelight";
    private Probe probe;
    private int releasedFor=-1, owner=-1;
    private String state="OFF";

    // The SDK's pipelineSwitch can block on USB. Never wait for it in the OpMode loop.
    private static final class Probe {
        final Limelight3A camera;
        final LimelightBalls balls=new LimelightBalls();
        final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
        volatile boolean closed;
        volatile LLStatus status;
        volatile long statusAt;
        volatile String note="Waiting for USB";
        private boolean selected;

        Probe(Limelight3A camera) { this.camera=camera; }

        void start() {
            camera.setPollRateHz(20);
            camera.start();
            if (!camera.isRunning()) throw new IllegalStateException("Camera poll failed");
            worker.scheduleWithFixedDelay(this::check,100,1000,TimeUnit.MILLISECONDS);
        }

        private void check() {
            try {
                if (closed || !camera.isConnected()) { status=null; return; }
                LLResult frame=camera.getLatestResult();
                if (frame==null) return;
                if (!selected) {
                    selected=true;
                    if (frame.getPipelineIndex()!=LimelightBalls.SLOT && !closed) {
                        note="Requesting slot 9";
                        if (!camera.pipelineSwitch(LimelightBalls.SLOT)) note="Switch failed. B then A to retry";
                    }
                }
                if (closed) return;
                LLStatus next=camera.getStatus();
                if (closed) return;
                statusAt=System.nanoTime();
                status=next;
                if (status!=null && status.getPipelineIndex()==LimelightBalls.SLOT) note="Slot 9";
                else note="Check slot. B then A to retry";
            } catch (RuntimeException error) {
                status=null;
                note="Status error. B then A to retry";
            }
        }

        void stop() {
            closed=true;
            worker.shutdownNow();
            camera.stop();
        }
    }

    @Override void handleInput() {
        Gamepad g=gamepad1;
        int id=g.getGamepadId();
        if (id<0 || (owner>=0 && owner!=id) || g.b || g.circle || g.start || g.back
                || g.guide || g.ps || g.share || g.options) {
            release();
            return;
        }
        if (probe!=null) return;
        double dead=profile().deadband;
        if (g.right_bumper || g.left_bumper || g.x || g.square || g.y || g.triangle
                || g.dpad_up || g.dpad_down || g.dpad_left || g.dpad_right
                || g.left_stick_button || g.right_stick_button
                || !(Math.abs(g.left_stick_x)<=dead && Math.abs(g.left_stick_y)<=dead
                && Math.abs(g.right_stick_x)<=dead && Math.abs(g.right_stick_y)<=dead
                && g.left_trigger<.1 && g.right_trigger<.1)) {
            releasedFor=-1;
            return;
        }
        if (!g.a && !g.cross) { releasedFor=id; return; }
        if (releasedFor!=id || !running()) return;
        releasedFor=-1;
        try {
            Limelight3A camera=hardwareMap.tryGet(Limelight3A.class,NAME);
            if (camera==null) { state="Missing limelight / check FTC configuration"; return; }
            if (!running()) return;
            owner=id;
            probe=new Probe(camera);
            probe.start();
        } catch (RuntimeException error) {
            release();
            state="Open failed / "+error.getClass().getSimpleName();
        }
    }

    @Override void report() {
        telemetry.addLine("After START release GP1. A selects slot 9. B stops polling.");
        if (probe==null) { telemetry.addData(NAME,state); return; }
        Limelight3A camera=probe.camera;
        if (!camera.isConnected()) { telemetry.addData(NAME,"Waiting / check USB"); return; }
        LLResult r=camera.getLatestResult();
        if (r==null) { telemetry.addData(NAME,"Waiting for frame"); return; }
        int slot=r.getPipelineIndex();
        if (slot!=LimelightBalls.SLOT) {
            telemetry.addData("Slot",slot+" / "+probe.note);
            return;
        }
        LLStatus status=probe.status;
        if (status!=null && System.nanoTime()-probe.statusAt < 2500000000L
                && status.getPipelineIndex()==slot
                && Double.isFinite(status.getFps()) && status.getFps()>0)
            telemetry.addData("Camera FPS","%.1f",status.getFps());
        else telemetry.addData("Camera FPS","--");
        LimelightBalls balls=probe.balls;
        double capture=r.getCaptureLatency(), process=r.getTargetingLatency();
        long stale=r.getStaleness();
        LimelightBalls.State result=balls.read(System.nanoTime()/1000000L,slot,r.getTimestamp(),
                stale,capture,process,r.isValid(),r.getPythonOutput());
        telemetry.addData("Slot 9 / 7301",result);
        telemetry.addData("Capture / pipeline / poll age (ms)","%.1f / %.1f / %d",capture,process,stale);
        if (result==LimelightBalls.State.BAD_PACKET) telemetry.addLine("Check SnapScript in slot 9.");
        if (result==LimelightBalls.State.OUT_OF_ORDER) telemetry.addLine("Camera restarted? B then A.");
        if (result==LimelightBalls.State.CLEAR || result==LimelightBalls.State.DETECTED)
            telemetry.addData("Frame / balls",balls.sequence()+" / "+balls.count());
        for (int i=0;i<balls.count();i++)
            telemetry.addData("Ball "+(i+1),"X %+.2f  Y %.2f  D %.1f%% width",
                    balls.x(i),balls.y(i),100*balls.diameter(i));
    }

    @Override void release() {
        releasedFor=owner=-1;
        if (probe==null) return;
        Probe old=probe;
        probe=null;
        state="OFF";
        try { old.stop(); }
        catch (RuntimeException error) { state="Poll stop error / "+error.getClass().getSimpleName(); }
    }
}

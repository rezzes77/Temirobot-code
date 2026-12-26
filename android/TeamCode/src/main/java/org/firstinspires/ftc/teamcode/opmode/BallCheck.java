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
        final int slot;
        final LimelightBalls balls;
        final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
        volatile boolean closed;
        volatile LLStatus status;
        volatile long statusAt;
        volatile String note="Waiting for USB";
        private boolean selected;

        Probe(Limelight3A camera, int slot) {
            this.camera=camera;
            this.slot=slot;
            balls=new LimelightBalls(slot);
        }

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
                    if (slot==LimelightBalls.SLOT && frame.getPipelineIndex()!=slot && !closed) {
                        note="Requesting slot 9";
                        if (!camera.pipelineSwitch(LimelightBalls.SLOT)) note="Switch failed. B then A to retry";
                    }
                }
                if (closed) return;
                LLStatus next=camera.getStatus();
                if (closed) return;
                statusAt=System.nanoTime();
                status=next;
                if (status!=null && status.getPipelineIndex()==slot) note="Slot "+slot;
                else note="Check slot "+slot+". B to stop";
            } catch (RuntimeException error) {
                status=null;
                note="Status error. B to stop";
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
        boolean readZero=g.x || g.square, selectNine=g.a || g.cross;
        if (g.right_bumper || g.left_bumper || (readZero && selectNine) || g.y || g.triangle
                || g.dpad_up || g.dpad_down || g.dpad_left || g.dpad_right
                || g.left_stick_button || g.right_stick_button
                || !(Math.abs(g.left_stick_x)<=dead && Math.abs(g.left_stick_y)<=dead
                && Math.abs(g.right_stick_x)<=dead && Math.abs(g.right_stick_y)<=dead
                && g.left_trigger<.1 && g.right_trigger<.1)) {
            releasedFor=-1;
            return;
        }
        if (!selectNine && !readZero) { releasedFor=id; return; }
        if (releasedFor!=id || !running()) return;
        releasedFor=-1;
        try {
            Limelight3A camera=hardwareMap.tryGet(Limelight3A.class,NAME);
            if (camera==null) { state="Missing limelight / check FTC configuration"; return; }
            if (!running()) return;
            owner=id;
            probe=new Probe(camera,readZero ? 0 : LimelightBalls.SLOT);
            probe.start();
        } catch (RuntimeException error) {
            release();
            state="Open failed / "+error.getClass().getSimpleName();
        }
    }

    @Override void report() {
        telemetry.addLine("Release GP1. X reads slot 0. A selects 9. B stops.");
        if (probe==null) { telemetry.addData(NAME,state); return; }
        Limelight3A camera=probe.camera;
        if (!camera.isConnected()) { telemetry.addData(NAME,"Waiting / check USB"); return; }
        LLResult r=camera.getLatestResult();
        if (r==null) { telemetry.addData(NAME,"Waiting for frame"); return; }
        int slot=r.getPipelineIndex();
        if (slot!=probe.slot) {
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
        telemetry.addData("Slot "+slot+" / SDK v="+(r.isValid()?1:0),result);
        telemetry.addData("Capture / pipeline / poll age (ms)","%.1f / %.1f / %d",capture,process,stale);
        if (result==LimelightBalls.State.BAD_PACKET) telemetry.addLine("Check SnapScript in slot "+slot);
        if (result==LimelightBalls.State.OUT_OF_ORDER) telemetry.addLine("Camera restarted? Stop and retry.");
        int n=balls.diagnosticCount();
        if (result==LimelightBalls.State.INVALID_TARGET)
            telemetry.addLine("SDK INVALID. Preview only. No motion.");
        if (result==LimelightBalls.State.CLEAR || n>0) {
            telemetry.addData("Protocol / frame / balls",balls.protocol()+" / "+balls.sequence()+" / "+n);
            if (balls.hasAngles()) telemetry.addLine("Angles in degrees. Left +, up +");
        }
        for (int i=0;i<n;i++) {
            String key="Ball "+(i+1);
            double x=balls.diagnosticX(i), y=balls.diagnosticY(i), d=balls.diagnosticDiameter(i);
            if (balls.hasAngles())
                telemetry.addData(key,"X %+.3f Y %.3f D %.1f%% L %+.1f U %+.1f",
                        x,y,100*d,balls.diagnosticYaw(i),balls.diagnosticPitch(i));
            else telemetry.addData(key,"X %+.3f Y %.3f D %.1f%%",x,y,100*d);
        }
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

package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import org.firstinspires.ftc.teamcode.core.Controller;

/** Common lifecycle for read-only screens. No actuator references or control session. */
abstract class ReadOnlyMode extends LinearOpMode {
    private long deadline, nextDisplay;

    abstract int prepareScreen();
    abstract void report();
    void afterStart(long start) {}
    void beforeStart() {}
    void handleInput() {}
    void release() {}
    static long nowMs() { return System.nanoTime()/1000000L; }
    final boolean running() { return isStarted() && !isStopRequested() && nowMs()<deadline; }

    private void display(boolean started) {
        long now=nowMs();
        if (now<nextDisplay) return;
        nextDisplay=now+200;
        telemetry.addData("READ ONLY",getClass().getSimpleName()+" / "
                +(started ? (Math.max(0,deadline-now)+999)/1000+" s left" : "INIT"));
        report();
        telemetry.update();
    }

    @Override public final void runOpMode() {
        try {
            long start=nowMs();
            int margin=prepareScreen();
            telemetry.setMsTransmissionInterval(150);
            for (;;) {
                long beforeCheck=nowMs();
                if (!opModeInInit()) break;
                start=beforeCheck;
                beforeStart();
                display(false);
                if (!isStarted()) IdleBudget.passive(this);
            }
            if (isStopRequested() || !isStarted()) return;
            deadline=start+Controller.TELEOP_MS-margin;
            afterStart(start);
            nextDisplay=0;
            while (opModeIsActive() && running()) {
                handleInput();
                display(true);
                IdleBudget.passive(this);
            }
            if (!isStopRequested() && nowMs()>=deadline) {
                telemetry.addData("STOP","Diagnostic time limit");
                telemetry.update();
            }
        } catch (RuntimeException error) {
            telemetry.addData("Diagnostic stopped",error.getClass().getSimpleName());
            telemetry.update();
        } finally { release(); }
    }
}

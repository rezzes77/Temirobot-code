package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Route;
import org.firstinspires.ftc.teamcode.hardware.Hub;

/** The screens receive observations only. Never create a session or prepare outputs. */
abstract class DiagnosticMode extends LinearOpMode {
    private Hub hub;
    private long deadline, nextDisplay;

    final Profile profile() { return hub.p; }
    final Limelight3A inspectionLimelight() { return hub.limelight(); }
    final WebcamName inspectionCamera() { return hub.inspectionCamera(); }
    final void readings(Role... roles) {
        for (Role role:roles) telemetry.addData(role.name(),hub.inspectionReading(role));
    }
    final void profileStatus(Role role) {
        String reason;
        switch (role) {
            case INTAKE: reason=hub.ports.intakeReason(); break;
            case GATE: reason=hub.ports.feedReason(); break;
            case LEFT: case RIGHT: reason=hub.ports.rollerReason(); break;
            default: throw new IllegalArgumentException(role.name());
        }
        telemetry.addData("Match profile",status(reason));
    }
    final void routeStatus() {
        telemetry.addData("Drive profile",status(hub.ports.driveBlock()));
        for (Plan plan:Plan.values()) telemetry.addData(plan.name(),status(Route.block(hub.p,hub.ports,plan)));
    }
    private static String status(String block) { return block.isEmpty() ? "Profile checks passed" : block; }

    abstract void report();
    void beforeStart() {}
    void handleInput() {}
    void release() {}
    private static long nowMs() { return System.nanoTime()/1000000L; }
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
            hub=new Hub(hardwareMap,Mode.INSPECT);
            telemetry.setMsTransmissionInterval(150);
            for (;;) {
                long beforeCheck=nowMs();
                if (!opModeInInit()) break;
                start=beforeCheck;
                beforeStart();
                display(false);
                idle();
            }
            if (isStopRequested() || !isStarted()) return;
            deadline=start+Controller.TELEOP_MS-profile().stopMarginMs;
            nextDisplay=0;
            while (opModeIsActive() && running()) {
                handleInput();
                display(true);
                idle();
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

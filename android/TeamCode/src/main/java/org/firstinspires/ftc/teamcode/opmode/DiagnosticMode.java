package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.hardware.limelightvision.Limelight3A;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Route;
import org.firstinspires.ftc.teamcode.hardware.Hub;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey;

/** The screens receive observations only. Never create a session or prepare outputs. */
abstract class DiagnosticMode extends ReadOnlyMode {
    private Hub hub;
    @Override final int prepareScreen() {
        hub=this instanceof WheelCheck ? Hub.wheelInspection(hardwareMap) : new Hub(hardwareMap,Mode.INSPECT);
        return hub.p.stopMarginMs;
    }

    final Profile profile() { return hub.p; }
    final void wheelReading(WheelSurvey.Frame frame) { hub.wheelRead(frame); }
    final String wheelsBlock() { return hub.ports.driveBlock(); }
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
}

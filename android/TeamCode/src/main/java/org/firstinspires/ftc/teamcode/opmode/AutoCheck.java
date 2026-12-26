package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.hardware.Pads;
import org.firstinspires.ftc.teamcode.strategy.AutoSelection;

@TeleOp(name="Temirobot AutoCheck", group="Diagnostics")
public final class AutoCheck extends DiagnosticMode {
    private final AutoSelection preview=new AutoSelection();
    private final Pad pad=new Pad();
    @Override void beforeStart() {
        Pads.live(gamepad1,pad);
        preview.apply(pad,profile().deadband);
    }
    @Override void report() {
        telemetry.addData("SIM preview",preview.profile()+" / "+(isStarted()?
            (preview.locked()?"LOCKED":"UNCONFIRMED"):preview.message()));
        telemetry.addData("No motion",preview.description());
        telemetry.addData("Actual profile",profile().alliance+" / encoders="+profile().wheelEncoders);
        routeStatus();
        readings(Role.FL,Role.FR,Role.BL,Role.BR,Role.IMU,Role.CLEAR,Role.CAMERA);
    }
}

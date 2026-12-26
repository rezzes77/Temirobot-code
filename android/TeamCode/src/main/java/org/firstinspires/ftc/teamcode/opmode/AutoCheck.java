package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;

@TeleOp(name="Temirobot AutoCheck", group="Diagnostics")
public final class AutoCheck extends DiagnosticMode {
    @Override void report() {
        telemetry.addData("Alliance / encoders",profile().alliance+" / verified="+profile().wheelEncoders);
        readings(Role.FL,Role.FR,Role.BL,Role.BR,Role.IMU,Role.CLEAR,Role.CAMERA);
        routeStatus();
        telemetry.addLine("Static checks only. No route runs.");
    }
}

package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;

@TeleOp(name="Temirobot IntakeCheck", group="Diagnostics")
public final class IntakeCheck extends DiagnosticMode {
    @Override void report() {
        readings(Role.INTAKE,Role.ENTRY,Role.BALL);
        profileStatus(Role.INTAKE);
        telemetry.addLine("ENTRY and BALL are raw input levels.");
    }
}

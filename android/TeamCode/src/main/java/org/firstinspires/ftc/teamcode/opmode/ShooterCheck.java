package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;

@TeleOp(name="Temirobot ShooterCheck", group="Diagnostics")
public final class ShooterCheck extends DiagnosticMode {
    @Override void report() {
        readings(Role.LEFT,Role.RIGHT,Role.EXIT);
        profileStatus(Role.LEFT);
        telemetry.addLine("tps = encoder ticks/s. A = current in amps.");
    }
}

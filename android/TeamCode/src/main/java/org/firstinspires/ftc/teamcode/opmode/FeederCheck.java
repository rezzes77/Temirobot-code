package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;

@TeleOp(name="Temirobot FeederCheck", group="Diagnostics")
public final class FeederCheck extends DiagnosticMode {
    @Override void report() {
        readings(Role.GATE,Role.BALL,Role.HOME,Role.EXIT);
        profileStatus(Role.GATE);
        telemetry.addLine("Last servo command only. Check actual position visually.");
    }
}

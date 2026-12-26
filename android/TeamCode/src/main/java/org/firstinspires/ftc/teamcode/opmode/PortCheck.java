package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.eventloop.opmode.Disabled;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

@Disabled
@TeleOp(name="Temirobot PortCheck", group="Diagnostics")
public final class PortCheck extends RobotMode {
    public PortCheck() { super(Mode.PORT); }
}

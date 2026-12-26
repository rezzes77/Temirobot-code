package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

@TeleOp(name="Temirobot Driver", group="Match")
public final class Driver extends RobotMode {
    public Driver() { super(Mode.TELEOP); }
}

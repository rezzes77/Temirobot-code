package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

@TeleOp(name="Temirobot Inspect", group="Diagnostics")
public final class Inspect extends RobotMode {
    public Inspect() { super(Mode.INSPECT); }
}

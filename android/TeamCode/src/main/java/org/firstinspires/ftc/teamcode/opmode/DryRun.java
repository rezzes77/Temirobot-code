package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

@TeleOp(name="Temirobot DryRun", group="Diagnostics")
public final class DryRun extends RobotMode {
    public DryRun() { super(Mode.DRY); }
}

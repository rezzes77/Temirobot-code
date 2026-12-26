package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

/** Manual wheels only. The other named modes also have a supervised mechanism path. */
@TeleOp(name="Temirobot Drive", group="Practice")
public final class PracticeDrive extends RobotMode {
    public PracticeDrive() { super(Mode.NAMED); }
}

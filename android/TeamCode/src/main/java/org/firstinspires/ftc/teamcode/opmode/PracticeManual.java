package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

/** MyAmircode controls, by name, with deliberate post-START arming. */
@TeleOp(name="Temirobot Manual", group="Practice")
public final class PracticeManual extends RobotMode {
    public PracticeManual() { super(Mode.MANUAL); }
}

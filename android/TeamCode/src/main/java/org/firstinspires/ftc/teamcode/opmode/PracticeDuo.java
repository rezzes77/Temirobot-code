package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;

/** Two drivers, named T4 outputs. Requires explicit setup and separate manual consent. */
@TeleOp(name="Temirobot Duo", group="Practice")
public final class PracticeDuo extends RobotMode {
    public PracticeDuo() { super(Mode.DUO); }
}

package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;

@TeleOp(name="Temirobot TagCheck", group="Diagnostics")
public final class TagCheck extends LimelightCheck {
    public TagCheck() { super(Mode.APRILTAG); }
}

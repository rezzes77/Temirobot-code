package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;

@TeleOp(name="Temirobot ColorCheck", group="Diagnostics")
public final class ColorCheck extends LimelightCheck {
    public ColorCheck() { super(Mode.COLORS); }
}

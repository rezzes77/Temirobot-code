package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;

/** Only the optional loopcost reference JVM loads this class in front of the new policy.
 * Same FTC idle() behavior as revision d952756. There is no alternate selector in TeamCode. */
final class IdleBudget {
    private IdleBudget() { }
    static void passive(LinearOpMode mode) { mode.idle(); }
    static void duplicate(LinearOpMode mode,long lastMs) { mode.idle(); }
}

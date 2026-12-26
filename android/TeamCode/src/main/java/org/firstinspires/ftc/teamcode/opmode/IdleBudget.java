package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import java.util.concurrent.locks.LockSupport;

/**
 * SDK 12 idle() only yields the thread. Do not spin when no work is due.
 * Never called from a read, a motor vector, a clock check, or resource cleanup.
 * Scheduler oversleep is possible. Resume through the normal STOP/deadline checks.
 */
final class IdleBudget {
    private static final long MILLIS=1_000_000L;
    private IdleBudget() { }

    /** No active outputs. INIT, a read-only screen or waiting after Session.close. */
    static void passive(LinearOpMode mode) {
        if (!mode.isStopRequested()) LockSupport.parkNanos(MILLIS);
    }

    /** Active control already ran for this millisecond. Never defer a due tick here. */
    static void duplicate(LinearOpMode mode,long lastMs) {
        if (mode.isStopRequested()) return;
        long now=System.nanoTime();
        if (now/MILLIS!=lastMs) return;
        long remaining=MILLIS-now%MILLIS;
        LockSupport.parkNanos(Math.min(MILLIS/2,remaining));
    }
}

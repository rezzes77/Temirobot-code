package com.qualcomm.robotcore.eventloop.opmode;

/**
 * Desktop fixture only. Feed the SDK lifecycle flags synchronously at telemetry
 * boundaries. Do not run any RC service, USB driver or Android event-loop thread.
 */
public final class LifecycleFlags {
    private LifecycleFlags() {}
    public static void start(LinearOpMode mode) { mode.isStarted=true; }
    public static void stop(LinearOpMode mode) { mode.stopRequested=true; }
}

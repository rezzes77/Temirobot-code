package org.firstinspires.ftc.teamcode.rules;

import java.util.EnumSet;

/** Explicit evidence from the team. Defaults deliberately represent an incomplete inspection. */
public final class Inspection {
    public enum Issue {
        START_R102, EXPANSION_R105, MOTORS_R501_503, POWER_R601_603,
        CONTROL_R701_703, WIFI_R704_711_904, VISION_R702_708, DRIVER_R901_903
    }
    public double startWidth, startLength, startHeight, maxShort, maxLong, maxHeight;
    public int motors = -1, servos = -1, mainBatteries, switches, controllers, stations;
    public int extraExpansionHubs = -1;
    public double consoleWidth, consoleDepth, consoleHeight;
    public boolean hardStops, singleAssembly, actuatorListChecked, approvedNiMH, powerPaths;
    public boolean approvedController, approvedStation, touchAccessible, consoleMeasured;
    public boolean onlyOfficialRadio, driverOnlyConnected, noExtraStreaming, androidConfigured;
    public boolean usbChecked, supportedCameras, unmodifiedOtherCoprocessors;

    private static boolean within(double v, int inches) { return v > 0 && v <= inches; }

    public EnumSet<Issue> review() {
        EnumSet<Issue> issues = EnumSet.noneOf(Issue.class);
        if (!within(startWidth,18) || !within(startLength,18) || !within(startHeight,18))
            issues.add(Issue.START_R102);
        if (!within(maxShort,18) || !within(maxLong,24) || !within(maxHeight,29)
                || maxShort > maxLong || !hardStops || !singleAssembly) issues.add(Issue.EXPANSION_R105);
        if (motors < 0 || motors > 8 || servos < 0 || servos > 8 || !actuatorListChecked)
            issues.add(Issue.MOTORS_R501_503);
        if (mainBatteries != 1 || switches != 1 || !approvedNiMH || !powerPaths) issues.add(Issue.POWER_R601_603);
        if (controllers != 1 || extraExpansionHubs < 0 || extraExpansionHubs > 1 || !approvedController)
            issues.add(Issue.CONTROL_R701_703);
        if (!onlyOfficialRadio || !driverOnlyConnected || !noExtraStreaming || !androidConfigured)
            issues.add(Issue.WIFI_R704_711_904);
        if (!usbChecked || !supportedCameras || !unmodifiedOtherCoprocessors) issues.add(Issue.VISION_R702_708);
        if (stations != 1 || !approvedStation || !touchAccessible || !consoleMeasured
                || !within(consoleWidth,36) || !within(consoleDepth,18) || !within(consoleHeight,24))
            issues.add(Issue.DRIVER_R901_903);
        return issues;
    }
}

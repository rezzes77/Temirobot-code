package org.firstinspires.ftc.teamcode.config;

import java.util.EnumMap;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;

/** Single source for the live build. Never load a file or simulator profile at runtime. */
public final class Profile {
    public enum Layout { UNKNOWN, DIFFERENTIAL_2, DIFFERENTIAL_4, MECANUM }
    public enum Alliance { UNKNOWN, RED, BLUE }
    public enum Plan { HOLD, LEAVE_PARK, PRELOAD_PARK, CYCLE_PARK }
    public enum Role {
        FL, FR, BL, BR, INTAKE, LEFT, RIGHT, SPINNER, GATE, ENTRY, BALL, EXIT, HOME, IMU, CAMERA, CLEAR;
        public boolean wheel() { return ordinal() <= BR.ordinal(); }
        public boolean motor() { return ordinal() <= SPINNER.ordinal(); }
        public boolean roller() { return this == LEFT || this == RIGHT; }
        public String type() { return motor() ? "DC" : this == GATE ? "SERVO" :
            ordinal() <= HOME.ordinal() ? "DIGITAL" : name(); }
    }
    public static final class Pin {
        public final String name, alias;
        public String connection = ""; // exact Inspect value (local only)
        public int sign; // motor +/-1; digital +1 active high, -1 active low
        Pin(String name, String alias) { this.name = name; this.alias = alias; }
    }
    public final EnumMap<Role, Pin> pins = new EnumMap<>(Role.class);
    /** Only the dedicated manual practice mode may use the active FTC name map. */
    public final boolean wheelsByName;
    public String version = "T1-passive";
    public Layout layout = Layout.UNKNOWN;
    public Alliance alliance = Alliance.UNKNOWN;
    public boolean driveVerified, wheelEncoders, imuVerified, fieldRelative, cameraEnabled, allowManualPose, visualPickup;
    public String logo = "", usb = ""; // RevHubOrientationOnRobot enum names
    public double deadband = .08, slewPerSec = 2, driveLimit = .25, precision = .35;
    public double stillYawRate, yawToleranceDeg, rangeToleranceCm;
    public int maxTickMs = 120, leaseMs = 90, stopMarginMs = 500;
    public int manualPoseMs = 1200, settledMs = 250;
    public Role benchRole; // single selector for disabled bench build
    public double benchPower, benchServoFrom = Double.NaN, benchServoTo = Double.NaN;
    public int benchMs;
    public Mechanisms.Config mechanisms = new Mechanisms.Config();
    public final CameraConfig camera = new CameraConfig();
    public final Lane red = new Lane(), blue = new Lane();

    /** Independent, straight, measured lanes. Positive x forward. No assumed mirror. */
    public static final class Lane {
        public String start = "", partner = "";
        public Plan maximum = Plan.HOLD;
        public int onboard = -1, tiles = -1, outsideControlled = -1;
        public boolean placement, corridor, contactsClear, encoders, preloadPose, cycleVerified;
        public double maxCmSec, ticksPerCm, parkCm, toleranceCm, power, maxYawDeg, maxSlipCm, obstacleCm;
        public double pickupLimitCm;
        public int travelMs, stallMs, alignMs, pickupMs, parkP95, cycleP95, parkSamples, cycleSamples;
    }
    public Lane lane() { return alliance == Alliance.BLUE ? blue : red; }

    private Profile() { this(false); }
    private Profile(boolean wheelsByName) {
        this.wheelsByName=wheelsByName;
        String[] hints = {"frontLeft","AmirRight","backLeft","backRight","intake","shooterLeft",
                "shooterRight","spinner","servo","","","","","imu","Webcam 1",""};
        for (Role r : Role.values()) pins.put(r, new Pin(hints[r.ordinal()], r == Role.FR ? "frontRight" : ""));
    }

    public void confirm(Role r, String name, String alias, String connection, int sign) {
        Pin pin = new Pin(name, alias);
        pin.connection = connection;
        pin.sign = sign;
        pins.put(r, pin);
    }
    public static Profile unverified() { return new Profile(); }
    /** MyAmircode uses two independent sides. This does not certify the chassis for AUTO. */
    public static Profile namedDrive() {
        Profile p=new Profile(true);
        p.version="T2-drive";
        p.layout=Layout.DIFFERENTIAL_4;
        p.pins.get(Role.FL).sign=-1;
        p.pins.get(Role.FR).sign=1;
        p.pins.get(Role.BL).sign=1;
        p.pins.get(Role.BR).sign=-1;
        return p;
    }
    public static Profile robot() {
        Profile p = new Profile();
        // Edit only here for the actual robot. Work in stages per docs/PROFILE.md.
        // p.confirm(Role.FL, "frontLeft", "", "<Inspect>", 0); // 0 keeps this channel blocked
        return p;
    }
    public boolean timesOk() {
        return maxTickMs >= 20 && maxTickMs <= 250 && leaseMs >= 10 && leaseMs <= maxTickMs
            && stopMarginMs >= 300 && stopMarginMs <= 3000
            && settledMs >= 100 && settledMs <= 3000 && manualPoseMs > settledMs && manualPoseMs <= 3000;
    }
    public boolean yawLimitOk() { return stillYawRate>0 && stillYawRate<=5; }
    public boolean driveOk() {
        boolean ready=wheelsByName ? layout==Layout.DIFFERENTIAL_4 && driveLimit<=.25
                && !fieldRelative && !wheelEncoders && !imuVerified && !cameraEnabled : driveVerified;
        return ready && layout != Layout.UNKNOWN && layout != null && deadband >= .02
            && deadband <= .25 && slewPerSec > 0 && slewPerSec <= 10 && driveLimit > 0
            && driveLimit <= 1 && precision > 0 && precision <= .6 && timesOk()
            && (!fieldRelative || (imuVerified && layout == Layout.MECANUM));
    }
    public boolean benchOrigin(double lastCommand) {
        return benchOk() && benchRole==Role.GATE && Double.isFinite(lastCommand)
            && (Math.abs(lastCommand-benchServoFrom)<=.005 || Math.abs(lastCommand-benchServoTo)<=.005);
    }
    public boolean benchOk() {
        if (benchRole == null || benchRole == Role.SPINNER || benchMs <= 0 || benchMs > 500) return false;
        if (benchRole.motor()) return benchPower > 0 && benchPower <= .15;
        return benchRole == Role.GATE && benchServoFrom >= .05 && benchServoFrom <= .95
            && benchServoTo >= .05 && benchServoTo <= .95 && benchServoTo != benchServoFrom
            && Math.abs(benchServoFrom-benchServoTo) <= .04;
    }
}

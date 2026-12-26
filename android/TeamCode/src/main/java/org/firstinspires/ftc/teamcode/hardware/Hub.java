package org.firstinspires.ftc.teamcode.hardware;

import java.util.Locale;
import java.util.function.DoubleSupplier;
import com.qualcomm.hardware.rev.RevHubOrientationOnRobot;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.hardware.*;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.AngleUnit;
import org.firstinspires.ftc.robotcore.external.navigation.CurrentUnit;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.drive.Odometry;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.scoring.GameMechanismInterface;

/** Only owner of HardwareMap. No writes in construction, inspection, or read(). */
public final class Hub implements OutputGuard.Sink, GameMechanismInterface.PresenceSensor {
    private final HardwareMap map;
    public final Profile p;
    public final Ports ports;
    private Odometry position;
    private IMU imu;
    private final int[] ticks=new int[4];
    private final Mode mode;
    private double voltage=Double.NaN;
    private long voltageAt=-1;

    public Hub(HardwareMap map, Mode mode) {
        this(map,mode,mode==Mode.DUO ? Profile.namedDuo() : mode==Mode.MANUAL ? Profile.namedManual()
                : mode==Mode.NAMED ? Profile.namedDrive() : Profile.robot());
    }
    /** Start with every channel unverified, independent of the editable match profile. */
    public static Hub unverified(HardwareMap map, Mode mode) {
        return new Hub(map,mode,Profile.unverified());
    }
    /** Same four names as Drive. The mode itself permanently forbids all actuator writes. */
    public static Hub wheelInspection(HardwareMap map) {
        return new Hub(map,Mode.INSPECT,Profile.namedDrive());
    }
    private Hub(HardwareMap map, Mode mode, Profile profile) {
        this.map=map; this.mode=mode; p=profile;
        ports=new Ports(p,this::lookup);
        position=new Odometry(p);
    }
    private Ports.Device lookup(Role role,String name) {
        HardwareDevice device;
        Object controller=null;
        int port=-1;
        if (role.motor()) {
            DcMotor m=map.tryGet(DcMotor.class,name);
            if (m==null) return null;
            if (!p.wheelsByName && (role.roller() || role==Role.INTAKE) && !(m instanceof DcMotorEx)
                    && mode!=Mode.INSPECT && mode!=Mode.PORT && mode!=Mode.DRY) return null;
            controller=m.getController(); port=m.getPortNumber(); device=m;
        } else if (role==Role.GATE) {
            Servo s=map.tryGet(Servo.class,name);
            if (s==null) return null;
            controller=s.getController(); port=s.getPortNumber(); device=s;
        } else if (role==Role.CAMERA) {
            device=map.tryGet(WebcamName.class,name);
        } else if (role==Role.IMU) {
            device=map.tryGet(IMU.class,name);
        } else if (role==Role.CLEAR) {
            device=map.tryGet(DistanceSensor.class,name);
        } else {
            device=map.tryGet(DigitalChannel.class,name);
        }
        if (device==null) return null;
        // Name mode needs no connection strings. Compare physical ports only within one controller.
        String address=p.wheelsByName && controller!=null && port>=0 ? "" : device.getConnectionInfo();
        if (!p.wheelsByName && (address==null || address.trim().isEmpty())) return null;
        return new Ports.Device(device,controller,port,address);
    }
    private Object device(Role r) { return ports.found.get(r).handle; }
    public WebcamName webcam() { return ports.ok(Role.CAMERA) ? (WebcamName)device(Role.CAMERA) : null; }
    /** Explicit read request only. Do not start a USB camera during Hub discovery or INIT. */
    public Limelight3A limelight() { return map.tryGet(Limelight3A.class,p.limelight.name); }
    /** Only the raw tag diagnostic may look at an unconfirmed camera by name. */
    public WebcamName inspectionCamera() {
        if (mode!=Mode.INSPECT || !ports.conflict.isEmpty() || !ports.found.containsKey(Role.CAMERA)) return null;
        return (WebcamName)device(Role.CAMERA);
    }
    private static String metric(DoubleSupplier read) {
        try {
            double value=read.getAsDouble();
            return Double.isFinite(value) ? String.format(Locale.US,"%.2f",value) : "n/a";
        } catch (RuntimeException e) { return "n/a ("+e.getClass().getSimpleName()+")"; }
    }
    /** Current SDK direction is metadata, never changed for the measurement. */
    public void wheelRead(WheelSurvey.Frame f) {
        f.issue="INSPECT_ONLY";
        if (mode!=Mode.INSPECT || !p.wheelsByName || p.manualByName) return;
        f.issue=ports.driveBlock();
        if (!f.issue.isEmpty()) return;
        try {
            for (Role r:Role.values()) if (r.wheel()) {
                DcMotor wheel=(DcMotor)device(r);
                int k=r.ordinal();
                DcMotorSimple.Direction d=wheel.getDirection();
                DcMotor.RunMode m=wheel.getMode();
                if (d==null || (m!=DcMotor.RunMode.RUN_WITHOUT_ENCODER && m!=DcMotor.RunMode.RUN_USING_ENCODER)) {
                    f.issue="CHECK_MODE "+r;return;
                }
                if (wheel.getPower()!=0) { f.issue="POWER_REPORTED "+r;return; }
                f.mode[k]=m==DcMotor.RunMode.RUN_WITHOUT_ENCODER?1:2;
                f.direction[k]=d==DcMotorSimple.Direction.FORWARD?1:-1;
                f.ticks[k]=wheel.getCurrentPosition();
                if (d!=wheel.getDirection()) { f.issue="DIRECTION "+r;return; }
            }
        } catch (RuntimeException failure) { f.issue="READ_ERROR "+failure.getClass().getSimpleName(); }
    }
    /** Raw SDK observations only. No direction, encoder reset, digital mode or IMU setup. */
    public String inspectionReading(Role r) {
        if (mode!=Mode.INSPECT) return "INSPECT_ONLY";
        Profile.Pin pin=p.pins.get(r);
        String name=pin.name.isEmpty() ? "(name unset)" : pin.name;
        if (!pin.alias.isEmpty()) name+=" / "+pin.alias;
        if (ports.lookupError(r)!=null) return name+" "+ports.lookupError(r);
        if (!ports.found.containsKey(r)) return name+" MISSING "+r;
        String label=name+" "+(ports.ok(r) ? "mapped" : ports.block(r));
        Object sensor=device(r);
        try {
            if (r.motor()) {
                String ticks=" ticks="+((DcMotor)sensor).getCurrentPosition();
                if (r.wheel()) return label+ticks;
                if (!(sensor instanceof DcMotorEx)) return label+ticks+" tps=n/a A=n/a";
                DcMotorEx motor=(DcMotorEx)sensor;
                return label+ticks+" tps="+metric(motor::getVelocity)
                        +" A="+metric(() -> motor.getCurrent(CurrentUnit.AMPS));
            }
            if (r==Role.GATE) return label+" last cmd="+metric(((Servo)sensor)::getPosition);
            if (r==Role.CLEAR) return label+" cm="+metric(() -> ((DistanceSensor)sensor).getDistance(DistanceUnit.CM));
            if (r.type().equals("DIGITAL")) {
                DigitalChannel channel=(DigitalChannel)sensor;
                if (channel.getMode()!=DigitalChannel.Mode.INPUT) return label+" NOT INPUT";
                return label+" raw="+channel.getState();
            }
            if (r==Role.IMU) return label+" orientation verified="+p.imuVerified+" (no init)";
            return label;
        } catch (RuntimeException e) { return label+" READ ERROR "+e.getClass().getSimpleName(); }
    }
    public String describe(Role r) {
        Ports.Device d=ports.found.get(r);
        Profile.Pin pin=p.pins.get(r);
        String value="";
        if (mode==Mode.INSPECT && d!=null) {
            try {
                if (r.motor()) value=" ticks="+((DcMotor)d.handle).getCurrentPosition();
                else if (r.type().equals("DIGITAL")) {
                    DigitalChannel ch=(DigitalChannel)d.handle;
                    value=ch.getMode()==DigitalChannel.Mode.INPUT?" INPUT raw="+ch.getState():" NOT INPUT";
                } else if (r==Role.GATE) value=" last="+((Servo)d.handle).getPosition();
                else if (r==Role.CLEAR) value=" cm="+((DistanceSensor)d.handle).getDistance(DistanceUnit.CM);
            } catch (RuntimeException unavailable) {
                value=" READ ERROR "+unavailable.getClass().getSimpleName();
            }
        }
        return pin.name+(pin.alias.isEmpty()?"":" | "+pin.alias)+" "+(d==null?"":d.address+" ")+ports.block(r)+value;
    }
    public String portReading() {
        Role r=p.benchRole;
        if (r==null || !ports.ok(r)) return "LOCK";
        if (r.motor()) return "ticks "+((DcMotor)device(r)).getCurrentPosition();
        if (r==Role.GATE) return "last cmd "+((Servo)device(r)).getPosition();
        return "LOCK";
    }
    /** Optional sensor initialization only after an explicitly enabled profile. */
    public void initializeImu() {
        if (mode==Mode.INSPECT || mode==Mode.PORT || !p.imuVerified || !ports.ok(Role.IMU)) return;
        try {
            IMU sensor=(IMU)device(Role.IMU);
            RevHubOrientationOnRobot pose=new RevHubOrientationOnRobot(
                    RevHubOrientationOnRobot.LogoFacingDirection.valueOf(p.logo),
                    RevHubOrientationOnRobot.UsbFacingDirection.valueOf(p.usb));
            if (sensor.initialize(new IMU.Parameters(pose))) imu=sensor;
        } catch (RuntimeException badOrientation) { imu=null; }
    }
    public String navigationStatus() {
        return (imu!=null ? "IMU" : "NO IMU")+" / "+(ports.ok(Role.CLEAR) ? "PORT OK" : ports.block(Role.CLEAR));
    }
    @Override public Boolean readPresence(Role r) {
        if (r==null || !r.type().equals("DIGITAL") || p.wheelsByName) return null;
        if (!ports.ok(r)) return null;
        DigitalChannel channel=(DigitalChannel)device(r);
        if (channel.getMode()!=DigitalChannel.Mode.INPUT) return null;
        return channel.getState()==(p.pins.get(r).sign==1);
    }
    public void read(long now, Inputs in) { read(now,in,false); }
    public void read(long now, Inputs in, boolean driveOnly) {
        if (mode==Mode.INSPECT || mode==Mode.PORT || p.wheelsByName) return;
        Mechanisms.Input m=in.sensors;
        m.sampleMs=now;
        double heading=Double.NaN;
        if (imu!=null) {
            try {
                heading=imu.getRobotYawPitchRollAngles().getYaw(AngleUnit.DEGREES);
                in.yawRate=imu.getRobotAngularVelocity(AngleUnit.DEGREES).zRotationRate;
                if (!Double.isFinite(in.yawRate)) heading=Double.NaN;
            } catch (RuntimeException unavailable) { imu=null; heading=Double.NaN; }
        }
        if (ports.driveBlock().isEmpty() && p.wheelEncoders) {
            for (Role r : Role.values()) if (ports.uses(r))
                ticks[r.ordinal()]=((DcMotor)device(r)).getCurrentPosition();
            position.sample(in,now,ticks,heading);
        } else if (p.fieldRelative || mode==Mode.DRY) {
            // Preserve the same initial heading convention without authorizing position-dependent actions.
            position.sample(in,now,ticks,heading);
            in.stationary=in.positionValid=false;
        }
        if ((mode==Mode.AUTO || mode==Mode.DRY) && ports.ok(Role.CLEAR))
            in.obstacleCm=((DistanceSensor)device(Role.CLEAR)).getDistance(DistanceUnit.CM);
        if (driveOnly) return;
        GameMechanismInterface.sample(p.mechanisms,this,m);
        if (ports.intake() && device(Role.INTAKE) instanceof DcMotorEx)
            m.intakeAmps=((DcMotorEx)device(Role.INTAKE)).getCurrent(CurrentUnit.AMPS);
        if (ports.rollers() && device(Role.LEFT) instanceof DcMotorEx && device(Role.RIGHT) instanceof DcMotorEx) {
            DcMotorEx l=(DcMotorEx)device(Role.LEFT), r=(DcMotorEx)device(Role.RIGHT);
            m.leftTps=l.getVelocity(); m.rightTps=r.getVelocity();
            m.leftTicks=l.getCurrentPosition(); m.rightTicks=r.getCurrentPosition();
            m.encoderDelayMs=System.nanoTime()/1000000L-now;
        }
        if (voltageAt<0 || now-voltageAt>=500) {
            voltageAt=now;
            voltage=Double.NaN;
            for (VoltageSensor battery : map.voltageSensor) {
                double v=battery.getVoltage();
                if (v>0 && Double.isFinite(v) && (!Double.isFinite(voltage) || v<voltage)) voltage=v;
            }
        }
        in.voltage=voltage;
    }
    private void requireWritable() {
        // Independent of the normal passive guard. Even zero is a write to a motor.
        if (mode==Mode.INSPECT || mode==Mode.DRY) throw new IllegalStateException("READ_ONLY");
    }
    @Override public void prepare(Role r, boolean velocity) {
        requireWritable();
        if (r==Role.FL) position=new Odometry(p); // the initial zero-power tick can change SDK direction
        DcMotor motor=(DcMotor)device(r);
        motor.setPower(0);
        motor.setDirection(p.pins.get(r).sign==1 ? DcMotorSimple.Direction.FORWARD : DcMotorSimple.Direction.REVERSE);
        motor.setMode(velocity ? DcMotor.RunMode.RUN_USING_ENCODER : DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        boolean brake=r.wheel() || (p.manualByName && r==Role.INTAKE);
        motor.setZeroPowerBehavior(brake ? DcMotor.ZeroPowerBehavior.BRAKE : DcMotor.ZeroPowerBehavior.FLOAT);
    }
    @Override public void motor(Role r,double request,boolean velocity) {
        requireWritable();
        DcMotor m=(DcMotor)device(r);
        if (velocity) ((DcMotorEx)m).setVelocity(request);
        else m.setPower(request);
    }
    @Override public void position(double command) {
        requireWritable();
        Servo gate=(Servo)device(Role.GATE);
        if (mode==Mode.PORT && !p.benchOrigin(gate.getPosition()))
            throw new IllegalStateException("BENCH_ORIGIN");
        gate.setPosition(command);
    }
}

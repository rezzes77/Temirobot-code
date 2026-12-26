package tests.sdk;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorController;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.DcMotorSimple.Direction;
import com.qualcomm.robotcore.hardware.DigitalChannel;
import com.qualcomm.robotcore.hardware.DistanceSensor;
import com.qualcomm.robotcore.hardware.Gamepad;
import com.qualcomm.robotcore.hardware.IMU;
import com.qualcomm.robotcore.hardware.HardwareDevice;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.hardware.Servo;
import com.qualcomm.robotcore.hardware.ServoController;
import com.qualcomm.robotcore.hardware.VoltageSensor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.CurrentUnit;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.core.Preview;
import org.firstinspires.ftc.teamcode.hardware.Hub;
import org.firstinspires.ftc.teamcode.hardware.Pads;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import tests.Fixture;

/**
 * FTC SDK 12 on desktop Java. Real Gamepad, Hub, Controller, OutputGuard and SDK
 * interfaces. Name lookup and devices are doubles. No Android runtime, DS or USB.
 * This file lives outside Android source sets and requires the sdk test classpath.
 */
public final class HubContract {
    private static int checks, groups;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    // Two different controllers may both have a port 0. No controller-level traffic is expected.
    private static final InvocationHandler UNUSED = (device, method, args) -> {
        throw new AssertionError("Unexpected SDK call " + method);
    };

    static final class Wire implements InvocationHandler {
        final Role role;
        final Object controller;
        final String address;
        final int port;
        final List<String> writes = new ArrayList<>();
        double command, position = .4;
        int tickOffset;
        Direction readDirection=Direction.FORWARD;
        DcMotor.RunMode readMode=DcMotor.RunMode.RUN_WITHOUT_ENCODER;
        boolean rejectCounter;
        boolean manualRoller;
        Runnable onVelocity,onPower,onPosition;

        Wire(Role role, Object controller, String address, int port) {
            this.role = role;
            this.controller = controller;
            this.address = address;
            this.port = port;
        }

        @Override public Object invoke(Object self, java.lang.reflect.Method method, Object[] args) {
            String name = method.getName();
            switch (name) {
                case "getController": return controller;
                case "getPortNumber": return port;
                case "getConnectionInfo": return address;
                case "getCurrentPosition":
                    if (rejectCounter) throw new IllegalStateException("virtual counter");
                    return 100 + role.ordinal() + tickOffset;
                case "getDirection":
                    check(role.wheel(),"unexpected direction read");
                    return readDirection;
                case "getPower":
                    check(role.wheel(),"unexpected power read");
                    return command;
                case "getMode":
                    check(role.wheel(),"unexpected mode read");
                    return readMode;
                case "getPosition": return position;
                case "setDirection":
                case "setMode":
                case "setZeroPowerBehavior":
                    break;
                case "setPower":
                    check(!role.roller() || manualRoller || (double) args[0] == 0, "open-loop roller");
                    command = (double) args[0];
                    if (onPower!=null) onPower.run();
                    break;
                case "setVelocity":
                    check(role.roller() && args.length == 1 && args[0] instanceof Double, "velocity overload");
                    if (onVelocity != null) onVelocity.run();
                    command = (double) args[0];
                    break;
                case "setPosition":
                    check(role == Role.GATE, "wrong servo");
                    position = (double) args[0];
                    if (onPosition!=null) onPosition.run();
                    break;
                default: throw new AssertionError("Unexpected " + role + " call " + method);
            }
            writes.add(name + " " + args[0]);
            return null;
        }

        String last() { return writes.get(writes.size() - 1); }
    }

    /** Override only name resolution. SDK tryGet normally inspects the Android environment. */
    static final class Bench extends HardwareMap implements OutputGuard.Check {
        final Map<String, HardwareDevice> devices = new HashMap<>();
        final EnumMap<Role, Wire> wires = new EnumMap<>(Role.class);
        final DcMotorController drive = proxy(DcMotorController.class, UNUSED);
        final DcMotorController mechanisms = proxy(DcMotorController.class, UNUSED);
        final ServoController servoBus = proxy(ServoController.class, UNUSED);
        final boolean manual;
        boolean online = true, deadman = true;
        String lookupFault = "";
        long now;
        int voltageReads;

        Bench() { this(false); }

        Bench(boolean manual) { this(manual,null); }
        Bench(boolean manual,android.content.Context context) {
            super(context, null);
            this.manual = manual;
            motor(Role.FL, "frontLeft", drive, 0);
            motor(Role.FR, manual ? "AmirRight" : "frontRight", drive, 1);
            motor(Role.BL, "backLeft", drive, 2);
            motor(Role.BR, "backRight", drive, 3);
            motor(Role.INTAKE, "intake", mechanisms, 0);
            motor(Role.LEFT, "shooterLeft", mechanisms, 1);
            motor(Role.RIGHT, "shooterRight", mechanisms, 2);
            motor(Role.SPINNER, "spinner", mechanisms, 3);
            Wire gate = new Wire(Role.GATE, servoBus, "SIM_SERVO_0", 0);
            wires.put(Role.GATE, gate);
            devices.put("servo", proxy(Servo.class, gate));
            battery("bad", Double.NaN);
            battery("zero", 0);
            battery("main", 12.4);
            battery("second", 11.8);
        }

        void motor(Role role, String name, DcMotorController bus, int number) {
            Wire w = new Wire(role, bus, (bus == drive ? "SIM_A_" : "SIM_B_") + number, number);
            w.manualRoller = manual && role.roller();
            wires.put(role, w);
            devices.put(name, manual ? proxy(DcMotor.class, w) : proxy(DcMotorEx.class, w));
        }

        void battery(String name, double voltage) {
            voltageSensor.putLocal(name, proxy(VoltageSensor.class, (d, method, args) -> {
                if (!method.getName().equals("getVoltage")) throw new AssertionError(method);
                voltageReads++;
                return voltage;
            }));
        }

        @Override public <T> T tryGet(Class<? extends T> type, String name) {
            if (lookupFault.equals(name)) throw new IllegalStateException("simulated bus error");
            HardwareDevice d = devices.get(name);
            return type.isInstance(d) ? type.cast(d) : null;
        }
        @Override public boolean allowed() { return online; }
        @Override public boolean held(Role r) { return deadman; }
        @Override public long nowMs() { return now; }
        Wire wire(Role r) { return wires.get(r); }
        int writes() {
            int n = 0;
            for (Wire w : wires.values()) n += w.writes.size();
            return n;
        }
        void stopped() {
            for (Wire w : wires.values()) if (w.role.motor()) check(w.command == 0, "still moving " + w.role);
            check(wire(Role.SPINNER).writes.isEmpty(), "spinner accessed");
        }
    }

    private static Hub instance(Bench b, Mode mode) {
        if ("T1-passive".equals(Profile.robot().version)) return new Hub(b,mode);
        return Hub.unverified(b,mode);
    }

    private static Gamepad pad() {
        Gamepad g = new Gamepad();
        g.setGamepadId(7);
        return g;
    }

    private static void passive() {
        for (Mode mode : Mode.values()) {
            Bench b = new Bench();
            Hub hub = mode == Mode.NAMED || mode == Mode.MANUAL || mode == Mode.DUO
                    ? Hub.unverified(b, mode) : instance(b, mode);
            hub.initializeImu();
            for (Role role : Role.values()) hub.describe(role);
            check(hub.ports.conflict.isEmpty() && !hub.ports.ok(Role.FL), "unconfirmed " + mode);
            check(hub.ports.found.size() == 9, "discovery " + mode);
            if (mode == Mode.INSPECT) {
                check(hub.describe(Role.FL).contains("ticks=100"), "inspection encoder read");
                check(hub.describe(Role.GATE).contains("last=0.4"), "inspection last servo command");
            }
            Controller controller = new Controller(mode, hub.ports, Profile.Plan.HOLD, 0);
            boolean passive = mode == Mode.DRY || !controller.blocked().isEmpty();
            check(passive, "factory profile must be passive " + mode);
            OutputGuard guard = new OutputGuard(hub.ports, hub, b, passive, null);
            Preview preview = new Preview();
            Gamepad g = pad();
            for (int t = 0; t <= 600; t += 20) {
                b.now = t;
                Inputs in = new Inputs();
                in.link = true;
                in.stop = t == 600;
                if (mode != Mode.AUTO) {
                    g.left_stick_y = t == 0 ? 0 : -1;
                    g.x = g.y = g.right_bumper = t > 200;
                    Pads.read(g, in.driver);
                }
                hub.read(t, in);
                if (mode == Mode.DRY) {
                    check(in.voltage == 11.8, "voltage rejection/minimum");
                    check(b.voltageReads == (t < 500 ? 4 : 8), "voltage cache cadence");
                }
                Command c = controller.step(t, in);
                guard.apply(c);
                if (mode == Mode.DRY) {
                    preview.accept(c);
                    if (t == 20) check(c.simulated && preview.last().wheels[0] == 1, "dry command missing");
                }
                check(b.writes() == 0, mode + " wrote to SDK at " + t);
            }
            guard.stop("END");
            check(b.writes() == 0, "passive stop wrote " + mode);
        }
        groups++;
    }

    /** Raw observations must work before confirmation without enabling match devices. */
    private static void diagnostics() {
        Bench b = new Bench();
        Wire intake = b.wire(Role.INTAKE);
        b.devices.put("intake", proxy(DcMotorEx.class, (device, method, args) -> {
            if (method.getName().equals("getVelocity")) return -42.5;
            if (method.getName().equals("getCurrent")) {
                check(args[0] == CurrentUnit.AMPS, "wrong inspection current unit");
                return 1.25;
            }
            return intake.invoke(device, method, args);
        }));
        b.devices.put("shooterLeft", proxy(DcMotor.class, b.wire(Role.LEFT)));
        b.devices.put("shooterRight", proxy(DcMotorEx.class, (device, method, args) -> {
            if (method.getName().equals("getVelocity")) return Double.NaN;
            if (method.getName().equals("getCurrent")) throw new UnsupportedOperationException();
            return b.wire(Role.RIGHT).invoke(device, method, args);
        }));
        WebcamName webcam = proxy(WebcamName.class, (device, method, args) -> {
            if (method.getName().equals("getConnectionInfo")) return "SIM_CAMERA";
            throw new AssertionError("Unexpected camera access " + method);
        });
        b.devices.put("Webcam 1", webcam);
        Hub h = Hub.unverified(b, Mode.INSPECT);
        String reading = h.inspectionReading(Role.INTAKE);
        check(reading.contains("intake UNVERIFIED") && reading.contains("ticks=104")
                && reading.contains("tps=-42.50 A=1.25"), "raw intake " + reading);
        check(h.inspectionReading(Role.LEFT).contains("ticks=105 tps=n/a A=n/a"), "plain motor");
        check(h.inspectionReading(Role.RIGHT).contains("ticks=106 tps=n/a A=n/a"), "invalid motor data");
        check(h.inspectionReading(Role.GATE).contains("last cmd=0.40"), "servo command label");
        check(h.inspectionReading(Role.ENTRY).contains("MISSING ENTRY"), "missing sensor");
        check(h.inspectionCamera() == webcam && h.webcam() == null, "inspection leaked into match profile");
        Hub live = Hub.unverified(b, Mode.TELEOP);
        check(live.inspectionCamera() == null && live.inspectionReading(Role.INTAKE).equals("INSPECT_ONLY"),
                "inspection available to driver");
        b.devices.put("AmirRight", b.devices.get("frontLeft"));
        check(Hub.unverified(b, Mode.INSPECT).inspectionCamera() == null, "camera on ambiguous mapping");
        check(b.writes() == 0, "inspection changed an output");
        groups++;
    }

    private static void discovery() {
        Bench b = new Bench();
        Hub h = instance(b, Mode.INSPECT);
        check(h.ports.found.get(Role.FR).handle == b.devices.get("frontRight"), "fallback name");
        b.devices.put("AmirRight", b.devices.get("frontRight"));
        check(instance(b, Mode.AUTO).ports.conflict.isEmpty(), "same device, two aliases");
        Wire other = new Wire(Role.FR, b.drive, "other", 5);
        b.devices.put("AmirRight", proxy(DcMotorEx.class, other));
        check(instance(b, Mode.TELEOP).ports.conflict.contains("ALIAS"), "split FR");
        b.devices.remove("AmirRight");
        b.devices.put("intake", b.devices.get("shooterLeft"));
        check(instance(b, Mode.AUTO).ports.conflict.contains("DUP"), "same handle");
        b.devices.put("intake", proxy(DcMotorEx.class, new Wire(Role.INTAKE, b.mechanisms, "other", 1)));
        check(instance(b, Mode.AUTO).ports.conflict.contains("DUP"), "same motor bus and port");
        b.devices.put("intake", proxy(DcMotor.class, b.wire(Role.INTAKE)));
        check(!instance(b, Mode.TELEOP).ports.found.containsKey(Role.INTAKE), "current requires DcMotorEx");
        check(instance(b, Mode.INSPECT).ports.found.containsKey(Role.INTAKE), "inspect basic motor");
        check(b.writes() == 0, "lookup changed hardware");
        groups++;
    }

    private static boolean reversed(Role r) {
        return r == Role.FL || r == Role.BR || r == Role.RIGHT;
    }

    private static void mappingBlocked(Bench b, Mode mode, String why) {
        Hub h = new Hub(b, mode);
        Controller control = new Controller(mode, h.ports, Profile.Plan.HOLD, 0);
        check(control.blocked().contains(why), "expected " + why + ", got " + control.blocked());
        OutputGuard guard = new OutputGuard(h.ports, h, b, !control.blocked().isEmpty(), null, control.driveOnly());
        Inputs in = new Inputs();
        in.link = true;
        Pads.read(pad(), in.driver);
        Command c = control.step(0, in);
        check(c.halt && c.quiet(), mode + " mapping fault did not halt " + why);
        guard.apply(c);
        guard.stop("END");
        check(b.writes() == 0, mode + " mapping fault wrote to SDK " + why);
    }

    private static void namedDiscovery() {
        for (String missing : new String[]{"frontLeft", "frontRight", "backLeft", "backRight"}) {
            Bench b = new Bench();
            b.devices.remove(missing);
            mappingBlocked(b, Mode.NAMED, "MISSING");
        }
        Bench b = new Bench();
        b.devices.put("frontRight", b.devices.get("frontLeft"));
        mappingBlocked(b, Mode.NAMED, "DUP");
        b = new Bench();
        Wire shared = new Wire(Role.BL, b.drive, "different description", 0);
        b.wires.put(Role.BL, shared);
        b.devices.put("backLeft", proxy(DcMotor.class, shared));
        mappingBlocked(b, Mode.NAMED, "DUP");
        b = new Bench();
        b.devices.put("intake", proxy(DcMotor.class, b.wire(Role.FL)));
        mappingBlocked(b, Mode.NAMED, "DUP");
        b = new Bench();
        Wire other = new Wire(Role.FR, b.mechanisms, "other", 5);
        b.devices.put("AmirRight", proxy(DcMotor.class, other));
        mappingBlocked(b, Mode.NAMED, "ALIAS");
        check(other.writes.isEmpty(), "ambiguous FR received a write");
        b.devices.put("AmirRight", b.devices.get("frontRight"));
        check(new Hub(b, Mode.NAMED).ports.driveBlock().isEmpty(), "two names for one FR");
        check(b.writes() == 0, "named discovery changed hardware");
        groups++;
    }

    private static void inspectionFaults() {
        Bench b=new Bench();
        b.lookupFault="AmirRight"; // frontRight exists. Errors must never be treated as absent aliases.
        for (Mode mode:new Mode[]{Mode.NAMED,Mode.MANUAL,Mode.DUO}) mappingBlocked(b,mode,"MAP_ERROR FR");
        Hub h=Hub.unverified(b,Mode.INSPECT);
        check(h.inspectionReading(Role.FR).contains("MAP_ERROR FR"),"alias fault shown as missing");
        check(h.describe(Role.FL).contains("ticks=100"),"unrelated inspection hidden");
        b.lookupFault="frontRight";
        b.devices.put("AmirRight",b.devices.get("frontRight"));
        mappingBlocked(b,Mode.NAMED,"MAP_ERROR FR");
        b.lookupFault="spinner"; // a failed collision check must also block output
        mappingBlocked(b,Mode.DUO,"MAP_ERROR SPINNER");
        b.lookupFault="";
        b.devices.put("frontLeft",proxy(DcMotorEx.class,(device,method,args)-> {
            if (method.getName().equals("getCurrentPosition")) throw new IllegalStateException("simulated read");
            return b.wire(Role.FL).invoke(device,method,args);
        }));
        h=Hub.unverified(b,Mode.INSPECT);
        check(h.describe(Role.FL).contains("READ ERROR"),"failing encoder not isolated");
        check(h.inspectionReading(Role.FL).contains("READ ERROR"),"missing encoder fault");
        check(h.describe(Role.BL).contains("ticks=102"),"lost healthy wheel");
        for (Mode mode:new Mode[]{Mode.INSPECT,Mode.DRY}) {
            Hub readOnly=Hub.unverified(b,mode);
            for (Runnable invalid:new Runnable[]{()->readOnly.prepare(Role.FL,false),
                    ()->readOnly.motor(Role.FL,.4,false),()->readOnly.motor(Role.FL,0,false),
                    ()->readOnly.position(.6)}) {
                boolean rejected=false;
                try { invalid.run(); } catch (IllegalStateException expected) { rejected=true; }
                check(rejected && b.writes()==0,"diagnostic sink was writable");
            }
        }
        check(b.writes()==0,"failure handling changed an output");
        groups++;
    }

    /** Exercise the public factory directly, without confirmed() or a manually supplied connection. */
    private static void namedDrive() {
        for (boolean up : new boolean[]{true, false}) {
            Bench b = new Bench();
            if (up) {
                // The original four plain motors alone must work, even without connection text.
                b.devices.clear();
                String[] names = {"frontLeft", "AmirRight", "backLeft", "backRight"};
                for (Role r : Role.values()) if (r.wheel()) {
                    Wire w = new Wire(r, b.drive, "", r.ordinal());
                    b.wires.put(r, w);
                    b.devices.put(names[r.ordinal()], proxy(DcMotor.class, w));
                }
            }
            Hub h = new Hub(b, Mode.NAMED);
            Controller control = new Controller(Mode.NAMED, h.ports, Profile.Plan.HOLD, 0);
            check(control.driveOnly() && control.blocked().isEmpty(), "named drive blocked " + control.blocked());
            for (Role r : Role.values()) check(h.ports.ok(r) == r.wheel(), "named authorization " + r);
            OutputGuard guard = new OutputGuard(h.ports, h, b, false, null, control.driveOnly());
            Gamepad g = pad();
            // MyAmircode mixed raw stick X and -Y before the SDK applied its direction flags.
            int[] signs = up ? new int[]{1, -1, 1, -1} : new int[]{1, 1, 1, 1};
            final int release = 660;
            for (int t = 0; t <= release; t += 20) {
                b.now = t;
                // RB held across START, then neutral. Try moving without RB and pressing it off center.
                // Release everything, press RB centered at 120, move at 140, release RB under load.
                g.right_bumper = t < 40 || t == 80 || (t >= 120 && t < release);
                boolean push = t == 20 || t == 60 || t == 80 || t >= 140;
                g.left_stick_y = up && push ? -1 : 0;
                g.left_stick_x = !up && push ? 1 : 0;
                Inputs in = new Inputs();
                in.link = true;
                Pads.read(g, in.driver);
                h.read(t, in, control.driveOnly());
                guard.apply(control.step(t, in));
                if (t < 40) check(b.writes() == 0, "RB held through START wrote to SDK");
                if (t < 140 || t == release) b.stopped();
                else for (Role r : b.wires.keySet()) if (r.wheel()) {
                    double power = b.wire(r).command * signs[r.ordinal()];
                    check(power > 0 && power <= 1, "named power " + r + " at " + t + " = " + power);
                    if (t >= 620) check(power == 1, "full stick never reached cap " + r);
                }
            }
            guard.stop("END");
            b.stopped();
            for (Wire w : b.wires.values()) {
                if (!w.role.wheel()) check(w.writes.isEmpty(), "named drive touched " + w.role);
                else {
                    Direction direction = reversed(w.role) ? Direction.REVERSE : Direction.FORWARD;
                    check(w.writes.subList(0, 4).equals(Arrays.asList("setPower 0.0", "setDirection " + direction,
                            "setMode RUN_WITHOUT_ENCODER", "setZeroPowerBehavior BRAKE")), "named setup " + w.role);
                }
            }
        }
        groups++;
    }

    /** Run the manual profile through the public Hub, with plain DcMotor devices only. */
    private static final class ManualTrial {
        final Bench b;
        final Hub hub;
        final Controller control;
        final OutputGuard guard;
        final Gamepad g = pad();

        ManualTrial(Bench b) {
            this.b = b;
            hub = new Hub(b, Mode.MANUAL);
            control = new Controller(Mode.MANUAL, hub.ports, Profile.Plan.HOLD, 0);
            check(!control.driveOnly() && control.blocked().isEmpty(), "manual blocked " + control.blocked());
            guard = new OutputGuard(hub.ports, hub, b, !control.blocked().isEmpty(), null, control.driveOnly());
            check(b.writes() == 0, "manual INIT writes");
        }

        void tick() { tick(false); }

        void tick(boolean stop) {
            Inputs in = new Inputs();
            in.link = true;
            in.stop = stop;
            Pads.read(g, in.driver);
            hub.read(b.now, in, control.driveOnly());
            guard.apply(control.step(b.now, in));
            check(guard.latched() == stop, "manual guard at " + b.now + " ms: " + guard.reason);
            b.now += 20;
        }

        void arm() {
            g.a = true;
            tick();
            tick();
            check(b.writes() == 0, "manual A held through START");
            g.a = false;
            tick();
            b.stopped();
            tick();
            b.stopped();
            check(b.wire(Role.GATE).writes.isEmpty(), "manual gate moved before fresh A");
            g.a = true;
            tick();
            b.stopped();
            check(b.wire(Role.GATE).writes.isEmpty(), "drive arm touched gate");
            g.a = false;
            tick();
            g.dpad_up = true;
            tick();
            if (hub.ports.feed()) check(b.wire(Role.GATE).position == .85, "fresh UP did not close gate");
            g.dpad_up = false;
            tick();
            b.stopped();
        }
    }

    private static final class CrewTrial implements OutputGuard.Check {
        final Bench b=new Bench(true);
        final Gamepad d=pad(),o=pad();
        final Hub hub;
        final Controller control;
        final OutputGuard guard;
        final Inputs.Pad a=new Inputs.Pad(),z=new Inputs.Pad();

        CrewTrial(boolean alias) {
            if (alias) b.devices.put("frontRight",b.devices.remove("AmirRight"));
            o.setGamepadId(8);
            hub=new Hub(b,Mode.DUO);
            control=new Controller(Mode.DUO,hub.ports,Profile.Plan.HOLD,0);
            check(control.blocked().isEmpty() && hub.p.duoByName,"Duo discovery");
            guard=new OutputGuard(hub.ports,hub,this,false,null,false);
            check(b.writes()==0,"Duo INIT");
        }
        @Override public boolean allowed() { return d.getGamepadId()==7 && o.getGamepadId()==8; }
        @Override public long nowMs() { return b.now; }
        @Override public boolean permitsDuo(Command c) {
            Pads.live(d,a); Pads.live(o,z);
            return control.crew().permits(a,z,c);
        }
        Command step(boolean releaseBumper) {
            Inputs i=new Inputs(); i.link=true;
            Pads.read(d,i.driver); Pads.read(o,i.observer);
            hub.read(b.now,i);
            Command c=control.step(b.now,i);
            if (releaseBumper) o.right_bumper=false;
            guard.apply(c); b.now+=20;
            return c;
        }
        void tick(int n) { for (int j=0;j<n;j++) step(false); }
    }

    private static void heldControls() {
        for (int side=0;side<2;side++) for (int key=0;key<5;key++) {
            CrewTrial t=new CrewTrial(false);
            Gamepad g=side==0?t.d:t.o;
            g.right_stick_y=key==0?-.6f:0;
            g.right_stick_x=key==1?.8f:0;
            g.left_stick_button=key==2;
            g.right_stick_button=key==3;
            g.touchpad=key==4;
            Inputs.Pad snapshot=new Inputs.Pad(),live=new Inputs.Pad();
            Pads.read(g,snapshot); Pads.live(g,live);
            check(!snapshot.crewNeutral(.08) && !live.crewNeutral(.08),"ignored input "+key);
            check("RELEASE_BOTH".equals(t.step(false).reason),"primed with extra stick");
            t.d.a=t.o.a=true;t.tick(2);
            check(t.b.writes()==0,"writes before release");
            t.d.a=t.o.a=false;
            g.right_stick_x=.02f;g.right_stick_y=-.02f;
            g.left_stick_button=g.right_stick_button=g.touchpad=false;
            check("BOTH_PRESS_A".equals(t.step(false).reason),"dead zone after extra input");
            t.d.a=t.o.a=true;
            check(t.step(false).manual==Command.Manual.ARM,"fresh arm");
            t.d.a=t.o.a=false;t.tick(1);
            t.d.right_bumper=true;t.tick(1);
            t.d.left_stick_y=-1;t.tick(1);
            check(t.b.wire(Role.FL).command>0,"cannot move after valid release");
            g.right_stick_y=1;
            check(t.step(false).reason.equals("RELEASE_STICKS_TOUCH"),"extra input did not cancel");
            t.b.stopped();
            g.right_stick_y=0;t.tick(3);
            t.b.stopped();t.guard.stop("END");
        }
        groups++;
    }
    private static void withTwoPads() {
        for (boolean alias:new boolean[]{false,true}) {
            CrewTrial t=new CrewTrial(alias);
            Gamepad d=t.d, o=t.o;
            Bench b=t.b;
            o.a=d.a=true; t.tick(3);
            check(b.writes()==0,"Duo pre-held A");
            d.a=o.a=false; t.tick(1);
            d.a=o.a=true; t.tick(1); d.a=o.a=false; t.tick(16);
            o.dpad_down=true; t.tick(1); o.dpad_down=false; t.tick(1);
            check(t.control.lastStatus().exact && t.control.lastStatus().high==0,"GP2 count");
            for (Wire w:b.wires.values()) if (w.role.motor() && w.role!=Role.SPINNER) {
                Direction sign=reversed(w.role)?Direction.REVERSE:Direction.FORWARD;
                check(w.writes.get(1).equals("setDirection "+sign),"Duo preserves sign "+w.role);
            }
            d.right_bumper=true; t.tick(1);
            d.left_stick_y=-1; o.right_bumper=true;
            t.tick(26);
            check(b.wire(Role.FL).command==1 && b.wire(Role.FR).command==-1 &&
                    b.wire(Role.BL).command==1 && b.wire(Role.BR).command==-1,"T4 mix");
            check(b.wire(Role.INTAKE).command==-1,"Duo simultaneous pickup");
            check(b.wire(Role.GATE).writes.isEmpty(),"unexpected gate");
            check(t.step(true).manualVeto,"live GP2 veto");
            b.stopped();
            t.guard.stop("QUIT"); b.stopped();
            check(b.voltageReads==0 && b.wire(Role.GATE).writes.isEmpty(),"unused devices");
        }
        Bench duplicate=new Bench(true);
        duplicate.devices.put("backRight",duplicate.devices.get("shooterRight"));
        mappingBlocked(duplicate,Mode.DUO,"DUP");
        CrewTrial noLive=new CrewTrial(false);
        OutputGuard missingPermit=new OutputGuard(noLive.hub.ports,noLive.hub,noLive.b,false,null);
        missingPermit.apply(vector(0));
        check(noLive.b.writes()==0,"Duo with no live check");
        groups++;
    }

    private static void manualDiscovery() {
        Bench duplicate = new Bench(true);
        duplicate.devices.put("shooterRight", duplicate.devices.get("intake"));
        mappingBlocked(duplicate, Mode.MANUAL, "DUP");
        Bench b = new Bench(true);
        b.devices.put("frontRight", b.devices.remove("AmirRight"));
        b.devices.remove("shooterRight");
        ManualTrial trial = new ManualTrial(b);
        trial.arm();
        trial.g.right_bumper = true;
        trial.tick();
        check(b.wire(Role.INTAKE).command == -1, "missing shooter disabled intake");
        trial.g.right_bumper = false;
        trial.tick();
        trial.g.y = true;
        trial.tick();
        b.stopped();
        check(b.wire(Role.LEFT).writes.isEmpty() && b.wire(Role.GATE).writes.isEmpty(),
                "partial shooter received writes");
        trial.guard.stop("END");
        groups++;
    }

    private static void manualControls() {
        Bench b = new Bench(true);
        b.devices.remove("spinner");
        ManualTrial trial = new ManualTrial(b);
        Gamepad g = trial.g;
        Wire gate = b.wire(Role.GATE);
        trial.arm();
        check(gate.position == .85, "manual UP did not close gate");
        for (Wire w : b.wires.values()) if (w.role.motor() && w.role != Role.SPINNER) {
            Direction direction = reversed(w.role) ? Direction.REVERSE : Direction.FORWARD;
            String zero = w.role.roller() ? "FLOAT" : "BRAKE";
            check(w.writes.size() >= 4 && w.writes.subList(0, 4).equals(Arrays.asList("setPower 0.0",
                    "setDirection " + direction, "setMode RUN_WITHOUT_ENCODER", "setZeroPowerBehavior " + zero)),
                    "manual setup " + w.role + " " + w.writes);
        }
        g.left_stick_y = -1;
        trial.tick();
        check(b.wire(Role.FL).command > 0 && b.wire(Role.BL).command > 0
                && b.wire(Role.FR).command < 0 && b.wire(Role.BR).command < 0, "manual stick mix");
        for (int i = 1; i < 25; i++) trial.tick();
        check(b.wire(Role.FL).command == 1 && b.wire(Role.BL).command == 1
                && b.wire(Role.FR).command == -1 && b.wire(Role.BR).command == -1, "manual full drive");
        g.left_trigger = 1;
        trial.tick();
        check(b.wire(Role.FL).command == .35 && b.wire(Role.BL).command == .35
                && b.wire(Role.FR).command == -.35 && b.wire(Role.BR).command == -.35, "manual slow drive");
        g.left_trigger = 0;
        g.left_stick_y = 0;
        trial.tick();
        b.stopped();
        for (boolean collect : new boolean[]{true, false}) {
            g.right_bumper = collect;
            g.left_bumper = !collect;
            trial.tick();
            check(b.wire(Role.INTAKE).command == (collect ? -1 : 1), "manual intake " + collect);
            check(b.wire(Role.LEFT).command == 0 && b.wire(Role.RIGHT).command == 0, "intake spun shooter");
            g.left_bumper = g.right_bumper = false;
            trial.tick();
            b.stopped();
        }
        g.y = true;
        for (int i = 0; i < 40; i++) {
            trial.tick();
            check(b.wire(Role.LEFT).command == -.85 && Math.abs(b.wire(Role.RIGHT).command + .85 * .85) < 1e-9,
                    "manual shooter power at " + b.now);
            check(gate.position == .85 && b.wire(Role.INTAKE).command == 0, "Y fed without X");
        }
        g.x = true;
        trial.tick();
        check(gate.position == .30, "fresh X did not open gate");
        g.x = false;
        trial.tick();
        check(gate.position == .85, "X release did not close gate");
        g.x = true;
        trial.tick();
        check(gate.position == .85, "second X reopened gate during same Y");
        g.x = g.y = false;
        trial.tick();
        b.stopped();
        g.right_bumper = true;
        trial.tick();
        check(b.wire(Role.INTAKE).command == -1, "manual STOP fixture was idle");
        int beforeStop = gate.writes.size();
        trial.tick(true);
        b.stopped();
        trial.guard.stop("FINALLY");
        check(gate.writes.size() == beforeStop, "manual STOP wrote to gate");
        groups++;
    }

    /**
     * Only the fixture's per-instance profile receives synthetic measurements.
     * Revalidate discovered identities in a separate Ports instance for the guard.
     * The original Hub.ports stays passive. Active sensor values below are injected
     * as Inputs, so this test does not claim to exercise physical sensor drivers.
     */
    private static Ports confirmed(Hub h, Bench b) {
        Profile p = h.p;
        p.mechanisms = Fixture.configured();
        p.layout = Profile.Layout.MECANUM;
        p.driveVerified = p.wheelEncoders = p.visualPickup = p.allowManualPose = true;
        p.alliance = Profile.Alliance.RED;
        Map<String, Ports.Device> observed = new HashMap<>();
        for (Role role : b.wires.keySet()) {
            String name = role == Role.FR ? "frontRight" : p.pins.get(role).name;
            Ports.Device d = h.ports.found.get(role);
            check(d.handle == b.devices.get(name), "wrong physical lookup " + role);
            p.confirm(role, name, "", b.wire(role).address, reversed(role) ? -1 : 1);
            observed.put(name, d);
        }
        for (Role role : new Role[]{Role.ENTRY, Role.EXIT, Role.BALL, Role.HOME}) {
            String name = "SIM_" + role;
            p.confirm(role, name, "", name, 1);
            observed.put(name, new Ports.Device(proxy(DigitalChannel.class, UNUSED), null, -1, name));
        }
        p.confirm(Role.IMU, "imu", "", "SIM_IMU", 1);
        p.confirm(Role.CLEAR, "range", "", "SIM_RANGE", 1);
        observed.put("imu", new Ports.Device(proxy(IMU.class, UNUSED), null, -1, "SIM_IMU"));
        observed.put("range", new Ports.Device(proxy(DistanceSensor.class, UNUSED), null, -1, "SIM_RANGE"));
        Ports active = new Ports(p, (r, name) -> observed.get(name));
        check(active.driveBlock().isEmpty() && active.intake() && active.rollers() && active.feed(), "fixture");
        check(!h.ports.ok(Role.FL) && !Profile.unverified().driveVerified, "test data leaked");
        return active;
    }

    private static void checkSetup(Bench b) {
        for (Role r : b.wires.keySet()) {
            Wire w = b.wire(r);
            if (!r.motor() || r == Role.SPINNER) {
                check(w.writes.isEmpty(), "unexpected setup " + r);
                continue;
            }
            Direction direction = reversed(r) ? Direction.REVERSE : Direction.FORWARD;
            DcMotor.RunMode mode = r.roller() ? DcMotor.RunMode.RUN_USING_ENCODER : DcMotor.RunMode.RUN_WITHOUT_ENCODER;
            DcMotor.ZeroPowerBehavior zero = r.wheel() ? DcMotor.ZeroPowerBehavior.BRAKE : DcMotor.ZeroPowerBehavior.FLOAT;
            check(w.writes.equals(Arrays.asList("setPower 0.0", "setDirection " + direction,
                    "setMode " + mode, "setZeroPowerBehavior " + zero)), r + " setup " + w.writes);
        }
    }

    private static void driver() {
        Bench b = new Bench();
        Hub h = instance(b, Mode.TELEOP);
        Ports ports = confirmed(h, b);
        Controller control = new Controller(Mode.TELEOP, ports, Profile.Plan.HOLD, 0);
        OutputGuard guard = new OutputGuard(ports, h, b, false, null);
        Gamepad g = pad();
        int openings = 0;
        boolean feeding = false;
        for (int t = 0; t <= 1540; t += 20) {
            b.now = t;
            Inputs in = new Inputs();
            in.link = in.stationary = true;
            in.stop = t == 1520;
            g.left_stick_y = t == 0 || t == 40 ? -1 : 0;
            g.dpad_down = t == 340;
            g.dpad_right = g.right_bumper = t >= 400 && t < 600;
            g.dpad_left = g.y = t >= 680;
            g.x = t == 700 || t >= 940;
            Pads.read(g, in.driver);
            Mechanisms.Input m = in.sensors;
            m.sampleMs = t;
            m.entry = t >= 420 && t <= 500;
            m.atGate = t >= 600 && t <= 940;
            m.exit = t > 940 && t <= 1020;
            m.home = !m.exit;
            m.intakeAmps = 1;
            m.leftTps = t >= 700 ? 1000 : 0;
            m.rightTps = t >= 700 ? 900 : 0;
            m.leftTicks = t;
            m.rightTicks = (int) Math.round(t * .9);
            Command c = control.step(t, in);
            guard.apply(c);
            if (t == 0) check(b.writes() == 0, "held at start");
            if (t == 20) checkSetup(b);
            if (t == 40) {
                for (Role r : b.wires.keySet()) if (r.wheel()) {
                    check(b.wire(r).command > 0 && b.wire(r).command == c.demand(r), "double inversion " + r);
                }
            }
            if (t == 440) {
                check(b.wire(Role.INTAKE).last().equals("setPower 0.3"), "pickup wire");
                check(b.wire(Role.LEFT).command == 0 && b.wire(Role.RIGHT).command == 0, "pickup moved rollers");
            }
            if (t == 900) {
                check(c.mech.ready && b.wire(Role.GATE).writes.isEmpty(), "early X queued");
                check(b.wire(Role.LEFT).last().equals("setVelocity 1000.0"), "left velocity");
                check(b.wire(Role.RIGHT).last().equals("setVelocity 900.0"), "right velocity");
                check(b.wire(Role.INTAKE).command == 0, "spin moved intake");
            }
            if (c.mech.feeding && !feeding) openings++;
            feeding = c.mech.feeding;
            if (t == 940) check(b.wire(Role.GATE).position == h.p.mechanisms.open, "no opening");
            if (t == 1140) check(b.wire(Role.GATE).position == h.p.mechanisms.closed, "no closing");
            if (t == 1500) check(c.mech.released == 1 && c.mech.collected == 1, "one transition");
            if (t >= 1520) b.stopped();
            else check(!guard.latched(), "unexpected stop " + guard.reason);
        }
        check(openings == 1 && guard.latched(), "stroke count / STOP");
        int gateWrites = b.wire(Role.GATE).writes.size();
        guard.stop("FINALLY");
        check(b.wire(Role.GATE).writes.size() == gateWrites, "servo moved at shutdown");
        groups++;
    }

    private static void sameDrive() {
        EnumMap<Role, List<String>> previous = new EnumMap<>(Role.class);
        for (Mode mode : new Mode[]{Mode.TELEOP, Mode.AUTO}) {
            Bench b = new Bench();
            Hub h = instance(b, mode);
            Ports ports = confirmed(h, b);
            Profile p = h.p;
            p.mechanisms = new Mechanisms.Config(); // the basic lane requires no mechanism
            p.imuVerified = true;
            p.stillYawRate = 1;
            Profile.Lane lane = p.red;
            lane.maximum = Profile.Plan.LEAVE_PARK;
            lane.start = "sim";
            lane.partner = "clear";
            lane.onboard = lane.outsideControlled = 0;
            lane.tiles = 4;
            lane.placement = lane.contactsClear = lane.encoders = lane.corridor = true;
            lane.maxCmSec = 80;
            lane.ticksPerCm = 25;
            lane.parkCm = 40;
            lane.toleranceCm = 1;
            lane.power = p.slewPerSec * .020; // same robot request as first 20 ms of stick ramp
            lane.maxYawDeg = 6;
            lane.maxSlipCm = 3;
            lane.obstacleCm = 10;
            lane.stallMs = 500;
            lane.travelMs = 8000;
            Controller ctrl = new Controller(mode, ports, Profile.Plan.LEAVE_PARK, 0);
            check(ctrl.blocked().isEmpty(), "drive fixture " + ctrl.blocked());
            OutputGuard guard = new OutputGuard(ports, h, b, false, null, ctrl.driveOnly());
            Gamepad g = pad();
            for (int t = 0; t <= 60; t += 20) {
                b.now = t;
                Inputs i = new Inputs();
                i.link = i.positionValid = true;
                i.xCm = i.headingDeg = i.yawRate = 0;
                i.obstacleCm = 80;
                i.sensors.sampleMs = t;
                // Opposing stick, system button and disconnected DS gamepad are ignored in AUTO.
                g.left_stick_y = mode == Mode.AUTO ? 1 : t >= 40 ? -1 : 0;
                g.start = mode == Mode.AUTO;
                if (t == 60 || mode == Mode.AUTO) g.setGamepadId(Gamepad.ID_UNASSOCIATED);
                Pads.read(g, i.driver);
                i.stop = mode == Mode.AUTO && t == 60;
                Command c = ctrl.step(t, i);
                guard.apply(c);
                if (t == 40) check(b.wire(Role.FL).command == lane.power, "no forward power " + mode);
                if (t == 60) check(c.halt && guard.latched(), "pad disconnect or STOP");
            }
            b.stopped();
            for (Wire w : b.wires.values()) {
                if (!w.role.wheel()) check(w.writes.isEmpty(), "drive-only activated " + w.role);
                else if (mode == Mode.TELEOP) previous.put(w.role, w.writes);
                else check(w.writes.equals(previous.get(w.role)), "SDK trace differed " + w.role);
            }
        }
        groups++;
    }

    private static Command vector(long now) {
        Command command = new Command(now);
        command.authorized = true;
        command.expiresMs = now + 75;
        return command;
    }

    private static void interruptedWrite() {
        for (int stage = 0; stage < 3; stage++) {
            boolean stop = stage > 0;
            Bench b = new Bench();
            Hub h = instance(b, Mode.AUTO);
            OutputGuard guard = new OutputGuard(confirmed(h, b), h, b, false, null);
            guard.apply(vector(0));
            checkSetup(b);
            b.wire(Role.RIGHT).onVelocity = () -> {
                if (!stop) throw new IllegalStateException("synthetic velocity failure");
                b.online = false;
            };
            b.now = 20;
            Command cmd = vector(b.now);
            cmd.mech.leftTps = 1000;
            cmd.mech.rightTps = 900;
            if (stage < 2) {
                cmd.mech.busy = cmd.mech.feeding = true;
                cmd.mech.gate = h.p.mechanisms.open;
            }
            guard.apply(cmd);
            check(guard.latched() && b.wire(Role.GATE).writes.isEmpty(), "gate after interrupted write");
            b.stopped();
            int writes = b.writes();
            b.online = true;
            guard.apply(cmd);
            check(b.writes() == writes, "latched guard resumed");
        }
        groups++;
    }

    private static void portCheck() {
        for (int caseId = 0; caseId < 4; caseId++) {
            Bench b = new Bench();
            Hub h = instance(b, Mode.PORT);
            Ports ports = confirmed(h, b);
            h.p.benchRole = Role.GATE;
            h.p.benchServoFrom = .4;
            h.p.benchServoTo = .42;
            h.p.benchMs = 120;
            OutputGuard guard = new OutputGuard(ports, h, b, false, Role.GATE);
            Command rest = vector(0);
            rest.bench = Role.GATE;
            guard.apply(rest);
            check(b.writes() == 0, "servo init");
            if (caseId == 1) b.wire(Role.GATE).position = Double.NaN;
            if (caseId == 2) b.wire(Role.GATE).position = .2;
            if (caseId == 3) b.deadman = false;
            b.now = 20;
            Command pulse = vector(b.now);
            pulse.bench = Role.GATE;
            pulse.mech.gate = .42;
            guard.apply(pulse);
            check(guard.latched() == (caseId != 0), "servo origin or deadman " + caseId);
            guard.stop("STOP");
            check(b.writes() == (caseId == 0 ? 1 : 0), "servo write count " + caseId);
            b.stopped();
        }
        groups++;
    }

    private static void wheelInspection() {
        org.firstinspires.ftc.teamcode.drive.WheelSurvey.Frame frame=
                new org.firstinspires.ftc.teamcode.drive.WheelSurvey.Frame();
        for (boolean alias:new boolean[]{false,true}) {
            Bench b=new Bench(alias);
            Hub inspect=Hub.wheelInspection(b);
            check(inspect.ports.driveBlock().isEmpty(),"name binding");
            for (int mask=0;mask<16;mask++) {
                for (Role r:Role.values()) if (r.wheel()) {
                    Wire w=b.wire(r);
                    w.readDirection=(mask&(1<<r.ordinal()))==0?Direction.FORWARD:Direction.REVERSE;
                    w.tickOffset=(mask-8)*400;
                }
                inspect.wheelRead(frame);
                check(frame.issue.isEmpty(),frame.issue);
                for (int i=0;i<4;i++) {
                    check(frame.direction[i]==((mask&(1<<i))==0?1:-1),"sign "+mask);
                    check(frame.ticks[i]==100+i+(mask-8)*400 && frame.mode[i]==1,"ticks");
                }
            }
            b.wire(Role.FL).readMode=DcMotor.RunMode.STOP_AND_RESET_ENCODER;
            inspect.wheelRead(frame);
            check(frame.issue.equals("CHECK_MODE FL"),"reset must block");
            b.wire(Role.FL).readMode=DcMotor.RunMode.RUN_TO_POSITION;
            inspect.wheelRead(frame);
            check(frame.issue.equals("CHECK_MODE FL"),"position mode must block");
            b.wire(Role.FL).readMode=DcMotor.RunMode.RUN_USING_ENCODER;
            for (double value:new double[]{-1,.001,Double.NaN}) {
                b.wire(Role.BR).command=value;
                inspect.wheelRead(frame);
                check(frame.issue.equals("POWER_REPORTED BR"),"nonzero or unknown");
            }
            b.wire(Role.BR).command=0;
            b.wire(Role.FR).rejectCounter=true;
            inspect.wheelRead(frame);
            check(frame.issue.startsWith("READ_ERROR"),"partial sample must fail");
            b.wire(Role.FR).rejectCounter=false;
            new Hub(b,Mode.NAMED).wheelRead(frame);
            check(frame.issue.equals("INSPECT_ONLY"),"must be read only");
            try { inspect.prepare(Role.FL,false); throw new AssertionError("initialization accepted"); }
            catch (IllegalStateException expected) { check(expected.getMessage().equals("READ_ONLY"),"write lock"); }
            try { inspect.position(0);throw new AssertionError("gate write accepted"); }
            catch (IllegalStateException expected) { check(expected.getMessage().equals("READ_ONLY"),"gate lock"); }
            b.devices.put("frontRight",b.devices.get("backRight"));
            Hub.wheelInspection(b).wheelRead(frame);
            check(!frame.issue.isEmpty(),"alias or duplicate");
            b.devices.remove("frontLeft");
            b.devices.remove("frontRight");
            Hub.wheelInspection(b).wheelRead(frame);
            check(!frame.issue.isEmpty() && b.writes()==0,"missing wheel and no actuator writes");
        }
        groups++;
    }

    public static void main(String[] args) {
        wheelInspection();
        passive();
        diagnostics();
        inspectionFaults();
        discovery();
        namedDiscovery();
        namedDrive();
        heldControls(); withTwoPads();
        manualDiscovery();
        manualControls();
        driver();
        sameDrive();
        interruptedWrite();
        portCheck();
        System.out.println("HubContract PASS groups=" + groups + " checks=" + checks
                + " FTC interfaces, synthetic devices, no hardware");
    }
}

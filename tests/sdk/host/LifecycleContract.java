package tests.sdk;

import android.content.ContextWrapper;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LifecycleFlags;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.hardware.Gamepad;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.internal.network.NetworkConnectionHandler;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Diagnostics;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.opmode.*;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import tests.sdk.HubContract.Bench;
import tests.sdk.HubContract.Wire;

/**
 * Real, precompiled TeamCode and FTC 12 LinearOpMode/Gamepad. Android process counter
 * and network indicator are test doubles on this JVM only. The optional camera stand-in
 * emits SDK-parsed samples. No live hardware or SDK services.
 */
public final class LifecycleContract {
    private static int checks,executions,journals;
    private static void check(boolean valid,String message) {
        checks++;
        if (!valid) throw new AssertionError(message);
    }
    private static final List<Class<? extends LinearOpMode>> MENU=Arrays.asList(
        Inspect.class,IntakeCheck.class,FeederCheck.class,ShooterCheck.class,VisionCheck.class,
        BallCheck.class,ColorCheck.class,TagCheck.class,AutoCheck.class,WheelCheck.class,DuoCheck.class,DryRun.class,
        Driver.class,MatchAuto.class,PracticeDrive.class,PracticeManual.class,PracticeDuo.class);
    private enum Trial { CANCEL_INIT, IDLE, STOP_DURING_WRITE, LOST_RADIO, LOST_PAD, VETO, FAIL_WRITE,
        MISSING_CAMERA, LATE_INIT, ZERO_FAILED, REHEARSAL, VIEW, TRACE, STOP_CAMERA_FAILURE, CADENCE, WHEELS, WHEEL_LOST,
        STICK_CENTER, STICK_REVERSE, PASSIVE_LIMIT }
    static final class Storage extends ContextWrapper {
        final File folder;
        Storage(File folder) { super(null); this.folder=folder; }
        @Override public File getExternalFilesDir(String type) { return folder; }
    }

    private static final class Script implements InvocationHandler {
        final Trial trial;
        final LinearOpMode mode;
        final Gamepad one=new Gamepad(),two=new Gamepad();
        final String name;
        final LoopMeter meter;
        final boolean diagnostic,duo;
        final NetworkConnectionHandler radio=NetworkConnectionHandler.getInstance();
        final Path folder;
        final Bench bench;
        final Limelight3A simulatedCamera;
        final StringBuilder screen=new StringBuilder();
        int init,active,powered,zeroMask;
        Role changeAt=Role.FL;
        long previous,stopAt,zeroAt,startedAt;
        final long[] intervals=new long[2000];
        boolean interrupted;
        String last="",reason="";
        Script(Class<? extends LinearOpMode> type,Trial trial,Path root) throws ReflectiveOperationException {
            this.trial=trial;
            mode=type.getConstructor().newInstance();
            name=type.getSimpleName();
            meter=new LoopMeter(name+"/"+trial);
            TeleOp annotation=type.getAnnotation(TeleOp.class);
            diagnostic=annotation!=null && annotation.group().equals("Diagnostics");
            duo=type==PracticeDuo.class;
            check(annotation!=null || type.getAnnotation(Autonomous.class)!=null,"no menu entry "+type);
            folder=root.resolve(name+"-"+trial);
            one.setGamepadId(1); two.setGamepadId(2);
            radio.simulateConnection(true);
            bench=new Bench(true,new Storage(folder.toFile()));
            if (trial==Trial.VIEW || trial==Trial.TRACE || trial==Trial.STOP_CAMERA_FAILURE
                    || trial==Trial.PASSIVE_LIMIT) {
                simulatedCamera=new Limelight3A(type==TagCheck.class,trial==Trial.STOP_CAMERA_FAILURE);
                bench.devices.put("limelight",simulatedCamera);
            } else simulatedCamera=null;
            for (Wire wire:bench.wires.values()) wire.onPower=()->power(wire);
            mode.gamepad1=one; mode.gamepad2=two; mode.hardwareMap=bench;
            if (mode instanceof DuoCheck) mode.hardwareMap=null; // zero lookups, even in INIT
            mode.telemetry=(Telemetry)Proxy.newProxyInstance(Telemetry.class.getClassLoader(),
                    new Class<?>[]{Telemetry.class},this);
        }

        private void power(Wire w) {
            if (trial==Trial.STICK_CENTER || trial==Trial.STICK_REVERSE) {
                if (w.command==0) {
                    if (interrupted && w.role.wheel()) zeroMask|=1<<w.role.ordinal();
                    if (zeroMask==15) LifecycleFlags.stop(mode);
                    return;
                }
                check(w.role.wheel() && mode.isStarted() && !interrupted,
                        "stale wheel after stick change in "+name+" at "+changeAt+" then "+w.role);
                powered++;
                if (w.role==changeAt) {
                    interrupted=true;
                    one.left_stick_y=trial==Trial.STICK_CENTER?0:1;
                }
                return;
            }
            if (w.command==0) {
                if (trial==Trial.CADENCE && interrupted && w.role==Role.FL && zeroAt==0) zeroAt=System.nanoTime();
                if (trial==Trial.ZERO_FAILED && interrupted && w.role==Role.FL)
                    throw new IllegalStateException("simulated zero failure");
                return;
            }
            check(mode.isStarted() && !mode.isStopRequested() && !diagnostic,"power outside run "+name);
            check(trial!=Trial.IDLE && trial!=Trial.CANCEL_INIT && !interrupted,"unexpected motion "+name);
            if (trial==Trial.CADENCE) {
                check(w.role.wheel() && Math.abs(w.command)<=1,"unexpected channel");
                if (w.role!=Role.FL) return;
                long now=System.nanoTime();
                if (previous!=0) intervals[powered-1]=now-previous;
                previous=now;
                if (++powered==751) {
                    interrupted=true;
                    stopAt=System.nanoTime();
                    LifecycleFlags.stop(mode);
                }
                return;
            }
            check(w.role==Role.FL && w.command>0 && w.command<=1,"unexpected first motion "+w.role+" "+w.command);
            powered++;
            interrupted=true;
            switch(trial) {
                case STOP_DURING_WRITE: case MISSING_CAMERA: LifecycleFlags.stop(mode); break;
                case ZERO_FAILED: radio.simulateConnection(false); break;
                case LOST_RADIO: radio.simulateConnection(false); break;
                case LOST_PAD: two.setGamepadId(Gamepad.ID_UNASSOCIATED); break;
                case VETO: two.b=true; break;
                case FAIL_WRITE: throw new IllegalStateException("simulated bus failure");
                default: throw new AssertionError(trial);
            }
        }

        @Override public Object invoke(Object proxy,java.lang.reflect.Method method,Object[] args) {
            switch(method.getName()) {
                case "setMsTransmissionInterval": return null;
                case "addData":
                    screen.append(args[0]).append(' ');
                    if (args.length==3) screen.append(String.format(Locale.US,(String)args[1],(Object[])args[2]));
                    else screen.append(args[1]);
                    screen.append('\n');
                    return null;
                case "addLine":
                    if (args!=null && args.length!=0) screen.append(args[0]).append('\n');
                    return null;
                case "update":
                    last=screen.toString();
                    screen.setLength(0);
                    check(!last.isEmpty(),"empty screen "+name);
                    if (mode.isStarted()) during(); else before();
                    return true;
                default: throw new AssertionError("unhandled telemetry "+method);
            }
        }
        private void before() {
            check(++init<=4 && bench.writes()==0,"INIT writes or stuck "+name);
            if (trial==Trial.CANCEL_INIT) {
                LifecycleFlags.stop(mode);
                return;
            }
            if (trial==Trial.REHEARSAL) {
                check(last.contains("SIM ONLY"),last);
                if (init==1) { check(last.contains("GP1_X_LOCK"),last); two.dpad_left=true; return; }
                if (init==2) { check(last.contains("1 LB drive RT slow"),last); two.dpad_left=false; return; }
                if (init==3) { one.x=true; return; }
                check(last.contains("LOCKED"),last);
                one.x=false;
            }
            if (duo && trial!=Trial.IDLE) {
                if (trial==Trial.MISSING_CAMERA && init<=2) {
                    one.dpad_right=init==1;
                    return;
                }
                if (init==(trial==Trial.MISSING_CAMERA?3:1)) {
                    check(last.contains("GP1_X_LOCK"),last);
                    one.x=true;
                    return;
                }
                check(last.contains("LOCKED"),last);
                if (trial==Trial.MISSING_CAMERA) check(last.contains("CAMERA_UNAVAILABLE"),last);
                one.x=false;
            }
            meter.sample("INIT");
            meter.begin();
            startedAt=System.nanoTime();
            LifecycleFlags.start(mode);
            if (trial==Trial.LATE_INIT) {
                // INIT telemetry overlaps START by longer than the live maximum tick duration.
                try { Thread.sleep(155); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            }
        }
        private void during() {
            if (trial==Trial.PASSIVE_LIMIT) {
                ++active;
                check(active<=800 && bench.writes()==0 && !last.contains("Diagnostic stopped"),name+" "+last);
                // Practice controls must not leak through a diagnostic. No A/X or camera requests.
                boolean held=active%8<4;
                one.left_stick_y=held?-1:0;
                one.right_bumper=two.right_bumper=held;
                one.right_trigger=two.right_trigger=held?1:0;
                one.y=two.y=held;
                one.dpad_right=active%16==3;
                one.b=two.b=active%16==6;
                return;
            }
            check(++active<=(trial==Trial.CADENCE?18:trial==Trial.WHEELS?22:10),"missing stop "+name+" "+last);
            if (trial==Trial.WHEEL_LOST) {
                check(bench.writes()==0 && last.contains("READ ONLY"),"no write after loss");
                one.a=active==4;
                if (active==5) {
                    check(last.contains("RECORDING"),last);
                    bench.wire(Role.FL).tickOffset=-700;
                    one.setGamepadId(-1);
                }
                if (active==6) {
                    check(last.contains("CHECK_GP1"),last);
                    one.setGamepadId(3);one.x=true;
                }
                if (active==7) { one.x=false; one.y=true; }
                if (active==8) {
                    check(last.contains("WAIT") && !last.contains("Wheels CSV"),last);
                    LifecycleFlags.stop(mode);
                }
                return;
            }
            if (trial==Trial.WHEELS) {
                check(bench.writes()==0 && last.contains("READ ONLY"),"wheel output "+last);
                one.a=active==4;
                one.x=active==10;
                one.y=active==12;
                one.dpad_down=active==14;
                if (active==2) { one.a=true;one.x=true; }
                if (active==3) check(last.contains("READY"),"conflicting buttons "+last);
                if (active==5) {
                    check(last.contains("RECORDING"),last);
                    bench.wire(Role.FL).tickOffset=-1000;
                    bench.wire(Role.FR).tickOffset=1001;
                    bench.wire(Role.BL).tickOffset=1002;
                    bench.wire(Role.BR).tickOffset=-1003;
                }
                if (active==11) {
                    check(last.contains("FROZEN") && last.contains("| 1003 | 1003"),last);
                    bench.wire(Role.FR).tickOffset=3333;
                }
                if (active==13) check(last.contains("QUEUED"),last);
                if (active>14 && last.contains("/ SAVED / 1")) LifecycleFlags.stop(mode);
                return;
            }
            if (simulatedCamera!=null) {
                check(bench.writes()==0 && last.contains("READ ONLY"),"passive trace "+last);
                if (active==1) {
                    check(simulatedCamera.starts==0,"automatic camera start");
                    one.a=one.x=true;
                } else if (active==2) {
                    check(simulatedCamera.starts==0,"A + X ambiguous");
                    one.a=one.x=false;
                } else if (active==3) {
                    one.a=trial==Trial.VIEW; one.x=!one.a;
                } else if (active==4) {
                    check(simulatedCamera.starts==1 && simulatedCamera.reads>2,"manual camera "+last);
                    check(last.contains(name.equals("TagCheck")?"RELATIVE_ONLY":"P / R / B"),last);
                    check(last.contains(" REC lost 0")==one.x,last);
                    one.a=one.x=false;
                    one.b=true;
                } else if (active==5) {
                    check(simulatedCamera.stops==1 && !simulatedCamera.isRunning(),"B failed");
                    one.b=false;
                } else if (active==6 && trial==Trial.STOP_CAMERA_FAILURE) {
                    check(last.contains("STOP_FAILED"),last);
                    one.a=true;
                } else {
                    check(simulatedCamera.starts==1 && simulatedCamera.stops==1,"reopen after error");
                    LifecycleFlags.stop(mode);
                }
                return;
            }
            if (trial==Trial.REHEARSAL) {
                check(last.contains("SIM ONLY") && bench.writes()==0,"diagnostic barrier "+last);
                if (active==1) { check(last.contains("BOTH_PRESS_A"),last); one.a=two.a=true; }
                if (active==2) one.a=two.a=false;
                if (active==3) { check(last.contains("CONTROL"),last); one.left_bumper=true; }
                if (active==4) { one.left_stick_y=-1; one.right_trigger=1; }
                if (active==5) { check(last.contains("+0.35 -0.35 | 35%"),last); two.b=true; }
                if (active==6) {
                    check(last.contains("CANCEL_BOTH") && last.contains("+0.00 +0.00"),last);
                    two.setGamepadId(Gamepad.ID_UNASSOCIATED);
                }
                if (active==7) {
                    check(last.contains("SIM STOP PAD_CHANGED"),last);
                    LifecycleFlags.stop(mode);
                }
                return;
            }
            if (trial==Trial.IDLE) {
                if (mode instanceof DuoCheck) check(last.contains("SIM STOP NO_INIT_LOCK"),last);
                if (name.equals("ColorCheck") || name.equals("TagCheck") || name.equals("BallCheck")
                        || name.equals("VisionCheck")) {
                    if (active==1) { one.a=true; return; }
                    String expected=name.equals("BallCheck")?"Missing limelight":name.equals("VisionCheck")?
                            "Check camera name":"Check limelight";
                    check(last.contains(expected),"missing camera "+last);
                }
                LifecycleFlags.stop(mode);
                return;
            }
            if (trial==Trial.LATE_INIT) {
                check(last.contains("DEADLINE_OR_GAP") && bench.writes()==0,"late INIT "+last);
                LifecycleFlags.stop(mode);
                return;
            }
            if (interrupted || mode.isStopRequested()) {
                reason=last;
                LifecycleFlags.stop(mode);
                return;
            }
            if (duo) {
                if (active==1) { check(last.contains("BOTH_PRESS_A"),last); one.a=two.a=true; }
                if (active==2) { one.a=two.a=false; }
                if (active==3) { check(last.contains("CONTROL"),last); one.right_bumper=true; }
                if (active==4) one.left_stick_y=-1;
            } else if (mode instanceof PracticeManual) {
                if (active==1) one.a=true;
                if (active==2) one.a=false;
                if (active==3) one.left_stick_y=-1;
            } else {
                if (active==1) one.right_bumper=true;
                if (active==2) one.left_stick_y=-1;
            }
        }
        void execute() throws Exception {
            meter.begin();
            mode.runOpMode();
            long elapsed=System.nanoTime()-startedAt;
            if (mode.isStarted()) meter.sample("ACTIVE");
            if (trial==Trial.PASSIVE_LIMIT) {
                check(diagnostic && init>0 && active>=500 && mode.isStarted() && !mode.isStopRequested(),
                        name+" incomplete diagnostics "+last);
                check(elapsed>=(MatchTimer.TELEOP_MS-1000)*1_000_000L
                        && elapsed<MatchTimer.TELEOP_MS*1_000_000L,"wrong diagnostic lifetime "+name+" "+elapsed);
                check(bench.writes()==0 && !Files.exists(folder),name+" wrote to a device or file");
                check(simulatedCamera.starts==0 && simulatedCamera.reads==0,name+" unrequested camera");
                bench.stopped();
                radio.simulateConnection(false);
                executions++;
                System.out.printf(Locale.US,"Endurance %s elapsed_ms=%.3f ds_updates=%d writes=0 camera_starts=0%n",
                        name,elapsed/1e6,active);
                return;
            }
            check(mode.isStopRequested() && init>0,name+" returned unexpectedly "+last);
            check(bench.wire(Role.GATE).writes.isEmpty(),name+" unsolicited servo");
            bench.stopped();
            if (trial==Trial.CANCEL_INIT || diagnostic || mode instanceof Driver || mode instanceof MatchAuto
                    || (duo && trial==Trial.IDLE)) check(bench.writes()==0,"passive writes "+name);
            boolean motion=!diagnostic && trial!=Trial.IDLE && trial!=Trial.CANCEL_INIT && trial!=Trial.LATE_INIT;
            if (trial==Trial.STICK_CENTER || trial==Trial.STICK_REVERSE) {
                check(interrupted && powered==changeAt.ordinal()+1 && zeroMask==15,"missing wheel cancellation "+name);
            } else if (trial==Trial.CADENCE) {
                check(powered==751 && stopAt>0 && zeroAt>=stopAt,"incomplete stop sample "+name);
                Arrays.sort(intervals,0,750);
                System.out.printf(Locale.US,"ActivePeriods %s n=750 p50_p95_p99_max_us=%.1f/%.1f/%.1f/%.1f stop_first_zero_us=%.1f%n",
                        name,intervals[374]*.001,intervals[712]*.001,intervals[742]*.001,intervals[749]*.001,(zeroAt-stopAt)*.001);
            } else check(powered==(motion?1:0),"expected one interrupted wheel write "+name+" "+last);
            if (trial==Trial.VETO) check(reason.contains("RELEASE_THEN_A") || reason.contains("CANCEL_BOTH"),reason);
            if (trial==Trial.FAIL_WRITE) check(reason.contains("WRITE_IllegalStateException"),reason);
            if (trial==Trial.ZERO_FAILED) check(reason.contains("ZERO_FAILED_FL"),reason);
            if (motion && (trial==Trial.LOST_PAD || trial==Trial.LOST_RADIO))
                check(reason.contains("STALE_OR_STOP"),"no interlock "+reason);
            boolean logged=trial!=Trial.CANCEL_INIT && (mode instanceof MatchAuto || mode instanceof Driver
                    || (duo && trial!=Trial.IDLE));
            if (trial==Trial.WHEELS) verifyWheelLog();
            else if (simulatedCamera!=null && trial!=Trial.VIEW) verifyCameraLog();
            else if (logged) verifyLog();
            else check(!Files.exists(folder),"unexpected recorder "+name);
            radio.simulateConnection(false);
            executions++;
        }
        private void verifyWheelLog() throws Exception {
            File[] files=folder.resolve("temirobot/wheels").toFile().listFiles();
            check(files!=null && files.length==1 && files[0].getName().matches("W[a-z0-9]+\\.csv"),"one wheel journal");
            List<String> lines=Files.readAllLines(files[0].toPath(),StandardCharsets.UTF_8);
            check(lines.size()==3 && lines.get(1).endsWith(",1000,1001,1002,1003,1000,1001,1002,1003")
                    && lines.get(2).contains(",END,1,"),"frozen on X, one saved row");
            check(bench.writes()==0,"no motor commands in wheel session");
        }
        private void verifyCameraLog() throws Exception {
            File[] files=folder.resolve("temirobot/vision").toFile().listFiles();
            check(files!=null && files.length==1 && files[0].getName().endsWith(".jsonl"),"one log only");
            List<String> lines=Files.readAllLines(files[0].toPath(),StandardCharsets.UTF_8);
            check(lines.size()>=4 && lines.get(0).contains(name.equals("TagCheck")?"APRILTAG":"COLORS"),"typed trace");
            String end=lines.get(lines.size()-1);
            check(end.contains("\"END\"") && end.contains("\"lost\":0") &&
                end.contains(trial==Trial.STOP_CAMERA_FAILURE?"STOP_FAILED":"\"OFF\""),end);
            check(lines.stream().anyMatch(line->line.contains(name.equals("TagCheck")?"clusters":"POLLEN")),"no targets");
        }
        private void verifyLog() throws Exception {
            long until=System.nanoTime()+3_000_000_000L;
            do {
                File[] files=folder.resolve("temirobot").toFile().listFiles();
                if (files!=null && files.length==1 && files[0].length()>0) {
                    String text=new String(Files.readAllBytes(files[0].toPath()),StandardCharsets.UTF_8);
                    if (text.contains(",CLOSED,") && text.endsWith("\n")) {
                        String[] rows=text.trim().split("\r?\n");
                        check(rows[0].equals(Recorder.HEADER+Diagnostics.COLUMNS),"header");
                        String[] terminal=rows[rows.length-1].split(",",-1);
                        check(terminal.length==54 && terminal[4].equals("CLOSED") && terminal[32].isEmpty()
                            && terminal[35].equals("off") && (trial==Trial.ZERO_FAILED?
                            Integer.parseInt(terminal[37])>0:terminal[37].equals("0")) && terminal[38].equals("0"),
                                "terminal "+Arrays.toString(terminal));
                        check(!terminal[39].isEmpty() && terminal[47].isEmpty(),"host process sample");
                        journals++;
                        return;
                    }
                }
                Thread.sleep(10);
            } while (System.nanoTime()<until);
            throw new AssertionError("missing log "+folder+" "+last);
        }
    }

    public static void main(String[] args) throws Exception {
        Path root=Paths.get(args[0]);
        if (args.length==2 && "--diagnostic-limits".equals(args[1])) {
            for (Class<? extends LinearOpMode> type:MENU) {
                TeleOp annotation=type.getAnnotation(TeleOp.class);
                if (annotation!=null && annotation.group().equals("Diagnostics"))
                    new Script(type,Trial.PASSIVE_LIMIT,root).execute();
            }
            check(executions==12,"incomplete diagnostic menu");
            System.out.println("Endurance diagnostics PASS modes="+executions+" no external STOP");
            return;
        }
        if (args.length==2 && "--meter".equals(args[1])) {
            for (int n=0;n<3;n++) {
                Path path=root.resolve("set"+n);
                new Script(PracticeDuo.class,Trial.MISSING_CAMERA,path).execute();
                new Script(DuoCheck.class,Trial.REHEARSAL,path).execute();
                new Script(ColorCheck.class,Trial.VIEW,path).execute();
                new Script(PracticeDrive.class,Trial.CADENCE,path).execute();
                new Script(PracticeDuo.class,Trial.CADENCE,path).execute();
            }
            System.out.println("LoopCost PASS trials="+executions+" real-time SDK host only");
            return;
        }
        int stickCases=0;
        for (Class<? extends LinearOpMode> mode:Arrays.asList(PracticeDrive.class,PracticeManual.class))
            for (Trial trial:new Trial[]{Trial.STICK_CENTER,Trial.STICK_REVERSE})
                for (Role r:Role.values()) if (r.wheel()) {
                    Script test=new Script(mode,trial,root);
                    test.changeAt=r;
                    test.execute();stickCases++;
                }
        System.out.println("Named stick changes PASS boundaries="+stickCases);
        for (Class<? extends LinearOpMode> mode:MENU) {
            for (Trial trial:new Trial[]{Trial.CANCEL_INIT,Trial.IDLE}) new Script(mode,trial,root).execute();
        }
        new Script(DuoCheck.class,Trial.REHEARSAL,root).execute();
        new Script(WheelCheck.class,Trial.WHEELS,root).execute();
        new Script(WheelCheck.class,Trial.WHEEL_LOST,root).execute();
        for (Trial trial:new Trial[]{Trial.VIEW,Trial.TRACE,Trial.STOP_CAMERA_FAILURE}) {
            new Script(ColorCheck.class,trial,root).execute();
            new Script(TagCheck.class,trial,root).execute();
        }
        for (Trial trial:new Trial[]{Trial.STOP_DURING_WRITE,Trial.LOST_RADIO,Trial.FAIL_WRITE,Trial.LATE_INIT}) {
            new Script(PracticeDrive.class,trial,root).execute();
            new Script(PracticeManual.class,trial,root).execute();
        }
        for (Trial trial:new Trial[]{Trial.STOP_DURING_WRITE,Trial.LOST_RADIO,Trial.LOST_PAD,Trial.VETO,Trial.FAIL_WRITE,
                                      Trial.MISSING_CAMERA,Trial.LATE_INIT,Trial.ZERO_FAILED})
            new Script(PracticeDuo.class,trial,root).execute();
        new Script(PracticeDrive.class,Trial.CADENCE,root).execute();
        new Script(PracticeDuo.class,Trial.CADENCE,root).execute();
        System.out.println("Lifecycle PASS modes="+MENU.size()+" runs="+executions+" logs="+journals+" checks="+checks);
    }
}

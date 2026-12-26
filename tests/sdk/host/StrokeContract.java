package tests.sdk;

import android.content.ContextWrapper;
import com.qualcomm.robotcore.eventloop.opmode.LifecycleFlags;
import com.qualcomm.robotcore.hardware.Gamepad;
import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.EnumSet;
import java.util.List;
import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.internal.network.NetworkConnectionHandler;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.opmode.LogicalDuo;
import tests.sdk.HubContract.Bench;
import tests.sdk.HubContract.Wire;
import static org.firstinspires.ftc.teamcode.config.Profile.*;

/** End to end, from SDK gamepads via RobotMode and Hub to simulated bus writes, then the CSV.
 * Time is logical. No physical motor inertia, radio latency, feedback or actual feeder is modeled.
 */
public final class StrokeContract {
    enum At { INTAKE, HOME, SPIN, BEFORE_OPEN, ON_OPEN, WHILE_OPEN, ON_RETURN, END }
    enum Loss { STOP, RADIO, GP1, GP2, SWAP, SYSTEM, CANCEL1, CANCEL2, RELEASE,
        STICK_GP1, STICK_GP2, TOUCH, WRITE, LATE, ZERO, NONE }
    private static int runs,assertions,gates,failures;
    private final Gamepad d=new Gamepad(),o=new Gamepad();
    private final LogicalDuo mode=new LogicalDuo(this::input);
    private final NetworkConnectionHandler radio=NetworkConnectionHandler.getInstance();
    private final EnumSet<Role> zeros=EnumSet.noneOf(Role.class);
    private final boolean mirror;
    private final At at;
    private final Loss loss;
    private final Bench bench;
    private final Path directory;
    private int init,homes,opens,zeroFailures,telemetry;
    private long tick=-1,firstOpen=-1;
    private boolean tripped,observedVeto;

    private void check(boolean ok,String message) {
        assertions++;
        if (!ok) throw new AssertionError(at+"/"+loss+" mirror="+mirror+" t="+tick+" "+message);
    }

    private StrokeContract(Path root,boolean mirror,At at,Loss loss) {
        this.mirror=mirror; this.at=at; this.loss=loss;
        directory=root.resolve((mirror?"Mirror":"Standard")+"-"+at+"-"+loss);
        radio.simulateConnection(true);
        d.setGamepadId(5); o.setGamepadId(7);
        bench=new Bench(true,new ContextWrapper(null) {
            @Override public File getExternalFilesDir(String type) { return directory.toFile(); }
        });
        for (Wire wire:bench.wires.values()) wire.onPower=()->power(wire);
        bench.wire(Role.GATE).onPosition=this::gate;
        mode.hardwareMap=bench; mode.gamepad1=d; mode.gamepad2=o;
        mode.telemetry=(Telemetry)Proxy.newProxyInstance(Telemetry.class.getClassLoader(),
            new Class<?>[]{Telemetry.class},(proxy,method,args)->{
                switch(method.getName()) {
                    case "setMsTransmissionInterval": case "addLine": return null;
                    case "addData":
                        if ("Recent".equals(args[0]) && "RELEASE_THEN_A".equals(args[1])) observedVeto=true;
                        return null;
                    case "update":
                        check(++telemetry<40,"non-terminating");
                        if (!mode.isStarted()) preset();
                        return true;
                    default: throw new AssertionError("telemetry "+method);
                }
            });
    }
    private void preset() {
        check(++init<=4 && bench.writes()==0,"write in INIT or missing lock");
        if (mirror && init<=2) { o.dpad_left=init==1; mode.clock+=200; return; }
        if (init==(mirror?3:1)) { d.x=true; mode.clock+=200; return; }
        d.x=false;
        LifecycleFlags.start(mode);
    }
    private void input(long ms) {
        check(ms<=1700 && ms%20==0,"nonlinear clock or missing stop");
        tick=ms;
        d.a=o.a=ms==20;
        o.dpad_right=ms==300 && at!=At.INTAKE;
        o.dpad_down=ms==340;
        if (at==At.INTAKE) {
            o.left_bumper=mirror && ms>=380;
            o.right_bumper=!mirror && ms>=380;
        } else {
            d.a|=ms==380 || ms==400 || ms>=440;
            o.dpad_up=ms==400;
            o.y=ms>=460;
            o.x=ms>=960; // new button edge after the lock, then held past normal closing
        }
        // A brief cancel or release between bus writes must not be undone by holding the command.
        d.b=o.b=false;
        d.right_stick_y=0;
        o.right_stick_button=o.touchpad=false;
        if (ms>=1660) LifecycleFlags.stop(mode);
    }
    private boolean soft() {
        return loss==Loss.CANCEL1 || loss==Loss.CANCEL2 || loss==Loss.RELEASE
                || loss==Loss.STICK_GP1 || loss==Loss.STICK_GP2 || loss==Loss.TOUCH;
    }
    private void trip(At here) {
        if (tripped || here!=at) return;
        tripped=true;
        switch(loss) {
            case STOP: LifecycleFlags.stop(mode); break;
            case RADIO: radio.simulateConnection(false); break;
            case GP1: d.setGamepadId(Gamepad.ID_UNASSOCIATED); break;
            case GP2: o.setGamepadId(Gamepad.ID_UNASSOCIATED); break;
            case SWAP: d.setGamepadId(7);o.setGamepadId(5);break;
            case SYSTEM: o.start=true;break;
            case CANCEL1: d.b=true;break;
            case CANCEL2: o.b=true;break;
            case RELEASE: d.a=o.left_bumper=o.right_bumper=false; break;
            case STICK_GP1: d.right_stick_y=-.9f;break;
            case STICK_GP2: o.right_stick_button=true;break;
            case TOUCH: o.touchpad=true;break;
            case WRITE: throw new IllegalStateException("mock bus write");
            case LATE: mode.clock+=100;break;
            case ZERO: radio.simulateConnection(false);break;
            default: throw new AssertionError(loss);
        }
    }
    private void power(Wire w) {
        if (w.command==0) {
            if (tripped) {
                zeros.add(w.role);
                if (loss==Loss.ZERO && w.role==Role.LEFT) {
                    zeroFailures++;
                    // Emulate a device that never received the stop even though the other six did.
                    w.command=MANUAL_LEFT;
                    throw new IllegalStateException("mock retained power");
                }
            }
            return;
        }
        check(!tripped && !mode.isStopRequested() && mode.isStarted(),"power after interruption "+w.role);
        if (w.role==Role.INTAKE) {
            check(at==At.INTAKE && tick==380 && w.command==MANUAL_IN,"wrong intake");
            trip(At.INTAKE);
            return;
        }
        check(w.role.roller() && tick>=460 && homes>=1 && d.a && o.y,"unexpected motor "+w.role);
        check(w.command==(w.role==Role.LEFT?MANUAL_LEFT:MANUAL_RIGHT),"roller power");
        if (tick==460 && w.role==Role.LEFT) trip(At.SPIN);
        if (tick==960 && w.role==Role.RIGHT) trip(At.BEFORE_OPEN);
        if (tick==980 && w.role==Role.LEFT) trip(At.WHILE_OPEN);
    }
    private void gate() {
        double request=bench.wire(Role.GATE).position;
        gates++;
        check(!mode.isStopRequested() && mode.isStarted(),"gate on STOP");
        if (request==MANUAL_OPEN) {
            check(!tripped && homes==1 && ++opens==1 && tick==960 && o.x && o.y && d.a,"unexpected open");
            check(bench.wire(Role.LEFT).command==MANUAL_LEFT && bench.wire(Role.RIGHT).command==MANUAL_RIGHT,
                "opening before both simulated roller writes");
            firstOpen=tick;
            trip(At.ON_OPEN);
        } else {
            check(request==MANUAL_HOME,"unrecognised position");
            if (++homes==1) {
                check(!tripped && tick==400 && o.dpad_up && d.a,"unsolicited home");
                trip(At.HOME);
            } else {
                check(homes==2 && opens==1 && (!tripped || soft()),"extra position after fault");
                if (tripped) {
                    check(zeros.size()==7,"return before stopping motor requests");
                } else {
                    check(tick-firstOpen==460,"wrong release timing");
                    trip(At.ON_RETURN);
                }
            }
        }
    }
    private List<String> log() throws Exception {
        long until=System.nanoTime()+3_000_000_000L;
        do {
            File[] files=directory.resolve("temirobot").toFile().listFiles();
            if (files!=null && files.length==1) {
                List<String> lines=Files.readAllLines(files[0].toPath(),StandardCharsets.UTF_8);
                if (!lines.isEmpty() && lines.get(lines.size()-1).contains(",CLOSED,")) return lines;
            }
            Thread.sleep(2);
        } while (System.nanoTime()<until);
        throw new AssertionError("missing final event "+directory);
    }
    private void run() throws Exception {
        mode.runOpMode();
        radio.simulateConnection(false);
        check(mode.releases==1 && mode.isStopRequested(),"cleanup");
        check((loss==Loss.NONE)!=tripped,"injection did not occur");
        if (tripped) check(zeros.size()==7,"missing independent zero attempts "+zeros);
        for (Wire w:bench.wires.values()) if (w.role.motor()) {
            if (loss==Loss.ZERO && w.role==Role.LEFT) {
                check(w.command==MANUAL_LEFT && zeroFailures>=1,"missing failed zero");
                failures++;
            } else check(w.command==0,"retained request "+w.role);
        }
        check(bench.wire(Role.SPINNER).writes.isEmpty(),"spinner");
        int expectedOpen=at==At.WHILE_OPEN || at==At.ON_OPEN || at==At.ON_RETURN || at==At.END?1:0;
        int expectedHomes=at==At.INTAKE ? 0 :
                (at==At.ON_RETURN || at==At.END || (soft() && expectedOpen==1) ? 2:1);
        check(opens==expectedOpen && homes==expectedHomes,"moves "+opens+"/"+homes);
        List<String> lines=log();
        String[] end=lines.get(lines.size()-1).split(",",-1);
        check(end.length==54 && end[4].equals("CLOSED") && end[32].isEmpty() &&
            end[35].equals("off") && end[36].equals("0") &&
            Integer.parseInt(end[37])==zeroFailures && end[38].equals("0"),"terminal metadata");
        check(end[8].isEmpty() && end[9].isEmpty(),"unmeasured passage");
        for (int j:new int[]{27,28,29,30,31,33,34}) check(Double.parseDouble(end[j])==0,"terminal demand");
        if (loss==Loss.ZERO) check(end[5].equals("ZERO_FAILED_LEFT"),"failure not reported");
        if (loss==Loss.WRITE) check(end[5].equals("WRITE_IllegalStateException"),"missing write error");
        if (soft()) {
            check(lines.stream().anyMatch(l->l.contains(",RELEASE_THEN_A,")),"live veto missing from record");
            check(observedVeto,"live veto not shown");
        } else if (tripped && loss!=Loss.STOP) {
            check(lines.stream().anyMatch(l->l.contains(",HALT_")),"missing halt");
        }
        if (at==At.END) {
            check(Integer.parseInt(end[16])==1 && end[17].equals("CHECK_AFTER_GATE"),"manual proof");
            check(lines.stream().filter(l->l.contains(",GATE_COMMAND,")).count()>=1,"missing stroke");
        }
        runs++;
    }
    public static void main(String[] argv) throws Exception {
        Path root=Paths.get(argv[0]);
        for (boolean mirror:new boolean[]{false,true}) {
            for (At at:At.values()) {
                if (at==At.END) {
                    new StrokeContract(root,mirror,at,Loss.NONE).run();
                    continue;
                }
                for (Loss loss:Loss.values()) {
                    if (loss==Loss.NONE || (loss==Loss.ZERO && at!=At.ON_OPEN)) continue;
                    new StrokeContract(root,mirror,at,loss).run();
                }
            }
        }
        System.out.println("SDK Stroke PASS trials="+runs+" checks="+assertions+" servo writes="+gates+
                " modeled stuck motors="+failures+" 20 ms logical ticks");
    }
}

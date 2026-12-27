package tests.sdk;

import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.eventloop.opmode.LifecycleFlags;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.Gamepad;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;
import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.internal.network.NetworkConnectionHandler;
import org.firstinspires.ftc.teamcode.opmode.Driver;
import org.firstinspires.ftc.teamcode.opmode.MatchAuto;
import org.firstinspires.ftc.teamcode.opmode.PracticeDrive;
import org.firstinspires.ftc.teamcode.opmode.PracticeDuo;
import org.firstinspires.ftc.teamcode.opmode.PracticeManual;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import tests.sdk.HubContract.Bench;
import tests.sdk.HubContract.Wire;

/** Real monotonic time, SDK 12 OpModes. No external STOP. All devices and the DS are test doubles. */
public final class Endurance implements InvocationHandler {
    private final Gamepad driver=new Gamepad(),operator=new Gamepad();
    private final Bench bench;
    private final Limelight3A camera=new Limelight3A(false,false);
    private final StringBuilder screen=new StringBuilder();
    private final LoopMeter meter;
    private final boolean duo,manual,auto,passive;
    private final LinearOpMode mode;
    private int init,active,errorsShown,recovered;
    private final int[] writes=new int[7],powered=new int[4];
    private long startNs,earliestStart,lastMotion,firstZero,allZero;
    private int stoppedMask;
    private long full;
    private boolean ready;
    private static final int[] FAULT_MS={15000,50000,90000};

    private Endurance(LinearOpMode mode,Path root) {
        this.mode=mode;
        duo=mode instanceof PracticeDuo;
        manual=mode instanceof PracticeManual;
        auto=mode instanceof MatchAuto;
        passive=auto || mode instanceof Driver;
        String name=mode.getClass().getSimpleName();
        meter=new LoopMeter(name+"/ENDURANCE");
        bench=new Bench(true,new LifecycleContract.Storage(root.resolve(name).toFile()));
        bench.devices.put("limelight",camera);
        for (Wire w:bench.wires.values()) {
            w.onPower=()->power(w);
            w.onPosition=()->{throw new AssertionError("gate");};
            w.onVelocity=()->{throw new AssertionError("roller");};
        }
        mode.hardwareMap=bench;
        driver.setGamepadId(1); operator.setGamepadId(2);
        mode.gamepad1=driver; mode.gamepad2=operator;
        mode.telemetry=(Telemetry)Proxy.newProxyInstance(Telemetry.class.getClassLoader(),
                new Class<?>[]{Telemetry.class},this);
    }

    private static void require(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }

    private void power(Wire w) {
        require(!passive && startNs>0 && mode.isStarted() && !mode.isStopRequested(),"outside TeleOp");
        int i=w.role.ordinal();
        require(i<(duo || manual?writes.length:4),"wrong motor");
        ++writes[i];
        // Keep the mock's history bounded. The seven independent write counters never reset.
        if (w.writes.size()>=128) w.writes.clear();
        long now=System.nanoTime()-startNs;
        if (w.command==0) {
            if (w.role.wheel() && lastMotion!=0) {
                if (firstZero==0) firstZero=now;
                stoppedMask|=1<<i;
                if (stoppedMask==15 && allZero==0) allZero=now;
            }
            return;
        }
        require(ready && firstZero==0 && w.role.wheel(),"camera drove or motion resumed");
        require(driver.right_bumper!=manual && driver.left_stick_y==-1 && Math.abs(w.command)<=1,"input");
        require((i%2==0?w.command:-w.command)>0,"wheel sign");
        require(now<MatchTimer.TELEOP_MS*1_000_000L,"late wheel");
        lastMotion=now;
        powered[i]++;
        if (Math.abs(w.command)==1) full++;
    }

    private void before(String text) {
        require(bench.writes()==0 && ++init<=100,"INIT");
        if (duo) {
            driver.dpad_right=init==1;
            driver.x=init==3;
            if (init<=3) {
                require(camera.starts==0,"unrequested camera");
                return;
            }
            require(text.contains("LOCKED") && camera.starts==1,text);
            if (System.nanoTime()<earliestStart) return;
        } else if (auto) require(text.contains("HOLD"),text);
        else if (passive) require(text.contains("DRIVE_PROFILE"),text);
        else require(text.contains("BY NAME"),text);
        startNs=System.nanoTime();
        LifecycleFlags.start(mode);
        meter.begin();
    }

    private void during(String text) {
        long ms=(System.nanoTime()-startNs)/1_000_000;
        ++active;
        if (passive) {
            require(text.contains(auto?"HOLD":"DRIVE_PROFILE") && bench.writes()==0,text);
            // A blocked match profile must remain passive with a live stick too.
            if (!auto && active==2) driver.left_stick_y=-1;
            return;
        }
        if (manual) {
            if (active==1) driver.a=true;
            if (active==2) driver.a=false;
            if (active==3) { driver.left_stick_y=-1; ready=true; }
            return;
        }
        if (!duo) {
            if (active==1) driver.right_bumper=true;
            if (active==2) { driver.left_stick_y=-1; ready=true; }
            return;
        }
        if (active==1) {
            require(text.contains("BOTH_PRESS_A"),text);
            driver.a=operator.a=true;
        } else if (active==2) driver.a=operator.a=false;
        else if (active==3) { require(text.contains("CONTROL"),text); driver.right_bumper=true; }
        else if (active==4) { driver.left_stick_y=-1; ready=true; }
        camera.offline=camera.frozen=camera.wrongSlot=false;
        for (int i=0;i<FAULT_MS.length;i++) {
            long offset=ms-FAULT_MS[i];
            if (offset>=0 && offset<3000) {
                camera.offline=i==0; camera.frozen=i==1; camera.wrongSlot=i==2;
                if (offset>=900) {
                    require(text.contains(i==0?"Camera USB":i==1?"Camera STALE":"Camera SLOT")
                            && !text.contains("Preview") && !text.contains("Seen P/R/B"),text);
                    errorsShown|=1<<i;
                }
            }
            if (offset>=4000 && offset<5500 && text.contains("Preview POLLEN")) recovered|=1<<i;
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
                if (args!=null && args.length>0) screen.append(args[0]).append('\n');
                return null;
            case "update":
                String last=screen.toString();
                screen.setLength(0);
                if (mode.isStarted()) during(last); else before(last);
                return true;
            default: throw new AssertionError("unexpected telemetry "+method);
        }
    }

    private long run(long after) throws InterruptedException {
        earliestStart=after;
        mode.runOpMode();
        long end=System.nanoTime();
        meter.sample("ACTIVE");
        long elapsed=end-startNs;
        long period=auto?MatchTimer.AUTO_MS:MatchTimer.TELEOP_MS;
        require(active>0 && startNs>=earliestStart && !mode.isStopRequested(),"unexpected external STOP");
        bench.stopped();
        System.out.printf(Locale.US,"Endurance %s elapsed_ms=%.3f ds_updates=%d writes=%s active=%s full=%d last_power_ms=%.3f first_zero_ms=%.3f all_wheels_zero_ms=%.3f%n",
                mode.getClass().getSimpleName(),elapsed/1e6,active,Arrays.toString(writes),Arrays.toString(powered),
                full,lastMotion/1e6,firstZero/1e6,allZero/1e6);
        // Check the SDK return separately from zero writes. No rounding grace after the deadline.
        require(elapsed/1e6>=period-500 && elapsed/1e6<period,"unexpected elapsed time");
        if (duo) require(camera.starts==1 && camera.stops==1 && errorsShown==7 && recovered==7,"camera recovery");
        else require(camera.starts==0,"unrequested camera");
        if (!passive) {
            require(lastMotion/1e6>119300 && firstZero>=lastMotion && allZero>=firstZero
                    && allZero/1e6<120000 && stoppedMask==15,"cutoff");
            require(full>0,"top command missing");
            for (int n:powered) require(n>0,"unpowered wheel");
            for (int i=0;i<(duo || manual?writes.length:4);i++) require(writes[i]>0,"no zero verification");
        } else require(bench.writes()==0,"blocked mode wrote");
        return end;
    }

    public static void main(String[] args) throws InterruptedException {
        Path root=Paths.get(args[0]);
        NetworkConnectionHandler radio=NetworkConnectionHandler.getInstance();
        radio.simulateConnection(true);
        try {
            if (args.length==2 && args[1].equals("--profiles")) {
                new Endurance(new PracticeDrive(),root).run(0);
                new Endurance(new PracticeManual(),root).run(0);
                new Endurance(new Driver(),root).run(0);
                System.out.println("Endurance PASS two named profiles + unverified Driver, no external STOP");
                return;
            }
            require(args.length==1,"unknown trial");
            Endurance auto=new Endurance(new MatchAuto(),root);
            long end=auto.run(0);
            Endurance tele=new Endurance(new PracticeDuo(),root);
            long autoDeadline=auto.startNs+MatchTimer.AUTO_MS*1_000_000L;
            tele.run(autoDeadline+MatchTimer.TRANSITION_MS*1_000_000L);
            require(tele.startNs-end>=MatchTimer.TRANSITION_MS*1_000_000L,"short transition");
            System.out.printf(Locale.US,"Endurance PASS two START signals after_auto_boundary_ms=%.3f fault_windows=3 no external STOP%n",
                    (tele.startNs-autoDeadline)/1e6);
        } finally { radio.simulateConnection(false); }
    }
}

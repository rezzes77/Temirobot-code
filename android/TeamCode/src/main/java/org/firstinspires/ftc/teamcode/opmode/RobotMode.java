package org.firstinspires.ftc.teamcode.opmode;

import java.io.File;
import java.util.Locale;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import org.firstinspires.ftc.robotcore.internal.network.NetworkConnectionHandler;
import org.firstinspires.ftc.teamcode.camera.FtcCamera;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.Drive;
import org.firstinspires.ftc.teamcode.hardware.Hub;
import org.firstinspires.ftc.teamcode.hardware.Pads;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

abstract class RobotMode extends LinearOpMode implements Session.Source, OutputGuard.Check {
    private final Mode mode;
    private final DuoPanel duo;
    private final Pads.Reader primary=new Pads.Reader(), secondary=new Pads.Reader();
    private final Inputs.Pad menuPad=new Inputs.Pad(), menuSecond=new Inputs.Pad();
    private Hub hub;
    private FtcCamera camera;
    private Controller control;
    private OutputGuard guard;
    private Session session;
    private Recorder log;
    private final Preview preview=new Preview();
    private final Timing timing=new Timing();
    private final Diagnostics stats=new Diagnostics(timing);
    private String run, cameraInfo="OFF", event="";
    private final DriverSignal indicator=new DriverSignal();
    private Plan choice=Plan.HOLD;
    private int selection;
    private boolean locked, released;
    private long lastTelemetry=-1, hardEnd, start;
    private int page;

    RobotMode(Mode mode) { this.mode=mode; duo=mode==Mode.DUO ? new DuoPanel() : null; }
    @Override public long nowMs() { return System.nanoTime()/1000000L; }
    private boolean link() { return NetworkConnectionHandler.getInstance().isPeerConnected(); }
    @Override public boolean allowed() {
        if (duo!=null && (!duo.setup.owners(gamepad1.getGamepadId(),gamepad2.getGamepadId())
                || gamepad2.start || gamepad2.back || gamepad2.ps || gamepad2.guide
                || gamepad2.share || gamepad2.options)) return false;
        return isStarted() && !isStopRequested() && link() && nowMs()<hardEnd-hub.p.stopMarginMs
            && (mode==Mode.AUTO || (gamepad1.getGamepadId()>=0 && gamepad1.getGamepadId()==control.driverId()
                && !gamepad1.start && !gamepad1.back && !gamepad1.guide && !gamepad1.ps
                && !gamepad1.options && !gamepad1.share));
    }

    @Override public boolean permits(Command c) {
        if (mode==Mode.MANUAL) return Pads.permitManual(gamepad1,c,hub.p.deadband);
        if (mode==Mode.NAMED) return c.quiet() || Pads.permitDrive(gamepad1);
        return mode!=Mode.TELEOP || Pads.permitMatch(gamepad1,c,hub.p.deadband);
    }
    @Override public boolean sameStick() {
        Inputs sample=session==null ? null : session.latest;
        return sample!=null && Drive.sameStick(sample.driver.strafe,sample.driver.forward,
                -gamepad1.left_stick_x,-gamepad1.left_stick_y,hub.p.deadband);
    }
    @Override public boolean permitsDuo(Command c) {
        return duo!=null && duo.permits(gamepad1,gamepad2,control.crew(),c);
    }
    @Override public boolean held(Role role) {
        return role==hub.p.benchRole && gamepad1.right_bumper && gamepad1.right_trigger>=.8
            && !gamepad1.b && !gamepad1.circle && !gamepad1.dpad_left && !gamepad1.dpad_right
            && !gamepad1.dpad_up && !gamepad1.dpad_down && !gamepad1.guide && !gamepad1.ps;
    }
    @Override public final void runOpMode() {
        try {
            // SDK 12 resets getRuntime() at INIT. Anchor before the last confirmed INIT
            // check so a slow camera/telemetry call overlapping START cannot buy time.
            start=nowMs();
            hub=new Hub(hardwareMap,mode);
            telemetry.setMsTransmissionInterval(150);
            openSensors();
            for (;;) {
                long beforeCheck=nowMs();
                if (!opModeInInit()) break;
                start=beforeCheck;
                initScreen();
                if (!isStarted()) IdleBudget.passive(this);
            }
            if (isStopRequested() || !isStarted()) return;
            hardEnd=start+Controller.periodMs(mode);
            // Leave half the output stop reserve for SDK return. No late display-only
            // wait until the exact match boundary. This never extends a command lease.
            long displayEnd=hardEnd-hub.p.stopMarginMs/2;
            if (mode==Mode.INSPECT) {
                while (opModeIsActive() && nowMs()<displayEnd) { initScreen(); IdleBudget.passive(this); }
                return;
            }
            if (!locked) choice=Plan.HOLD;
            if (duo!=null && duo.stopFailed()) {
                telemetry.addData("STOP","Camera STOP_FAILED. Check with mentor."); telemetry.update();
                return;
            }
            if (duo!=null && !duo.setup.owners(gamepad1.getGamepadId(),gamepad2.getGamepadId())) {
                telemetry.addData("STOP","Duo requires both pads and GP1 X lock at INIT"); telemetry.update();
                return;
            }
            control=duo==null ? new Controller(mode,hub.ports,choice,start)
                    : new Controller(mode,hub.ports,choice,start,duo.setup.keys());
            boolean passive=mode==Mode.DRY || !control.blocked().isEmpty();
            guard=new OutputGuard(hub.ports,hub,this,passive,mode==Mode.PORT ? hub.p.benchRole : null,control.driveOnly());
            session=new Session(this,control,guard);
            run="T"+Long.toString(System.currentTimeMillis(),36);
            if (duo!=null) duo.markStart();
            if (mode==Mode.AUTO || mode==Mode.TELEOP || duo!=null) {
                try {
                    File folder=hardwareMap.appContext.getExternalFilesDir(null);
                    if (folder!=null) log=Recorder.start(new File(folder,"temirobot"),run,stats);
                } catch (RuntimeException e) { log=null; }
            }
            while (opModeIsActive()) {
                long now=nowMs();
                if (now>=hardEnd) break;
                if (now==lastTick) { IdleBudget.duplicate(this,lastTick); continue; }
                lastTick=now;
                timing.tick(now,hub.p.maxTickMs);
                long began=log==null && duo==null?0:System.nanoTime();
                Command c=session.tick(now);
                if (log!=null || duo!=null) {
                    stats.complete(System.nanoTime()-began);
                    if (stats.due(now)) sample(nowMs());
                }
                Inputs in=session.latest;
                if (duo!=null) duo.remember(now,c);
                if (mode==Mode.DRY) preview.accept(c);
                if (c.afterFeed && camera!=null) camera.afterFeed();
                if (in!=null && log!=null)
                    log.record(run,hub.p.version,duo==null ? mode.name() : "TELEOP",
                            now-start,timing.interval(),in,c,control.lastStatus(),guard.reason);
                if (in!=null) event=indicator.update(now,c,control.lastStatus(),in.driver.y);
                if (in!=null && (c.halt || due(now))) show(now,in,c);
                if (in==null && c.halt) { telemetry.addData("STOP",c.reason); telemetry.update(); }
                if (c.halt) {
                    session.close();
                    finishLog();
                    while (opModeIsActive() && nowMs()<displayEnd) {
                        if (due(nowMs())) {
                            telemetry.addData("STOP",c.reason);
                            if (!c.cutDetail.isEmpty()) telemetry.addData("Interlock",c.cutDetail);
                            telemetry.addData("Run",run+" failed zero writes "+guard.zeroFailures);
                            if (duo!=null && duo.stopFailed()) telemetry.addData("Camera","STOP_FAILED");
                            if (hub.p.manualByName) telemetry.addLine("Gate position unknown. Check with mentor.");
                            if ((mode==Mode.AUTO || mode==Mode.TELEOP) && hub.p.mechanisms.exitSensor)
                                telemetry.addData("Confirmed exits",control.lastStatus().released);
                            if (mode==Mode.AUTO) telemetry.addData("Route",c.state+" / check position");
                            if (mode==Mode.PORT) telemetry.addData("Port",hub.portReading());
                            telemetry.addLine(timing.summary());
                            telemetry.update();
                        }
                        IdleBudget.passive(this);
                    }
                    break;
                }
                idle();
            }
        } catch (RuntimeException e) {
            if (guard!=null) guard.stop("EXCEPTION");
            telemetry.addData("STOP",e.getClass().getSimpleName()); telemetry.update();
            throw e;
        } finally {
            try {
                if (session!=null) session.close();
                else {
                    if (guard!=null) guard.stop("FINALLY");
                    release();
                }
            } finally { finishLog(); }
        }
    }
    private void sample(long now) {
        long cpu=-1;
        try { cpu=android.os.Process.getElapsedCpuTime(); }
        catch (RuntimeException unavailable) { /* CPU metrics never grant or revoke output permission. */ }
        Runtime rt=Runtime.getRuntime();
        stats.sample(now,cpu,rt.totalMemory(),rt.freeMemory(),rt.maxMemory());
    }
    private void finishLog() {
        if (log==null) return;
        long now=nowMs();
        sample(now);
        log.finish(run,hub.p.version,duo==null ? mode.name() : "TELEOP",now-start,
                control.lastStatus(),guard.reason,guard.zeroFailures);
        log=null;
    }
    private long lastTick=-1;
    private boolean due(long now) {
        if (lastTelemetry>=0 && now-lastTelemetry<175) return false;
        lastTelemetry=now; return true;
    }
    private void openSensors() {
        if (mode==Mode.INSPECT || mode==Mode.PORT || hub.p.wheelsByName) return;
        hub.initializeImu();
        if (mode!=Mode.AUTO) openCamera();
    }
    private void openCamera() {
        if (hub.p.cameraEnabled && hub.webcam()!=null) {
            try {
                camera=mode==Mode.DRY && hub.p.camera.labOk()
                        ? FtcCamera.lab(hub.webcam(),hub.p.camera)
                        : new FtcCamera(hub.webcam(),hub.p.camera,hub.p.alliance.name());
                cameraInfo="INIT";
            } catch (RuntimeException noCamera) { cameraInfo="UNAVAILABLE"; }
        }
    }
    private void initScreen() {
        Inputs.Pad g=menuPad;
        primary.read(gamepad1,g);
        if (duo!=null) {
            secondary.read(gamepad2,menuSecond);
            long now=nowMs();
            duo.choose(hub,g,menuSecond,now);
            if (due(now)) { duo.initScreen(telemetry,hub); telemetry.update(); }
            return;
        }
        if (!g.left && !g.right && !g.x && !g.b) released=true;
        else if (released && g.valid()) {
            released=false;
            int change=(g.right?1:0)-(g.left?1:0);
            if (mode==Mode.INSPECT) page=(page+change+4)%4;
            if (mode==Mode.AUTO && !locked) {
                selection=(selection+change+4)%4;
                choice=Plan.values()[selection];
                if (g.x && change==0) locked=true;
            }
            if (g.b) { locked=false; choice=Plan.HOLD; selection=0; }
        }
        if (mode==Mode.AUTO) {
            boolean required=locked && (choice==Plan.PRELOAD_PARK || choice==Plan.CYCLE_PARK);
            if (required && cameraInfo.equals("OFF")) openCamera();
            if (!required && !cameraInfo.equals("OFF")) { release(); cameraInfo="OFF"; }
        }
        long now=nowMs();
        if (!due(now)) return;
        Profile p=hub.p;
        telemetry.addData("INIT",mode+" "+p.alliance+" "+p.version);
        if (mode==Mode.MANUAL) {
            String base=hub.ports.driveBlock();
            telemetry.addData(driveLimits(p),base.isEmpty() ? "BY NAME" : base);
            telemetry.addData("Intake",hub.ports.intake() ? "intake" : hub.ports.intakeReason());
            telemetry.addData("Shot",hub.ports.feed() ? "shooterLeft / shooterRight / servo" : hub.ports.feedReason());
            telemetry.addLine("START > release all > A arms drive and intake");
            if (hub.ports.feed()) telemetry.addLine("Mentor only: release all > UP closes gate");
            telemetry.addLine("Confirm clear area. First test WITHOUT ball.");
            telemetry.update();
            return;
        }
        if (mode==Mode.NAMED) {
            String block=hub.ports.driveBlock();
            telemetry.addData("Wheels only",block.isEmpty() ? "4 FOUND BY NAME" : block);
            telemetry.addLine("FL frontLeft   FR AmirRight / frontRight");
            telemetry.addLine("BL backLeft    BR backRight");
            telemetry.addLine("START > release all > hold RB/R1 > left stick");
            telemetry.addLine(driveLimits(p));
            telemetry.addLine("First check with wheels lifted.");
            telemetry.update();
            return;
        }
        telemetry.addData("Base",hub.ports.driveBlock().isEmpty() ? "CHECKED" : hub.ports.driveBlock());
        if (mode==Mode.INSPECT) {
            telemetry.addData("READ ONLY","D-pad L/R "+(page+1)+"/4");
            for (Role r : Role.values()) if (r.ordinal()/4==page) telemetry.addData(r.name(),hub.describe(r));
        } else if (mode==Mode.AUTO) {
            Lane l=p.lane();
            telemetry.addData("L/R  X lock  B clear",choice+" "+(locked?"LOCK":"HOLD until X"));
            telemetry.addData("Start / partner",l.start+" / "+l.partner);
            telemetry.addData("In / tiles / outside",l.onboard+" / "+l.tiles+" / "+l.outsideControlled);
            telemetry.addData("Route",Route.block(p,hub.ports,choice));
            telemetry.addData("IMU / distance",hub.navigationStatus());
            telemetry.addData("Timer","Driver Station 30 s");
        } else if (mode==Mode.PORT) {
            telemetry.addData("ONLY",p.benchRole+" "+hub.portReading());
            telemetry.addData("Pulse","neutral first, then RB + RT");
        } else {
            telemetry.addData("Intake",hub.ports.intake()?"OK":hub.ports.intakeReason());
            telemetry.addData("Rollers",hub.ports.rollers()?"OK":hub.ports.rollerReason());
            telemetry.addData("Gate",hub.ports.feed()?"OK":hub.ports.feedReason());
            telemetry.addData("Start","Release controls. B cancel, STOP ends");
        }
        telemetry.addData("Camera",(camera==null ? cameraInfo : camera.state())+" "+hub.ports.block(Role.CAMERA));
        telemetry.update();
    }
    @Override public Inputs read(long now) {
        Inputs i=new Inputs(); i.stop=isStopRequested(); i.link=link();
        if (i.stop || !i.link) return i;
        if (mode!=Mode.AUTO) {
            primary.read(gamepad1,i.driver); secondary.read(gamepad2,i.observer);
        }
        if (duo!=null) {
            if (!duo.setup.owners(i.driver.id,i.observer.id)) { i.assignedPadLost=true; return i; }
            duo.read(i,now,stats);
            i.stop=isStopRequested();
            return i;
        }
        boolean pollen=mode==Mode.AUTO ? control.pollenMode() : i.driver.right;
        if (camera!=null && !control.driveOnly()) camera.snapshot(pollen);
        if (control.blocked().isEmpty()) hub.read(now,i,control.driveOnly());
        if (camera!=null && !control.driveOnly()) {
            i.cameraAvailable=true;
            i.vision=camera.poll(now,i.yawRate,pollen);
        }
        i.stop=isStopRequested();
        return i;
    }
    private static String driveLimits(Profile p) {
        return "Drive max "+Math.round(100*p.driveLimit)+"% | LT "+Math.round(100*p.driveLimit*p.precision)+"%";
    }
    private static String speed(double d) { return Double.isFinite(d) ? Long.toString(Math.round(d)) : "?"; }
    private void show(long now,Inputs in, Command c) {
        if (!c.cutDetail.isEmpty()) telemetry.addData("Interlock",c.cutDetail);
        telemetry.addData("Time left / cutoff (s)","%.1f / %.1f",
                Math.max(0,hardEnd-now)*.001,Math.max(0,hardEnd-hub.p.stopMarginMs-now)*.001);
        if (duo!=null) {
            duo.show(telemetry,control,in,c,now);
            telemetry.addLine(stats.summary());
            telemetry.addData("Log",log==null || log.failed() ? "OFF" : run+" lost "+log.dropped);
            telemetry.update();
            return;
        }
        if (mode==Mode.MANUAL) {
            telemetry.addData(driveLimits(hub.p),c.halt ? "STOP "+c.reason : c.reason);
            telemetry.addLine("A arm / B cancel | left stick | RB in / LB out");
            if (hub.ports.feed() && !c.halt) {
                if (!control.manualGateEnabled()) telemetry.addLine("Shot LOCKED. Mentor only: release all > UP closes gate.");
                else {
                    telemetry.addLine("Hold Y. Check one ball, aim and speed. RPM unknown.");
                    telemetry.addLine("X once after mentor OK. Release Y to reset.");
                }
            }
            telemetry.addData("Cmd L/R | in","%+.2f %+.2f | %+.2f",c.wheels[0],c.wheels[1],c.mech.intake);
            telemetry.addData("Rollers | gate cmd","%+.2f %+.2f | %s",c.demand(Role.LEFT),c.demand(Role.RIGHT),
                    c.mech.gate==null ? "--" : c.mech.gate.toString());
            telemetry.addData("Intake / shot","%s / %s",hub.ports.intake() ? "OK" : hub.ports.intakeReason(),
                    hub.ports.feed() ? c.manual.toString() : hub.ports.feedReason());
            telemetry.update();
            return;
        }
        if (mode==Mode.NAMED) {
            telemetry.addData(driveLimits(hub.p),c.halt?"STOP "+c.reason:c.reason);
            telemetry.addLine("GP1: center stick, hold RB/R1, then move");
            telemetry.addLine("Release RB to stop. B cancels. LT slow.");
            telemetry.addData("Left / Right","%+.2f / %+.2f",c.wheels[0],c.wheels[1]);
            telemetry.update();
            return;
        }
        Mechanisms.Output m=control.lastStatus();
        String age=in.vision.timeMs>0 ? (now-in.vision.timeMs)+"ms" : "--";
        telemetry.addData(mode+" "+hub.p.alliance,c.state+" "+(c.halt?"STOP ":"")+c.reason);
        if (mode!=Mode.DRY) {
            telemetry.addData("FL FR BL BR cmd","%+.2f %+.2f %+.2f %+.2f",c.wheels[0],c.wheels[1],c.wheels[2],c.wheels[3]);
            telemetry.addData("Intake / gate cmd","%+.2f / %s",c.mech.intake,
                    c.mech.gate==null ? "--" : c.mech.gate.toString());
            telemetry.addData("Target L/R tps","%.0f / %.0f",c.mech.leftTps,c.mech.rightTps);
            telemetry.addData("Vision", (camera==null ? cameraInfo : camera.state())+" CELL "+in.vision.cellId+" track "+in.vision.trackId);
        }
        telemetry.addData("POLLEN",m.low+".."+m.high+" "+m.source+" / out "+m.released);
        telemetry.addData("L/R tps",speed(in.sensors.leftTps)+(m.leftOk?"+":"-")+" / "+speed(in.sensors.rightTps)
                +(m.rightOk?"+":"-")+" "+(c.halt?"STOP":m.ready?"READY":m.state)+" | "+in.vision.status+" "+age);
        if (!event.isEmpty()) telemetry.addData("Last",event);
        if (Double.isFinite(in.vision.bearingDeg))
            telemetry.addData("Left+ / cm","%+.1f / %.1f",in.vision.bearingDeg,in.vision.rangeCm);
        if (mode==Mode.PORT) telemetry.addData("Port",hub.portReading());
        if (mode==Mode.AUTO) telemetry.addData("x cm / valid","%.1f / %b",in.xCm,in.positionValid);
        if (mode==Mode.DRY) {
            telemetry.addData("ENTRY BALL EXIT HOME","%s %s %s %s",in.sensors.entry,in.sensors.atGate,in.sensors.exit,in.sensors.home);
            telemetry.addData("Yaw / rate / V","%.1f / %.1f / %.1f",in.headingDeg,in.yawRate,in.voltage);
            telemetry.addData("CELL / track","%d / %d",in.vision.cellId,in.vision.trackId);
            double[] w=preview.last().wheels;
            telemetry.addData("SIM FL FR BL BR",String.format(Locale.US,"%+.2f %+.2f %+.2f %+.2f",w[0],w[1],w[2],w[3]));
            telemetry.addData("GP1", "A %b B %b X %b Y %b LB %b RB %b",in.driver.a,in.driver.b,in.driver.x,in.driver.y,in.driver.lb,in.driver.rb);
            telemetry.addData("I L R gate", "%.2f %.0f %.0f %s",m.intake,m.leftTps,m.rightTps,String.valueOf(m.gate));
        }
        telemetry.addLine(timing.summary());
        if (log!=null) telemetry.addLine(stats.summary());
        if (camera!=null) telemetry.addData("fps / skip","%.1f / %d",camera.fps(),camera.droppedFrames());
        if (mode==Mode.AUTO || mode==Mode.TELEOP)
            telemetry.addData("Log",log==null || log.failed() ? "OFF" : run+" lost "+log.dropped);
        telemetry.update();
    }
    @Override public void release() {
        if (duo!=null) duo.close();
        if (camera!=null) {
            try { camera.close(); }
            finally { camera=null; }
        }
    }
}

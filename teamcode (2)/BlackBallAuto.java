package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.util.RobotLog;
import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;
import static org.firstinspires.ftc.teamcode.BlackBallTracker.*;
import static org.firstinspires.ftc.teamcode.BlackBallController.*;

@Autonomous(name="Black Ball LL", group="Test")
public final class BlackBallAuto extends LinearOpMode {
    private final LimelightAdapter camera=new LimelightAdapter();
    private final BlackBallHardware hw=new BlackBallHardware();
    private final BlackBallTracker preview=new BlackBallTracker();
    private boolean armed;
    private long previewSeq=-1;
    private static long ms() { return System.nanoTime()/1000000L; }
    private boolean overrideRequested() {
        return gamepad1.b || Math.abs(gamepad1.left_stick_x)>.25 || Math.abs(gamepad1.left_stick_y)>.25
                || Math.abs(gamepad1.right_stick_x)>.25 || Math.abs(gamepad1.right_stick_y)>.25;
    }
    private void show(BlackBallController ctrl,Frame frame,long now,boolean init) {
        boolean sensorOnly=init || !armed;
        telemetry.addData("Mode",!armed ? "CAMERA ONLY" : ctrl.cfg.eject ? "SUPERVISED FEED" : "COLLECT ONLY");
        telemetry.addData("LL3A", "%s P%d %s %s",CAMERA,PIPELINE,PIPELINE_NAME,camera.status);
        telemetry.addData("seq / age ms / count",frame==null ? "--" :
                frame.sequence+" / "+frame.ageAt(now)+" / "+frame.balls.length);
        BlackBallTracker tr=sensorOnly ? preview : ctrl.tracker;
        if (tr.visible && tr.target!=null && now-tr.seen<=HOLD_MS)
            telemetry.addData("x / y / diameter","%+.3f %.3f %.3f  lock=%s",tr.target.x,tr.target.y,tr.target.d,tr.locked);
        if (init) telemetry.addLine("UP select collect | DOWN camera only | START RT released");
        if (!sensorOnly) {
            telemetry.addData("State",ctrl.state+" | "+ctrl.reason);
            telemetry.addData("RT / F / CW / intake","%.2f %+.2f %+.2f %+.2f",gamepad1.right_trigger,
                    ctrl.out.drive,ctrl.out.turn,ctrl.out.intake);
            telemetry.addData("Stored",ctrl.count+(ctrl.estimated ? " estimated" : " sensor events"));
            telemetry.addData("Gate / push / spin",ctrl.out.gate+" / "+ctrl.out.push+" / "+ctrl.out.spin);
            telemetry.addData("Jam / stuck",ctrl.retries+" / "+ctrl.escapes);
            if (ctrl.state==State.WAIT_CLEAR) telemetry.addLine("Only if clear: keep RT, press and hold Y");
            telemetry.addLine("Release RT, move stick or B to stop");
        }
        telemetry.update();
    }
    private void preview(Frame f,long now) {
        if (f==null || f.ageAt(now)>FRAME_MS) { preview.reset(); return; }
        if (previewSeq!=f.sequence) { previewSeq=f.sequence; preview.update(f,now); }
    }
    @Override public void runOpMode() {
        telemetry.setMsTransmissionInterval(90);
        String fault=null;
        try {
            BlackBallController c=new BlackBallController(Profile.robot());
            camera.open(hardwareMap);
            long next=0;
            while (opModeInInit()) {
                if (gamepad1.dpad_up) armed=true;
                if (gamepad1.dpad_down) armed=false;
                long now=ms();
                Frame f=camera.read(now);
                preview(f,now);
                if (now>=next) { show(c,f,now,true); next=now+100; }
                sleep(10);
            }
            if (isStopRequested()) return;
            if (armed) hw.init(hardwareMap,c.cfg);
            long started=ms();
            State previous=null;
            while (opModeIsActive()) {
                long before=ms();
                Frame f=camera.read(before);
                if (!armed) {
                    preview(f,before);
                    if (before>=next) { show(c,f,before,false); next=before+100; }
                } else {
                    boolean blocked=hw.blocked(), overload=hw.overload();
                    long now=ms();
                    if (isStopRequested()) break;
                    if (f!=null && f.received-f.age<started) f=null;
                    c.tick(now,f,gamepad1.right_trigger>.45,overrideRequested(),gamepad1.y,blocked,overload);
                    if (isStopRequested()) break;
                    hw.apply(c.out);
                    if (previous!=c.state) {
                        RobotLog.ii("BlackBall","%d ms %s -> %s (%s), stored=%d",now-started,
                                previous,c.state,c.reason,c.count);
                        previous=c.state;
                    }
                    if (now>=next || c.terminal()) { show(c,f,now,false); next=now+100; }
                    if (c.terminal()) break;
                }
                sleep(10);
            }
        } catch (RuntimeException ex) {
            fault=ex.toString();
            RobotLog.ee("BlackBall","FAILSAFE "+fault);
        } finally {
            try { hw.stop(); }
            finally {
                try { camera.close(); }
                catch (RuntimeException ex) {
                    RobotLog.ee("BlackBall","camera stop: "+ex);
                    if (fault==null) fault=ex.toString();
                }
            }
        }
        while (!isStopRequested()) {
            if (fault!=null) { telemetry.addData("FAILSAFE",fault); telemetry.update(); }
            sleep(100);
        }
    }
}

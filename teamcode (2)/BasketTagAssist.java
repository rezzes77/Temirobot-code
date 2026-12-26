package org.firstinspires.ftc.teamcode;

import android.util.Size;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.Servo;
import com.qualcomm.robotcore.util.RobotLog;
import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.AngleUnit;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.apriltag.AprilTagDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagLibrary;
import org.firstinspires.ftc.vision.apriltag.AprilTagPoseFtc;
import org.firstinspires.ftc.vision.apriltag.AprilTagProcessor;
import java.util.List;
import java.util.Locale;

@TeleOp(name = "Basket Tag Assist", group = "Test")
public class BasketTagAssist extends LinearOpMode {
    private static final int TAG_ID = 30;
    private static final double BLACK_CM = 8.0;
    private static final String CAMERA = "Webcam 1";

    private static final Pose SAVED = null;
    private static volatile Pose practice;

    private static final double STRAFE_SIGN = 1.0;
    private static final double MAX_POWER = 0.60;
    private static final double FORWARD_MIN = 0.25, STRAFE_MIN = 0.29, TURN_MIN = 0.20;
    private static final double STRAFE_MAX = 0.54, TURN_MAX = 0.34;
    private static final double RT_ON = 0.35, RT_OFF = 0.18;
    private static final long FRAME_MS = 200, ATTEMPT_MS = 12000, SESSION_MS = 60000;

    private static final boolean LIVE = false;
    private static final double CLOSED = 0.75, OPEN = 0.26;
    private static final double SHOOTER_POWER = -1.0, SHOOTER_RIGHT_SCALE = 1.0;
    private static final double LEFT_POWER = SHOOTER_POWER, RIGHT_POWER = SHOOTER_POWER*SHOOTER_RIGHT_SCALE;
    private static final double FEED_POWER = 1.0;
    private static final long SPIN_MS = 0, OPEN_MS = 0, FEED_MS = 0;
    private static final long DRY_SPIN = 1000, DRY_OPEN = 300, DRY_FEED = 450;

    static boolean between(double n, double lo, double hi) { return n >= lo && n <= hi; }
    static double wrap(double a) { return Math.IEEEremainder(a, 360.0); }
    static double clip(double v, double max) { return Math.max(-max, Math.min(max, v)); }

    static final class Pose {
        final double x, y, z, yaw;
        Pose(double x, double y, double z, double yaw) {
            this.x = x; this.y = y; this.z = z; this.yaw = yaw;
        }
        boolean valid() {
            return between(x,-180,180) && between(y,30,450) &&
                   between(z,-250,250) && between(yaw,-180,180);
        }
        Pose blend(Pose p, double a, double yawAlpha) {
            return new Pose(x+a*(p.x-x), y+a*(p.y-y), z+a*(p.z-z),
                            wrap(yaw+yawAlpha*wrap(p.yaw-yaw)));
        }
        boolean near(Pose p, double cm, double deg) {
            return Math.abs(x-p.x)<=cm && Math.hypot(y-p.y,z-p.z)<=cm &&
                   Math.abs(wrap(yaw-p.yaw))<=deg;
        }
        String report() {
            return String.format(Locale.US, "%.2f, %.2f, %.2f, %.2f", x,y,z,yaw);
        }
    }

    private static boolean calibrated() {
        return SAVED != null && SAVED.valid() &&
               between(CLOSED,0,1) && between(OPEN,0,1) && Math.abs(CLOSED-OPEN)>0.01 &&
               between(Math.abs(LEFT_POWER),0.01,1) && between(Math.abs(RIGHT_POWER),0.01,1) &&
               LEFT_POWER*RIGHT_POWER>0 && between(Math.abs(FEED_POWER),0.01,1) &&
               between(SPIN_MS,200,4000) && between(OPEN_MS,50,1000) && between(FEED_MS,50,1500);
    }

    static void mix(double[] wheel, double forward, double right, double ccw) {
        double turn = -ccw, strafe = right * STRAFE_SIGN;
        wheel[0] =  forward + turn + strafe;
        wheel[1] = -(forward - turn + strafe);
        wheel[2] =  forward + turn - strafe;
        wheel[3] = -(forward - turn - strafe);
        double peak=MAX_POWER;
        for (double w : wheel) peak=Math.max(peak, Math.abs(w));
        for (int i=0;i<4;i++) wheel[i]*=MAX_POWER/peak;
    }

    enum State { WAIT, ALIGN, SETTLE, READY, SPIN, OPEN_GATE, FEED, DONE, ABORT }

    static final class Hold {
        double rt, peak;
        boolean down, up;
        boolean read(double trigger, boolean dpadUp) {
            rt=between(trigger,0,1) ? trigger : 0;
            peak=Math.max(peak,rt);
            down=down ? rt>RT_OFF : rt>=RT_ON;
            up=!LIVE && dpadUp;
            return down || up;
        }
    }
    private final Hold hold=new Hold();

    static final class Control {
        Pose ref, raw, pose, sample;
        int frames, samples;
        long stamp=-1, sampleStart, start=-1, attempt, phase, settled, lastTick=-1;
        int steady;
        boolean released, confirmReleased;
        State state=State.WAIT;
        String reason="WAIT FOR CAMERA", lastLoss="";
        double f,s,t,dx,depth,angle;
        private static final int TURN=1, SIDE=2, DEPTH=3;
        private int motionAxis, progressAxis;
        private double bestError;
        private long progressAt;
        private double sideRate, depthRate, yawRate;
        private long brakeAt=-1, brakeBy;

        Control(Pose saved) { ref=saved; }
        boolean terminal() { return state==State.DONE || state==State.ABORT; }
        boolean cycling() { return state==State.SPIN || state==State.OPEN_GATE || state==State.FEED; }
        double leftCommand() { return cycling() ? LEFT_POWER : 0; }
        double rightCommand() { return cycling() ? RIGHT_POWER : 0; }
        double gateCommand() { return state==State.OPEN_GATE || state==State.FEED ? OPEN : CLOSED; }
        double feedCommand() { return state==State.FEED ? FEED_POWER : 0; }
        void zeroDrive() {
            f=s=t=0;
            motionAxis=0;
            brakeAt=-1;
        }
        void stop(String why, boolean abort) {
            zeroDrive();
            progressAxis=0;
            released=confirmReleased=false;
            steady=0;
            if (terminal()) return;
            state=abort || cycling() ? State.ABORT : State.WAIT;
            reason=why;
        }
        void lost(String why) {
            if (state==State.ALIGN || state==State.SETTLE || state==State.READY) lastLoss=why;
            raw=pose=sample=null;
            frames=samples=0;
            dx=depth=angle=sideRate=depthRate=yawRate=0;
            stop(why,false);
        }

        boolean accept(long now, long capture, Pose p) {
            if (p==null || !p.valid() || capture<=stamp || now-capture<0 || now-capture>FRAME_MS) {
                lost("BAD POSE OR TIMESTAMP");
                return false;
            }
            if (pose!=null && capture-stamp>FRAME_MS) lost("FRAME GAP");
            long frameDt=capture-stamp;
            stamp=capture;
            if (raw!=null && !raw.near(p,20,18)) {
                lost("POSE JUMP");
                return false;
            }
            raw=p;
            Pose prev=pose;
            pose=prev==null ? p : prev.blend(p,0.68,0.40);
            if (prev!=null && frameDt>=15) {
                double hz=1000.0/frameDt;
                sideRate=0.4*sideRate+0.6*clip((pose.x-prev.x)*hz,120);
                depthRate=0.4*depthRate+0.6*clip((range(pose)-range(prev))*hz,140);
                yawRate=0.4*yawRate+0.6*clip(wrap(pose.yaw-prev.yaw)*hz,100);
            }
            frames++;
            return true;
        }

        void teach(long now, boolean held, boolean fresh) {
            if (!held || pose==null) { sample=null; samples=0; return; }
            if (!fresh) return;
            if (sample==null || !sample.near(raw,4,5)) {
                sample=raw; samples=1; sampleStart=now;
                ref=null;
            } else {
                double weight=1.0/(++samples);
                sample=sample.blend(raw,weight,weight);
                if (samples>=10 && now-sampleStart>=700) ref=sample;
            }
        }
        boolean inWindow(Pose p) {
            return Math.abs(p.x-ref.x)<=3.0 && Math.hypot(p.y-ref.y,p.z-ref.z)<=5.0 &&
                   Math.abs(wrap(p.yaw-ref.yaw))<=3.5;
        }
        boolean centered() {
            return Math.abs(dx)<=2.4 && Math.abs(angle)<=2.4 &&
                   (Math.hypot(pose.y-ref.y,pose.z-ref.z)<=4 || Math.abs(depth)<=2.5);
        }
        static double range(Pose p) { return Math.hypot(p.y,p.z); }

        void align(long now, long dt) {
            if (brakeAt>=0 && stamp<brakeAt+80) { reason="BRAKE"; return; }
            brakeAt=-1;
            int axis;
            if (Math.abs(angle)>2.4) axis=TURN;
            else if (motionAxis==SIDE && Math.abs(dx)>2.4) axis=SIDE;
            else if (motionAxis==DEPTH && Math.abs(depth)>2.5) axis=DEPTH;
            else if (Math.abs(dx)>2.4 && (Math.abs(dx)>Math.abs(depth) || Math.abs(dx)>12))
                axis=SIDE;
            else if (Math.abs(depth)>2.5) axis=DEPTH;
            else if (Math.abs(dx)>2.4) axis=SIDE;
            else {
                zeroDrive();
                reason="CHECK NEW FRAME";
                if (Math.hypot(pose.y-ref.y,pose.z-ref.z)>5) reason="CHECK CAMERA HEIGHT / TILT";
                if (Math.hypot(pose.y-ref.y,pose.z-ref.z)>6)
                    stop("CHECK CAMERA HEIGHT / TILT",true);
                return;
            }
            double err=axis==TURN ? angle : axis==SIDE ? dx : depth;
            double rate=axis==TURN ? yawRate : axis==SIDE ? sideRate : depthRate;
            double prev=axis==TURN ? t : axis==SIDE ? s : f;
            double min=axis==TURN ? TURN_MIN : axis==SIDE ? STRAFE_MIN : FORWARD_MIN;
            double limit=axis==TURN ? TURN_MAX : axis==SIDE ? STRAFE_MAX : MAX_POWER;
            double horizon=Math.min(0.21,(now-stamp)*0.001+(axis==TURN ? 0.085 : 0.060));
            double closing=Math.max(0,-Math.signum(err)*rate);
            double remaining=Math.abs(err)-closing*horizon;
            double margin=axis==TURN ? 1.3 : axis==SIDE ? 1.4 : 2.0;
            if (motionAxis==0)
                brakeBy=Math.abs(err)<=9 ? now+Math.round(clip(Math.abs(err)*15,125)) : Long.MAX_VALUE;
            if (motionAxis!=0 && (axis!=motionAxis || prev*err<0 || remaining<=margin || now>=brakeBy)) {
                zeroDrive();
                brakeAt=now;
                reason="BRAKE";
                return;
            }
            if (now-stamp>165) limit=min;
            double gain=axis==TURN ? 0.010 : 0.011;
            double demand=Math.min(limit,min+gain*Math.max(0,remaining-margin));
            double output=Math.copySign(Math.min(demand,Math.max(min,Math.abs(prev)+0.0035*Math.min(dt,50))),err);
            motionAxis=axis;
            f=axis==DEPTH ? output : 0;
            s=axis==SIDE ? output : 0;
            t=axis==TURN ? output : 0;
            reason=axis==TURN ? "TURN" : axis==SIDE ? "STRAFE" : "DEPTH";
            watch(axis,Math.abs(err),now);
        }

        void watch(int axis, double error, long now) {
            double improvement=axis==TURN ? 0.8 : 1.2;
            if (axis!=progressAxis || error<bestError-improvement) {
                progressAxis=axis; bestError=error; progressAt=now;
            } else if (error>bestError+(axis==TURN ? 5 : 7) || now-progressAt>1500) {
                stop(axis==TURN ? "CHECK TURN SIGN / TRACTION" : "CHECK DRIVE SIGNS / TRACTION",true);
            }
        }

        void tick(long now, boolean fresh, boolean rt, boolean y, boolean cancel) {
            if (terminal()) return;
            if (start<0) start=now;
            long dt=lastTick<0 ? 10 : now-lastTick;
            lastTick=now;
            if (cancel || now-start>=SESSION_MS || dt>FRAME_MS) {
                stop(cancel ? "CANCEL" : "SESSION OR LOOP TIMEOUT",true); return;
            }
            if (pose==null) { released=false; return; }
            if (now-stamp>FRAME_MS) { lost("STALE FRAME"); return; }
            if (ref==null || !ref.valid()) { stop("NO REF - TEACH IN INIT",false); return; }
            if (frames<4) { stop("ACQUIRING",false); return; }
            dx=pose.x-ref.x;
            depth=range(pose)-range(ref);
            angle=wrap(pose.yaw-ref.yaw);
            if (Math.abs(dx)>75 || Math.abs(depth)>100 || Math.abs(angle)>25 ||
                Math.hypot(pose.y-ref.y,pose.z-ref.z)>110) {
                stop("OUTSIDE APPROACH AREA",false); return;
            }
            if (!rt) {
                stop(LIVE ? "HOLD RT TO ALIGN" : "HOLD RT OR DPAD UP",false);
                released=true;
                return;
            }
            if (state==State.WAIT) {
                if (!released) { reason="RELEASE RT AND UP FIRST"; return; }
                lastLoss="";
                released=false;
                attempt=now;
                state=State.ALIGN;
            }
            if (now-attempt>=ATTEMPT_MS) { stop("ATTEMPT TIMEOUT",true); return; }
            boolean aligned=inWindow(pose) && inWindow(raw);
            if (cycling()) {
                if (!aligned || !y) { stop("POSE OR CONFIRM LOST",true); return; }
                long elapsed=now-phase;
                if (state==State.SPIN && fresh && elapsed>=(LIVE ? SPIN_MS : DRY_SPIN)) {
                    state=State.OPEN_GATE; phase=now;
                } else if (state==State.OPEN_GATE && fresh && elapsed>=(LIVE ? OPEN_MS : DRY_OPEN)) {
                    state=State.FEED; phase=now;
                } else if (state==State.FEED && elapsed>=(LIVE ? FEED_MS : DRY_FEED)) {
                    state=State.DONE; reason="ONE CYCLE COMPLETE";
                }
                return;
            }
            if (aligned && (centered() || state==State.SETTLE || state==State.READY)) {
                zeroDrive();
                progressAxis=0;
                if (steady==0) settled=now;
                if (fresh) steady++;
                if (steady<6 || now-settled<500) {
                    state=State.SETTLE; reason="CHECKING STABILITY"; return;
                }
                state=State.READY;
                if (!y) confirmReleased=true;
                reason=confirmReleased ? "HOLD RT + Y FOR ONE CYCLE" : "RELEASE Y FIRST";
                if (confirmReleased && y && fresh) {
                    state=State.SPIN; phase=now; reason="KEEP RT + Y HELD";
                }
                return;
            }
            if (state==State.READY) { stop("MOVED AFTER READY",false); return; }
            state=State.ALIGN; steady=0; confirmReleased=false;
            align(now,dt);
        }
    }

    private final DcMotor[] drive = new DcMotor[4];
    private final double[] power = new double[4];
    private DcMotor left, right, feed;
    private Servo gate;
    private String frontName;
    private VisionPortal portal;
    private AprilTagProcessor tags;

    private void initHardware() {
        drive[0]=hardwareMap.get(DcMotor.class,"frontLeft");
        DcMotor amir=hardwareMap.tryGet(DcMotor.class,"AmirRight");
        DcMotor front=hardwareMap.tryGet(DcMotor.class,"frontRight");
        if (amir!=null && front!=null && amir!=front)
            throw new IllegalArgumentException("Ambiguous AmirRight and frontRight");
        frontName=amir!=null ? "AmirRight" : "frontRight";
        drive[1]=amir!=null ? amir : hardwareMap.get(DcMotor.class,frontName);
        drive[2]=hardwareMap.get(DcMotor.class,"backLeft");
        drive[3]=hardwareMap.get(DcMotor.class,"backRight");
        if (LIVE) {
            left=hardwareMap.get(DcMotor.class,"shooterLeft");
            right=hardwareMap.get(DcMotor.class,"shooterRight");
            feed=hardwareMap.get(DcMotor.class,"intake");
        }
        DcMotor[] all={drive[0],drive[1],drive[2],drive[3],left,right,feed};
        for (int i=0;i<all.length;i++) {
            if (all[i]==null) continue;
            for (int j=0;j<i;j++) {
                if (all[j]==all[i] || (all[j]!=null && all[j].getController()==all[i].getController()
                        && all[j].getPortNumber()==all[i].getPortNumber()))
                    throw new IllegalArgumentException("Duplicate motor port");
            }
            all[i].setPower(0);
            boolean reverse=i==0 || i==3 || i==5;
            all[i].setDirection(reverse ? DcMotorSimple.Direction.REVERSE : DcMotorSimple.Direction.FORWARD);
            all[i].setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
            all[i].setZeroPowerBehavior(i==4 || i==5 ? DcMotor.ZeroPowerBehavior.FLOAT
                                                   : DcMotor.ZeroPowerBehavior.BRAKE);
        }
        if (LIVE) {
            gate=hardwareMap.get(Servo.class,"servo");
            gate.setPosition(CLOSED);
        }
    }

    private void initCamera() {
        AprilTagLibrary library=new AprilTagLibrary.Builder()
                .addTag(TAG_ID,"Basket",BLACK_CM,DistanceUnit.CM).build();
        tags=new AprilTagProcessor.Builder()
                .setTagFamily(AprilTagProcessor.TagFamily.TAG_36h11)
                .setTagLibrary(library)
                .setOutputUnits(DistanceUnit.CM,AngleUnit.DEGREES).build();
        tags.setDecimation(1);
        portal=new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class,CAMERA))
                .setCameraResolution(new Size(640,480))
                .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                .enableLiveView(false).addProcessor(tags).build();
    }
    private static long ms() { return System.nanoTime()/1000000L; }

    private boolean read(Control c) {
        if (portal.getCameraState()!=VisionPortal.CameraState.STREAMING) {
            c.lost("NO STREAM"); return false;
        }
        List<AprilTagDetection> list=tags.getFreshDetections();
        long now=ms();
        if (list==null) {
            if (c.pose!=null && now-c.stamp>FRAME_MS) c.lost("STALE FRAME");
            return false;
        }
        if (list.size()!=1) {
            c.lost(list.isEmpty() ? "NO TAG" : "MULTIPLE TAGS"); return false;
        }
        AprilTagDetection d=list.get(0);
        AprilTagPoseFtc p=d.ftcPose;
        if (d.id!=TAG_ID || p==null || d.hamming!=0 || !(d.decisionMargin>=25)) {
            c.lost("REJECTED ID "+d.id+" / POSE / QUALITY"); return false;
        }
        return c.accept(now,d.frameAcquisitionNanoTime/1000000L,new Pose(p.x,p.y,p.z,p.yaw));
    }

    private void apply(Control c) {
        mix(power,c.f,c.s,c.t);
        boolean move=c.state==State.ALIGN;
        for (int i=0;i<4;i++) drive[i].setPower(move ? power[i] : 0);
        if (!LIVE) return;
        if (c.state!=State.FEED) feed.setPower(0);
        gate.setPosition(c.gateCommand());
        left.setPower(c.leftCommand());
        right.setPower(c.rightCommand());
        if (c.state==State.FEED) feed.setPower(c.feedCommand());
    }

    private void shutdown() {
        for (DcMotor m : new DcMotor[]{feed,left,right,drive[0],drive[1],drive[2],drive[3]}) {
            if (m==null) continue;
            try { m.setPower(0); }
            catch (RuntimeException ex) { RobotLog.ee("Basket","Stop failed: "+ex); }
        }
        try { if (gate!=null) gate.setPosition(CLOSED); }
        finally { if (portal!=null) portal.close(); }
    }

    private void show(Control c, boolean active) {
        telemetry.addData("Mode",LIVE ? "LIVE / ONE BALL" : "DRY / DRIVE ONLY");
        telemetry.addData("Camera", "ID %d | %s | %.1f FPS | %d ms", TAG_ID,portal.getCameraState(),
                portal.getFps(),c.pose==null ? -1L : ms()-c.stamp);
        telemetry.addData("R2 / peak / up","%.2f / %.2f / %s  %s",hold.rt,hold.peak,
                hold.up ? "ON" : "off",hold.down || hold.up ? "HELD" : "released");
        if (!active) telemetry.addData("Front right",frontName);
        telemetry.addData("XYZ cm, yaw deg",c.pose==null ? "--" : c.pose.report());
        telemetry.addData("REF",c.ref==null ? "UNSET" : c.ref.report());
        if (!active && !LIVE) {
            telemetry.addData("Teach","Hold A still in INIT (%d samples)",c.samples);
            telemetry.addLine("D-pad down clears practice REF");
        }
        if (!active && c.pose!=null) telemetry.addLine(c.ref==null ?
                "Tag OK. Teach REF before START." : "Tag OK. START with RT and UP released.");
        else telemetry.addData("State",c.state+" | "+c.reason);
        if (active) {
            if (!c.lastLoss.isEmpty()) telemetry.addData("Last camera stop",c.lastLoss);
            if (c.pose!=null && c.ref!=null && c.frames>=4)
                telemetry.addData("Errors right / depth / yaw","%+.1f %+.1f %+.1f",c.dx,c.depth,c.angle);
            telemetry.addData("F / R / CCW","%+.2f %+.2f %+.2f",c.f,c.s,c.t);
            telemetry.addData("FL / FR / BL / BR","%+.2f %+.2f %+.2f %+.2f",
                    power[0],power[1],power[2],power[3]);
            telemetry.addData(LIVE ? "CMD L/R/feed/gate" : "SIM ONLY L/R/feed/gate",
                    "%+.2f %+.2f %+.2f %.2f",c.leftCommand(),c.rightCommand(),c.feedCommand(),c.gateCommand());
            telemetry.addLine("Release RT and UP to stop | B to abort");
        }
        telemetry.update();
    }

    @Override public void runOpMode() {
        Control c=new Control(LIVE || practice==null ? SAVED : practice);
        telemetry.setMsTransmissionInterval(100);
        try {
            if (LIVE && !calibrated())
                throw new IllegalArgumentException("LIVE locked: check REF, gate, powers and timing");
            initHardware();
            initCamera();
            long next=0;
            while (opModeInInit()) {
                hold.read(gamepad1.right_trigger,gamepad1.dpad_up);
                boolean fresh=read(c);
                if (!LIVE) {
                    if (gamepad1.dpad_down) {
                        c.teach(ms(),false,false);
                        practice=null;
                        c.ref=SAVED;
                    } else {
                        c.teach(ms(),gamepad1.a,fresh);
                        if (gamepad1.a) practice=c.ref;
                    }
                }
                if (ms()>=next) { show(c,false); next=ms()+100; }
                sleep(10);
            }
            if (isStopRequested()) return;
            c.lost("WAIT FOR POST-START FRAMES");
            c.stamp=ms();
            while (opModeIsActive()) {
                boolean fresh=read(c);
                if (isStopRequested()) break;
                boolean held=hold.read(gamepad1.right_trigger,gamepad1.dpad_up);
                c.tick(ms(),fresh,held,gamepad1.y,gamepad1.b);
                apply(c);
                if (ms()>=next || c.terminal()) { show(c,true); next=ms()+100; }
                if (c.terminal()) break;
                sleep(10);
            }
            while (opModeIsActive() && c.terminal()) sleep(50);
        } catch (RuntimeException ex) {
            shutdown();
            portal=null;
            RobotLog.ee("Basket","Fault: "+ex);
            while (!isStopRequested()) {
                telemetry.addData("STOP - check configuration",ex.toString());
                telemetry.update();
                sleep(100);
            }
        } finally {
            shutdown();
        }
    }
}

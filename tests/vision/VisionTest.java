package org.firstinspires.ftc.teamcode.vision;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public final class VisionTest {
    private static int checks;
    private static void check(boolean ok, String context) {
        if (!ok) throw new AssertionError(context);
        checks++;
    }
    private static void near(double expected, double actual, String context) {
        check(Math.abs(actual - expected) < 1e-6, context + " got " + actual);
    }
    private static CameraConfig profile() {
        CameraConfig c = new CameraConfig();
        c.calibrated = c.pollenCalibrated = true;
        c.fx = c.fy = 500;
        c.cx = 320;
        c.cy = 240;
        c.cameraLeftCm = c.cameraForwardCm = c.yawDeg = c.pitchDownDeg = c.rollDeg = 0;
        c.heightCm = 20;
        c.reachCm = 55;
        c.stopCm = 50;
        c.intakeHalfWidthCm = 4;
        c.maxRangeCm = 300;
        return c;
    }
    private static TagPose cell(int id, double roll) {
        return new TagPose(true, id, 25, 0, 100, 35, roll, 0, 0);
    }
    private static VisionSample view(CellSelector cells, long frame, TagPose... poses) {
        return cells.observe(50 * frame, 1, frame, 50 * frame, 0, Arrays.asList(poses));
    }
    private static void hive() {
        CameraConfig c = profile();
        TagPose a = cell(30, 159.3), b = cell(34, -19.7), blue = cell(42, -10);
        CellSelector cells = new CellSelector(c, "RED");
        check(!view(cells, 1, a, b, blue).cellStable, "warmup");
        for (int i = 0; i < 10; ++i) check(!view(cells, 1, a, b).cellStable, "repeated");
        check(!view(cells, 2, a, b).cellStable, "second");
        VisionSample valid = view(cells, 3, blue, a, b);
        check(valid.cellStable && valid.cellId == 34, "FIRST example");
        check(!view(cells, 4, b, cell(30, 0)).cellStable, "two plausible");
        check(!view(cells, 5, b).cellStable, "new window");
        check(!view(cells, 6, b).cellStable, "new window");
        check(view(cells, 7, b).cellStable, "stable after ambiguity");
        check(view(cells, 8, cell(34, -3)).status.equals("TIP_PENDING"), "rotation");
        check(view(cells, 9, cell(30, 0)).status.equals("REACQUIRE"), "reacquire");
        check(!view(cells, 8, b).cellStable, "old pose after flip");
        check(!view(cells, 10, b).cellStable, "repeat after flip");
        check(!view(cells, 11, b).cellStable, "moving HIVE");
        check(view(cells, 12, b).cellStable, "settled again");
        check(!cells.observe(605, 1, 12, 600, 60, Collections.singletonList(b)).cellStable,
                "yaw revokes old lock");
        check(!view(cells, 13, b).cellStable, "wait after turning");
        check(!view(cells, 14, b).cellStable, "wait after turning");
        check(view(cells, 15, b).cellStable, "second lock");
        check(!view(cells, 16, cell(30, 0)).cellStable, "sudden ID jump");
        for (double roll : new double[]{-180, -90, 90, 85, -79, 100, Double.NaN, Double.POSITIVE_INFINITY}) {
            cells = new CellSelector(c, "RED");
            for (int i=1; i<=4; ++i) check(!view(cells,i,cell(30,roll)).cellStable, "roll " + roll);
        }
        TagPose single = new TagPose(false, 30, 100, 0, 100, 20, 0, 0, 0);
        for (TagPose invalid : new TagPose[]{null, single, cell(56, 0), blue,
                new TagPose(true, 30, 0, 0, 100, 20, 0, 0, 0),
                new TagPose(true, 30, 25, 0, 301, 20, 0, 0, 0)}) {
            cells = new CellSelector(c, "RED");
            for (int i=1; i<=4; ++i) check(!view(cells,i,invalid).cellStable, "invalid");
        }
        cells = new CellSelector(c, "BLUE");
        view(cells,1,b,blue);
        view(cells,2,b,blue);
        check(view(cells,3,b,blue).cellStable, "blue");
        check(!view(cells,4).cellStable, "empty");
        check(!cells.observe(250,1,5,250,Double.NaN,Collections.singletonList(blue)).cellStable, "no IMU");
        VisionSample hint=cells.observe(261,1,5,250,Double.NaN,Collections.singletonList(blue));
        check(!hint.cellStable && Double.isFinite(hint.bearingDeg) && hint.timeMs==250,"preserve hint only");
        cells = new CellSelector(c,"UNKNOWN");
        for(int i=1;i<=4;i++) check(!view(cells,i,b).cellStable,"no alliance");
        cells = new CellSelector(new CameraConfig(),"RED");
        for(int i=1;i<=4;i++) check(!view(cells,i,b).cellStable,"no calibration");
        near(2,CellSelector.differenceDeg(179,-179),"wrap angles");
        c.cameraLeftCm = 10;
        c.cameraForwardCm = -5;
        RobotPoint p = new RobotPoint(c,10,105,0);
        near(100,p.range,"x and y offset");
        near(0,p.bearing,"offset sign");
        c.cameraLeftCm = c.cameraForwardCm = 0;
        c.yawDeg = 30;
        p = new RobotPoint(c,0,100,0);
        near(30,p.bearing,"yaw degrees");
        c.rollDeg = 180;
        check(!c.hiveOk() && !c.pollenOk(),"inverted");
        c.rollDeg = 0;
        c.pitchDownDeg = 20;
        check(!c.hiveOk(),"tilt guard");
    }

    private static BallObservation ball(double left, double x) {
        return new BallObservation(BallObservation.Kind.POLLEN, 320 - 500 * left / x,
                240 + 500 * (20 - 3.55) / x, 500 * 3.55 / x, .95, false);
    }
    private static VisionSample see(BallChaseController c, int seq, BallObservation... observations) {
        return c.observe(50L * seq, 1, seq, 50L * seq, Arrays.asList(observations));
    }
    private static void off(VisionSample s, String reason) {
        check(!s.pollenStable && s.intakeBlocked && !s.intakeRange
                && s.chaseForward == 0 && s.chaseTurn == 0, reason);
    }
    private static void chase() {
        CameraConfig c = profile();
        BallObservation center = ball(0,100), left = ball(8,125), right = ball(-8,125);
        BallChaseController track = new BallChaseController(c);
        off(see(track,1,center), "first");
        off(see(track,2,center), "second");
        VisionSample s = see(track,3,center);
        check(s.pollenStable && s.chaseForward > 0 && s.chaseForward <= .20 && s.chaseTurn == 0, "forward");
        near(100,s.rangeCm,"known distance");
        off(see(track,4), "immediate loss");
        for (int i=5; i<=600; i++) off(see(track, i), "empty for 30 seconds");
        track = new BallChaseController(c);
        for (int i=1;i<=12;i++) {
            s = (i % 2 == 1) ? see(track,i,left,right) : see(track,i,right,left);
            check(s.trackId == 1 && s.bearingDeg > 0, "target lock");
            if (i>=3) check(s.chaseTurn>0, "left positive");
        }
        off(see(track,13,right), "jump veto");
        off(see(track,14,right), "fresh lock");
        off(see(track,15,right), "fresh lock");
        check(see(track,16,right).chaseTurn < 0, "right negative");
        off(see(track,17,center, BallObservation.hazard(BallObservation.Kind.BLUE_NECTAR)), "mixed blue");
        off(see(track,18,center, BallObservation.hazard(BallObservation.Kind.RED_NECTAR)), "mixed red");
        off(see(track,19,center, ball(.2,100)), "touching");
        track = new BallChaseController(c);
        for(int i=1;i<=5;i++) s = see(track,i,ball(0,50));
        check(s.intakeRange && s.pollenStable && s.chaseTurn == 0 && s.chaseForward == 0, "reach");
        off(see(track,6), "reach not a capture");
        for (BallObservation suspect : new BallObservation[]{
                new BallObservation(BallObservation.Kind.POLLEN,320,320,17,.9,true),
                new BallObservation(BallObservation.Kind.POLLEN,320,320,50,.9,false),
                new BallObservation(BallObservation.Kind.POLLEN,320,240,17,.9,false),
                new BallObservation(BallObservation.Kind.POLLEN,320,240,17,Double.NaN,false),
                new BallObservation(BallObservation.Kind.POLLEN,320,320,Double.POSITIVE_INFINITY,.9,false)}) {
            track = new BallChaseController(c);
            for (int i=1; i<=4; ++i) {
                s=see(track,i,suspect);
                off(s,"invalid, cropped or wrong scale");
                check(Double.isNaN(s.rangeCm), "no fake distance");
            }
        }
        track = new BallChaseController(c);
        for (int i=1;i<=5;i++) see(track, i, ball(5.5,90));
        s=track.observe(258,1,6,258,Collections.singletonList(ball(1.8,90)));
        check(s.pollenStable && s.bearingDeg > 0 && s.chaseTurn >= 0,
                "PID must not turn away from a left-hand target while braking");
        c.stopCm=10;
        c.reachCm=15;
        check(!c.pollenOk(), "blind intake must not enable an approach");
        c.stopCm=50;
        c.reachCm=55;
        c.yawDeg=40;
        check(!c.pollenOk(), "side-mounted outside FOV");
        c.yawDeg=0;
        c.pitchDownDeg=15;
        check(c.pollenOk() && !c.hiveOk(), "floor and hive calibration are separate");
        c.pitchDownDeg=0;
        c.floorTop=.66;
        check(c.pollenOk() && center.valid(c) && center.ground(c)==null,
                "enclosing circle clipped at the ROI edge");
        c.floorTop=.25;
        c.pollenCalibrated=false;
        track = new BallChaseController(c);
        for (int i=1;i<=4;i++) {
            s = see(track,i,left);
            off(s, "no geometric calibration");
            check(Double.isNaN(s.rangeCm) && s.bearingDeg > 0, "hint only");
        }
        BallChaseController.Pid pid = new BallChaseController.Pid(1,1,0,.01,.3);
        for (int i=0;i<100;i++) pid.run(2,.02);
        check(pid.integral==0 && pid.run(0,.02)==0, "anti-windup");
    }

    private static void frameIdentity() {
        CameraConfig c = profile();
        List<BallObservation> balls = Collections.singletonList(ball(0,100));
        long[][] badEvents = {{400,1,3,150},{200,1,3,200},{200,1,2,100},{200,1,4,210},
                {140,1,4,140},{200,1,4,150},{200,0,1,200},{200,1,1,200}};
        for (long[] event : badEvents) {
            BallChaseController track = new BallChaseController(c);
            for (int i=1;i<=3;i++) see(track,i,balls.get(0));
            off(track.observe(event[0],event[1],event[2],event[3],balls),
                    "time/sequence " + Arrays.toString(event));
        }
        BallChaseController track = new BallChaseController(c);
        see(track,1,balls.get(0));
        for (int i=0;i<10;i++) off(track.observe(60+i,1,1,50,balls),"one frame");
        off(see(track,2,balls.get(0)),"no confirmation from duplicates");
        VisionSample s = see(track,3,balls.get(0));
        check(s.pollenStable,"confirm");
        VisionSample r = track.observe(160,1,3,150,balls);
        check(r.timeMs==150 && r.chaseForward==s.chaseForward, "same command and age");
        off(track.observe(200,2,1,200,balls),"restart");
        off(track.observe(250,2,2,250,balls),"restart");
        check(track.observe(300,2,3,300,balls).pollenStable,"fresh session");
        off(track.observe(350,2,5,350,balls),"missing frame");
        track.invalidate();
        off(track.observe(360,2,5,350,balls),"cancelled");
        track = new BallChaseController(c);
        for (int i=1;i<=3;i++) see(track,i,balls.get(0));
        off(track.observe(300,1,4,300,balls),"capture gap of exactly one TTL");
        off(track.observe(350,1,5,350,balls),"new track needed after pause");
        check(track.observe(400,1,6,400,balls).pollenStable,"reconfirmed after pause");
    }

    private static void cellReport() {
        int approved=0, wrong=0, usable=0, missed=0, n=0;
        Random rng = new Random(7301);
        for(int id : new int[]{30, 34, 38, 42}) {
            int other = id == 30 ? 34 : id == 34 ? 30 : id == 38 ? 42 : 38;
            int opponent = id < 38 ? 38 : 30;
            for(int i=0;i<60;i++) {
                CellSelector c = new CellSelector(profile(), id < 38 ? "RED" : "BLUE");
                boolean good = i % 3 == 0;
                VisionSample s = null;
                for (int frame=1;frame<=4;frame++) {
                    double roll = (good ? 18 : i%3==1 ? 90 : 170) + rng.nextGaussian() * .7;
                    s = view(c,frame,cell(other,-153),cell(opponent,0),cell(id,roll));
                }
                if(good) usable++;
                if(s.cellStable) approved++;
                if(s.cellStable && (!good || s.cellId!=id)) wrong++;
                if(good && !s.cellStable) missed++;
                n++;
            }
        }
        System.out.println("SYNTHETIC CELL seed=7301 scenes=" + n + " wrong=" + wrong + "/" + approved
                + " missed=" + missed + "/" + usable);
        check(wrong == 0 && approved >= 79 && usable == 80 && missed <= 1, "CELL regression");
    }

    public static void main(String[] args) {
        hive();
        chase();
        frameIdentity();
        cellReport();
        System.out.println("VisionTest PASS 4 groups, " + checks + " assertions");
    }
}

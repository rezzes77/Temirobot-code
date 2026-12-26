package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.FloorObservation;
import org.firstinspires.ftc.teamcode.navigation.FloorObservation.State;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;

public final class FloorObservationTest {
    private static int checks;
    private static final CameraGeometry.Lens LENS=new CameraGeometry.Lens(320,240,300,300,159.5,119.5,0,0,0,0,0);
    private static final CameraGeometry.Mount MOUNT=new CameraGeometry.Mount(6,-3,32,0,18,0);
    private static void check(boolean ok) {
        checks++;
        if (!ok) throw new AssertionError("FloorObservation "+checks);
    }
    private static void reject(FloorObservation r,State reason) {
        check(r.state==reason && !r.measured() && r.type==Element.UNKNOWN && r.sequence==-1);
        check(Double.isNaN(r.rangeCm()) && Double.isNaN(r.bearingDeg()) && Double.isNaN(r.fieldX)
            && Double.isNaN(r.fieldY) && Double.isNaN(r.oldForward) && Double.isNaN(r.oldLeft));
    }
    private static PoseEstimator history() {
        return new PoseEstimator(new PoseEstimator.Model(28,150,0,150,-1));
    }
    private static ColorDetections frame(long at,double right,double down,int flags) {
        double[] d={7602,991,1,1,.5+300*right/320,.5+300*down/240,.07,.92,320,240,1,0,0,1,flags,0,
                    0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,-991};
        return ColorDetections.decode(d,at,LENS);
    }
    private static FloorObservation one(long now,ColorDetections f,PoseEstimator p) {
        return FloorObservation.project(now,f,0,true,180,MOUNT,true,3.55,p);
    }
    private static void guards() {
        PoseEstimator p=history();
        ColorDetections f=frame(101,0,0,0);
        reject(one(180,f,p),State.NO_POSE);
        p.reset(0,new Pose2(0,0,0),Double.NaN);
        p.predict(100,0,0,Double.NaN); p.predict(200,0,0,Double.NaN);
        reject(FloorObservation.project(200,f,0,true,180,null,true,3.55,p),State.NO_CALIBRATION);
        reject(FloorObservation.project(200,f,0,true,180,MOUNT,false,3.55,p),State.UNCONFIRMED_PLANE);
        for (double h:new double[]{-1,0,Double.NaN,Double.POSITIVE_INFINITY,101})
            reject(FloorObservation.project(200,f,0,true,180,MOUNT,true,h,p),State.UNCONFIRMED_PLANE);
        reject(FloorObservation.project(200,f,0,false,180,MOUNT,true,3.55,p),State.INVALID_FRAME);
        reject(FloorObservation.project(200,f,1,true,180,MOUNT,true,3.55,p),State.INVALID_FRAME);
        reject(one(200,null,p),State.INVALID_FRAME);
        reject(one(200,frame(101,0,0,4),p),State.INVALID_FRAME);
        reject(one(200,frame(101,0,-.35,0),p),State.GEOMETRY);
        reject(one(200,frame(20,0,0,0),p),State.EXPIRED);
        reject(one(200,frame(201,0,0,0),p),State.EXPIRED);
        check(one(200,frame(21,0,0,0),p).measured());
        reject(one(201,f,p),State.NO_POSE);
        p.reset(190,new Pose2(0,0,0),Double.NaN);
        p.predict(200,0,0,Double.NaN);
        reject(one(200,f,p),State.NO_HISTORY);
        p.invalidate("LINK");
        reject(one(200,f,p),State.NO_POSE);
        p.reset(20,new Pose2(0,0,0),Double.NaN);
        p.predict(140,-17,17,Double.NaN);
        p.predict(179,-5,5,Double.NaN);
        reject(one(179,frame(20,.25,0,0),p),State.BEHIND);
    }
    private static void rays() {
        Random rng=new Random(513127);
        for (int i=0;i<5000;i++) {
            double heading=(rng.nextDouble()*2-1)*Math.PI;
            Pose2 initial=new Pose2(rng.nextDouble()*300,rng.nextDouble()*300,heading);
            double forward=74+100*rng.nextDouble(),left=(rng.nextDouble()-.5)*forward*.60;
            double p=Math.toRadians(18),c=Math.cos(p),s=Math.sin(p);
            double h=32-3.55,d=forward-6,z=c*d+s*h;
            ColorDetections f=frame(123,-(left+3)/z,(c*h-s*d)/z,0);
            PoseEstimator history=history();
            history.reset(123,initial,Double.NaN);
            for (int j=1;j<=7;j++)
                history.predict(123+j*20,rng.nextDouble()*4-2,rng.nextDouble()*4-2,Double.NaN);
            FloorObservation r=one(263,f,history);
            double fx=initial.x+forward*Math.cos(heading)-left*Math.sin(heading);
            double fy=initial.y+forward*Math.sin(heading)+left*Math.cos(heading);
            Pose2 now=history.pose();
            check(r.measured() && r.captureMs==123 && r.observedMs==263 && r.sequence==991 && r.type==Element.POLLEN);
            check(Math.hypot(r.oldForward-forward,r.oldLeft-left)<1e-8);
            check(Math.hypot(r.fieldX-fx,r.fieldY-fy)<1e-8);
            check(Math.abs(now.to(fx,fy)-r.rangeCm())<1e-8);
            check(Math.abs(Math.toDegrees(now.bearing(fx,fy))-r.bearingDeg())<1e-8);
        }
    }
    public static void main(String[] args) {
        guards();rays();
        System.out.println("FloorObservation PASS rays=5000 seed=513127 checks="+checks);
    }
}

package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.navigation.BoundedPid;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator.Status;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator.Fix;

public final class NavigationTest {
    private static int checks;
    private static void check(boolean pass) {
        checks++;
        if (!pass) throw new AssertionError("nav check "+checks);
    }
    private static void near(double value,double target) {
        check(Math.abs(value-target)<1e-7);
    }
    private static void invalid(Runnable task) {
        try { task.run(); throw new AssertionError("Accepted invalid input"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    private static PoseEstimator estimate(double imu,int ref) {
        return new PoseEstimator(new PoseEstimator.Model(34,160,imu,140,ref));
    }
    private static void models() {
        invalid(()->estimate(Double.NaN,-1));
        invalid(()->estimate(.1,600));
        invalid(()->new PoseEstimator.Model(0,80,.2,100,-1));
        for (int id=30;id<=45;id++) {
            final int tag=id;
            invalid(()->estimate(1,tag));
        }
        invalid(()->new Pose2(0,Double.NaN,0));
        Pose2 p=new Pose2(110,120,Math.PI/2);
        near(p.to(113,124),5);
        near(p.bearing(130,120),-Math.PI/2);
        Pose2 q=p.advance(5*Math.PI,Math.PI/2);
        near(q.x,100); near(q.y,130); near(q.heading,-Math.PI);
        Pose2 a=new Pose2(0,0,Math.toRadians(178)), b=new Pose2(4,2,Math.toRadians(-178));
        Pose2 mid=a.interpolate(b,.5);
        near(Math.abs(mid.heading),Math.PI); near(mid.y,1); near(mid.x,2);
        invalid(()->a.interpolate(b,-.1));
        PoseEstimator f=estimate(.5,-1);
        check(f.pose()==null && f.predict(0,1,1,0)==Status.UNINITIALIZED);
        f.reset(1,a,a.heading);
        check(f.predict(21,-Math.toRadians(4)*17,Math.toRadians(4)*17,b.heading)==Status.FUSED);
        near(f.pose().heading,b.heading);
        check(f.predict(41,1,1,0)==Status.IMU_REJECTED && f.imuDrops()==1);
        near(f.pose().heading,b.heading);
        check(f.predict(61,1,1,Double.NaN)==Status.IMU_REJECTED && f.imuDrops()==2);
        check(f.predict(81,1,1,b.heading)==Status.FUSED);
        check(f.correct(82,81,52,true,b,1,.02)==Fix.OFF);
        check(f.recent(220) && !f.recent(221) && !f.recent(80));
        check(f.predict(81,1,1,0)==Status.LOST && f.pose()==null);
        check(f.predict(101,1,1,0)==Status.LOST);
        f.reset(0,p,Double.NaN);
        check(f.predict(20,Double.NaN,2,0)==Status.LOST && f.reason().equals("WHEEL_STEP"));
        f.reset(0,p,Double.NaN);
        check(f.predict(20,8,-8,0)==Status.LOST);
        f.reset(0,p,Double.NaN);
        check(f.predict(141,1,1,0)==Status.LOST && f.reason().equals("SAMPLE_TIME"));
        f.reset(0,p,Double.NaN);
        f.predict(20,1,1,2.1);
        near(f.pose().heading,p.heading);
    }
    private static void history() {
        PoseEstimator f=estimate(0,77);
        f.reset(0,new Pose2(0,0,0),Double.NaN);
        for (int i=1;i<=200;i++) f.predict(i*20,1,1,Double.NaN);
        check(f.historySize()==64 && f.at(2739)==null && f.at(4001)==null);
        near(f.at(2740).x,137);
        near(f.at(3850).x,192.5);
        Pose2 seen=new Pose2(194,1,.025);
        check(f.correct(4000,3850,30,true,seen,.5,.02)==Fix.NOT_FIXED);
        check(f.correct(4000,3850,77,false,seen,.5,.02)==Fix.NOT_FIXED);
        check(f.correct(4000,3680,77,true,seen,.5,.02)==Fix.STALE);
        check(f.correct(4000,4001,77,true,seen,.5,.02)==Fix.STALE);
        check(f.correct(4000,3850,77,true,seen,0,.02)==Fix.BAD_DATA);
        check(f.correct(4000,3850,77,true,new Pose2(100,70,0),1,.02)==Fix.OUTLIER);
        check(f.correct(4000,3850,77,true,new Pose2(193,0,2),1,.02)==Fix.OUTLIER);
        near(f.pose().x,200);
        double sigma=f.sigmaCm();
        check(f.correct(4000,3850,77,true,seen,.5,.02)==Fix.ADDED);
        check(f.sigmaCm()<sigma && f.fixes()==1 && f.at(3849)==null);
        check(f.at(3850).x>193.5 && f.at(3850).x<194);
        near(f.at(3850).to(f.pose().x,f.pose().y),7.5);
        near(f.at(3850).bearing(f.pose().x,f.pose().y),0);
        check(f.correct(4000,3850,77,true,seen,.5,.02)==Fix.DUPLICATE);
        check(f.correct(4000,3820,77,true,seen,.5,.02)==Fix.DUPLICATE);
        check(f.correct(4000,4000,77,true,f.pose(),1,.02)==Fix.ADDED);
        check(f.historySize()==1 && f.at(3999)==null);
        f.invalidate("CANCEL");
        check(f.at(4000)==null && f.historySize()==0 && Double.isInfinite(f.sigmaCm()));
    }
    private static void pid() {
        invalid(()->new BoundedPid(1,1,-1,1,1,0));
        BoundedPid controller=new BoundedPid(2,.5,.1,1,2,.03);
        for (int i=0;i<3000;i++) near(controller.step(100,.02,false),2);
        near(controller.integral(),0);
        controller.reset();
        for (int i=0;i<500;i++) check(Math.abs(controller.step(.12,.02,false))<=2);
        near(controller.integral(),1);
        controller.reset();
        near(controller.step(-.1,.02,false),-.201);
        invalid(()->controller.step(0,0,false));
        near(controller.integral(),0);
        invalid(()->controller.step(Double.NaN,.02,false));
        BoundedPid derivative=new BoundedPid(0,0,.1,0,100,0);
        near(derivative.step(Math.toRadians(179),.02,true),0);
        near(derivative.step(Math.toRadians(-179),.02,true),Math.toRadians(2)*5);
    }
    private static void random() {
        Random r=new Random(213641);
        for (int run=0;run<200;run++) {
            PoseEstimator f=estimate(0,77);
            double x=150,y=180,h=r.nextDouble()*Math.PI*2;
            f.reset(0,new Pose2(x,y,h),0);
            for (int j=1;j<=250;j++) {
                double l=4*(r.nextDouble()-.5),right=4*(r.nextDouble()-.5);
                double arc=(l+right)*.5,angle=(right-l)/34;
                // Independent integration by the ICC with a straight-line limit.
                if (Math.abs(angle)<1e-10) { x+=arc*Math.cos(h); y+=arc*Math.sin(h); }
                else {
                    x+=arc*(Math.sin(h+angle)-Math.sin(h))/angle;
                    y+=arc*(Math.cos(h)-Math.cos(h+angle))/angle;
                }
                h+=angle;
                check(f.predict(j*20,l,right,Double.NaN)==Status.WHEELS);
                near(f.pose().x,x); near(f.pose().y,y); near(f.pose().heading,Pose2.wrap(h));
                check(f.sigmaCm()>=0 && f.historySize()<=64);
                if (j%39==0) {
                    long at=j*20-130;
                    check(f.correct(j*20,at,77,true,f.at(at),1,.05)==Fix.ADDED);
                }
            }
        }
    }
    public static void main(String[] args) {
        models(); history(); pid(); random();
        System.out.println("NavigationTest PASS checks="+checks+" exactArcSamples=50000 seed=213641");
    }
}

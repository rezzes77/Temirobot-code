package tests;

import java.util.Arrays;
import java.util.Random;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.State;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.BodyPoint;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.Lens;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.Mount;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.Ray;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import static org.firstinspires.ftc.teamcode.vision.FrameGate.State.*;

public final class SeasonVisionTest {
    private static final Random RNG=new Random(0xBCC2603);
    private static final double[] S={-16.51,-6.985,6.985,16.51};
    private static int checks;

    private static void check(boolean b) {
        checks++;
        if (!b) throw new AssertionError("assertion "+checks);
    }
    private static void near(double x,double y) {
        check(Math.abs(x-y)<1e-5);
    }
    private static void bad(Runnable r) {
        try { r.run(); throw new AssertionError("invalid configuration accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }

    private static void settings() {
        bad(()->new LimelightConfig("",1,2,30,100,null,null));
        bad(()->new LimelightConfig("ll",1,1,30,100,null,null));
        bad(()->new LimelightConfig("ll",1,9,30,100,null,null));
        bad(()->new LimelightConfig("ll",0,2,30,100,null,null));
        bad(()->new LimelightConfig("ll",1,2,10,100,null,null));
        bad(()->new LimelightConfig("ll",1,2,55,100,null,null));
        bad(()->new LimelightConfig("ll",1,2,30,Integer.MAX_VALUE,null,null));
        bad(()->LimelightConfig.standard().slot(null));
        check(LimelightConfig.standard().mount==null);
        bad(()->new Mount(0,0,0,0,0,0));
        bad(()->new Mount(0,0,40,0,Double.NaN,90));
        bad(()->new Lens(320,240,320,320,320,120,0,0,0,0,0));
        bad(()->new FrameGate(1,0));
        bad(()->new FrameGate(12,180));
    }

    private static void pixels() {
        Lens lens=new Lens(640,480,600,590,315,237,.11,-.2,.003,-.005,.06);
        // Forward-distort random independent rays then invert after a 2:1 resize.
        for (int i=0;i<4000;i++) {
            double x=(RNG.nextDouble()-.5)*.99,y=(RNG.nextDouble()-.5)*.73;
            double r=x*x+y*y,k=1+.11*r-.2*r*r+.06*r*r*r;
            double u=(x*k+.006*x*y-.005*(r+2*x*x))*600+315;
            double v=(y*k+.003*(r+2*y*y)-.010*x*y)*590+237;
            Ray a=lens.ray(u,v,640,480),b=lens.ray((u-.5)/2,(v-.5)/2,320,240);
            check(a!=null && b!=null);
            near(b.right,x); near(a.down,y); near(a.right,b.right); near(a.down,b.down);
            near(a.leftDeg,-Math.toDegrees(Math.atan2(x,1)));
            near(a.upDeg,-Math.toDegrees(Math.atan2(y,Math.sqrt(1+x*x))));
        }
        check(lens.ray(20,10,320,180)==null && lens.ray(640,400,640,480)==null);
        check(lens.ray(320,Double.NaN,640,480)==null);
        Mount neutral=new Mount(8,3,30,0,0,0);
        BodyPoint p=neutral.fromCamera(12,7,42);
        near(p.forwardCm,50); near(p.leftCm,-9); near(p.upCm,23);
        near(p.bearingDeg(),Math.toDegrees(Math.atan2(-9,50)));
        check(neutral.floor(lens.ray(315,237,640,480),3)==null);
        check(neutral.fromCamera(1,1,-4)==null);
        p=new Mount(0,0,30,90,0,0).fromCamera(10,0,50);
        near(p.forwardCm,10); near(p.leftCm,50);
        p=new Mount(0,0,30,0,0,90).fromCamera(7,12,60);
        near(p.leftCm,12); near(p.upCm,23);
        Mount down=new Mount(10,0,35,0,30,0);
        p=down.floor(lens.ray(315,237,640,480),5);
        near(p.forwardCm,10+30*Math.sqrt(3)); near(p.upCm,5);
        check(down.floor(null,5)==null && down.floor(lens.ray(315,237,640,480),35)==null);
        check(CameraGeometry.LL3A_REFERENCE.ray(159,119,320,240)!=null);
    }

    private static ColorDetections frame(double[] packet) {
        return ColorDetections.decode(packet,60,CameraGeometry.LL3A_REFERENCE);
    }
    private static void decode() {
        double[] data={7602,25,3,1,.5,.25,.15,.8,320,240,2,1,0,3,0,0,
                2,.4,.1,.10,.6,1,.1,.15,.12,.89,0,0,0,0,0,-25};
        ColorDetections c=frame(data);
        check(c!=null && c.total==3 && c.complete() && c.visible()==3);
        check(c.count(Element.POLLEN)==2 && c.count(Element.BLUE_NECTAR)==0 && c.count(Element.UNKNOWN)<0);
        check(c.best(Element.POLLEN)==c.at(0) && c.best(Element.BLUE_NECTAR)==null);
        near(c.at(0).xPx,159.5); near(c.at(0).yPx,59.5); near(c.at(0).diameterPx,48);
        check(c.at(1).type==Element.RED_NECTAR && c.at(1).captureMs==60);
        double[] compact=Arrays.copyOf(data,8);
        for (int n=0;n<55;n++) if (n!=8 && n!=32) check(frame(Arrays.copyOf(data,n))==null);
        for (double[] q:new double[][]{compact,Arrays.copyOf(compact,32)}) {
            ColorDetections v=frame(q);
            check(!v.complete() && v.visible()==1 && v.count(Element.POLLEN)==-1 && v.at(0).ray==null);
        }
        data[4]=.8;
        near(c.at(0).u,.5);
        data[4]=.5;
        check(frame(null)==null && ColorDetections.decode(data,-1,null)==null);
        for (int j=0;j<32;j++) for (double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}) {
            double[] q=data.clone();
            q[j]=value;
            check(frame(q)==null);
        }
        double[][] wrong={{0,7401},{1,0},{2,4},{3,0},{4,.00001},{4,.99999},{5,1},{6,.01},
            {7,.49},{8,0},{9,48},{10,1},{11,1.5},{12,1},{13,4},{14,8},{15,5},
            {16,1},{17,0},{18,-1},{19,.57},{20,1.01},{21,3},{26,1},{31,0}};
        for (double[] change:wrong) {
            double[] q=data.clone(); q[(int)change[0]]=change[1];
            check(frame(q)==null);
        }
        data[14]=4;
        check(!frame(data).complete());
        data[17]=data[4]; data[18]=data[5]; check(frame(data)==null);
        for (int i=0;i<10_000;i++) {
            double[] q=new double[RNG.nextInt(45)];
            for (int j=0;j<q.length;j++) q[j]=Double.longBitsToDouble(RNG.nextLong());
            if (q.length>=1) q[0]=7602;
            check(frame(q)==null);
        }
    }

    private static FrameGate.State sample(FrameGate g,long now,int seq,int stamp) {
        return g.check(now,1,stamp,seq,3,2.1,4,8.7);
    }
    private static void time() {
        FrameGate g=new FrameGate(1,180);
        check(sample(g,100,999999,1)==WARMING);
        check(sample(g,145,1000000,2)==FRESH && g.captureMs==130);
        check(sample(g,190,1,3)==FRESH && g.captureMs==175);
        check(sample(g,235,1,4)==DUPLICATE && g.captureMs<0);
        check(sample(g,355,1,4)==FROZEN && g.lastGoodMs<0 && g.interruptions==1);
        check(sample(g,405,2,5)==WARMING && sample(g,460,3,6)==FRESH);
        check(sample(g,660,5,9)==WARMING && g.interruptions==2);
        check(sample(g,715,6,10)==FRESH);
        check(sample(g,740,5,11)==REORDERED && g.lastGoodMs<0);
        check(sample(g,800,4,1)==WARMING && sample(g,845,5,2)==FRESH);
        check(sample(g,885,6,1)==REORDERED);
        check(sample(g,875,5,1)==REORDERED);
        check(g.check(900,9,5,4,0,0,0,0)==WRONG_PIPELINE);
        check(g.check(925,1,7,1,0,90,90,0)==STALE);
        check(g.check(930,1,8,2,0,0,0,Double.NaN)==MALFORMED);
        check(g.check(940,1,9,3,-1,0,0,0)==MALFORMED);
        check(sample(g,945,0,10)==WARMING && sample(g,1000,0,11)==FRESH);
        check(sample(g,1030,1,12)==REORDERED);
        check(new FrameGate(1,180).check(2,1,1,1,4,1,1,1)==STALE);
        FrameGate edge=new FrameGate(1,180);
        check(edge.check(400,1,20,1,0,1,178,0)==WARMING);
        check(edge.check(450,1,21,2,0,1,178.01,0)==STALE && edge.captureMs<0);
        check(edge.check(510,1,22,3,0,1,10,0)==WARMING);
        check(edge.check(560,1,23,4,0,1,10,0)==FRESH && edge.captureMs==549);
    }

    private static Member item(int id,double x,double y,double z) {
        return new Member(id,"tag36h11",x,y,z,10,-9,2);
    }
    private static Member[] pair(double delta) {
        return new Member[]{item(30,delta+S[0],10,120),item(31,delta+S[1],10,120)};
    }
    private static void clusters() {
        check(AprilTagLocalization.group(29)==-1 && AprilTagLocalization.group(46)==-1);
        check(!AprilTagLocalization.family(null) && !AprilTagLocalization.family("QR")
                && !AprilTagLocalization.family("36h10") && AprilTagLocalization.family("AprilTag Classic 36H11"));
        near(AprilTagLocalization.SIDE_CM,8.255);
        for (int id=30;id<=45;id++) {
            check(AprilTagLocalization.alliance(id)==(id<38 ? Alliance.RED : Alliance.BLUE));
            check(AprilTagLocalization.group(id)==id-(id-30)%4);
        }
        Mount mount=new Mount(12,0,30,0,0,0);
        for (int i=0;i<3500;i++) {
            int idx=RNG.nextInt(4),mask=1+RNG.nextInt(15),first=30+4*idx;
            double a=RNG.nextDouble()*Math.PI*2-Math.PI, b=RNG.nextDouble()*2-1;
            double dx=Math.cos(a)*Math.cos(b),dy=Math.sin(a)*Math.cos(b),dz=Math.sin(b);
            double x=RNG.nextDouble()*180-90,y=RNG.nextDouble()*60-30,z=RNG.nextDouble()*300+35;
            Member[] set=new Member[Integer.bitCount(mask)];
            int j=0;
            for (int k=3;k>=0;k--) if ((mask&(1<<k))!=0)
                set[j++]=item(first+k,x+S[k]*dx,y+S[k]*dy,z+S[k]*dz);
            Cluster q=new AprilTagLocalization(mount).observe(45,set)[idx];
            check(q.mask==mask && q.percent==25*set.length && !q.fixedLandmark());
            check(q.includes(set[0].id) && !q.includes(100));
            if (set.length==1) check(!q.hasStickerCenter() && q.body==null && q.state==State.SINGLE);
            else {
                near(q.right,x); near(q.down,y); near(q.forward,z); near(q.rollDeg,Math.toDegrees(a));
                near(q.body.forwardCm,z+12); near(q.body.leftCm,-x); near(q.body.upCm,30-y);
                near(q.residualCm,0);
            }
        }
        AprilTagLocalization t=new AprilTagLocalization(null);
        check(t.observe(1,pair(0))[0].state==State.TRACKING);
        check(t.observe(41,pair(0))[0].state==State.TRACKING);
        check(t.observe(81,pair(0))[0].state==State.STABLE);
        check(t.observe(121,pair(5))[0].state==State.STABLE);
        check(t.observe(161,pair(10))[0].state==State.MOVING);
        check(t.observe(201,new Member[0])[0]==null);
        check(t.observe(241,pair(11))[0].state==State.REACQUIRE);
        check(t.observe(281,pair(11))[0].state==State.REACQUIRE);
        check(t.observe(321,pair(11))[0].state==State.STABLE);
        check(t.observe(521,pair(11))[0].state==State.REACQUIRE);
        check(t.observe(531,new Member[]{item(30,5,2,62),item(30,6,2,63)})==null);
        check(t.observe(561,new Member[]{item(45,0,0,0)})[3].state==State.NO_POSE);
        check(t.observe(591,new Member[]{item(43,0,0,45),item(42,0,0,44)})[3].state==State.GEOMETRY);
        check(t.observe(591,pair(11))==null && t.observe(602,new Member[]{null})==null);
        check(t.observe(621,new Member[]{item(32,1,0,-1)})==null);
    }

    public static void main(String[] args) {
        settings(); pixels(); decode(); time(); clusters();
        System.out.println("SeasonVisionTest PASS checks="+checks+" rays=4000 clusterTrials=3500 seed=0xBCC2603");
    }
}

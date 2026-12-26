package org.firstinspires.ftc.teamcode.vision;

import java.util.Arrays;
import static org.firstinspires.ftc.teamcode.vision.LimelightBalls.State.*;

public final class LimelightBallsTest {
    private static int checks;
    private static void check(boolean value) {
        if (!value) throw new AssertionError("check "+checks);
        checks++;
    }
    private static double[] sample(int seq) {
        return new double[]{7301,seq,-.5,.4,.12,.3,.8,.24};
    }
    private static double[] packet(int seq,int n) {
        double[] p=new double[32];
        p[0]=7401;
        p[1]=seq;
        p[2]=n;
        p[3]=640;
        p[4]=480;
        p[5]=1;
        if (n>0) {
            // Independent cv2.undistortPoints values with LL3A /cal-default.
            p[6]=14.399202623950409;
            p[7]=5.468471189875472;
        }
        for (int i=0;i<n;i++) {
            p[8+3*i]=i==0 ? -.5 : .3;
            p[9+3*i]=i==0 ? .4 : .8;
            p[10+3*i]=.12;
        }
        return p;
    }
    private static void inaccessible(Runnable read) {
        try { read.run(); throw new AssertionError("sample leaked"); }
        catch (IndexOutOfBoundsException expected) { checks++; }
    }
    private static void multiBall() {
        try { new LimelightBalls(1); throw new AssertionError("unexpected slot allowed"); }
        catch (IllegalArgumentException expected) { checks++; }
        LimelightBalls r=new LimelightBalls(0);
        check(r.read(0,9,1,0,1,2,true,packet(1,2))==WRONG_SLOT);
        check(r.read(0,0,1,0,1,2,true,packet(1,2))==WAIT_NEXT);
        check(r.count()==0 && r.diagnosticCount()==0 && !r.hasAngles());
        double[] all=packet(2,8);
        check(r.read(10,0,2,0,1,2,true,all)==DETECTED);
        check(r.protocol()==7401 && r.width()==640 && r.height()==480);
        check(r.hasAngles() && r.count()==8 && r.diagnosticCount()==8);
        Arrays.fill(all,0);
        check(r.x(0)==-.5 && r.y(7)==.8 && r.diameter(7)==.12);
        check(Math.abs(r.yaw(0)-14.399202624)<1e-8 && Math.abs(r.pitch(0)-5.46847119)<1e-8);
        check(Math.abs(r.yaw(7)+8.978877073)<1e-8 && Math.abs(r.pitch(7)+12.117042264)<1e-8);
        inaccessible(()->r.yaw(8));
        inaccessible(()->r.diagnosticPitch(-1));
        check(r.read(20,0,3,0,1,2,false,packet(3,0))==CLEAR);
        check(r.diagnosticCount()==0 && r.count()==0 && !r.hasAngles());
        inaccessible(()->r.diagnosticX(0));
        double[] wide=packet(4,1);
        wide[4]=360;
        wide[5]=wide[6]=wide[7]=0;
        check(r.read(30,0,4,0,1,2,true,wide)==DETECTED);
        check(!r.hasAngles() && Double.isNaN(r.yaw(0)) && Double.isNaN(r.pitch(0)));
        check(r.read(40,0,5,0,1,2,true,sample(5))==DETECTED);
        check(r.protocol()==7301 && r.width()==0 && r.height()==0 && !r.hasAngles());
        check(Double.isNaN(r.diagnosticYaw(0)) && Double.isNaN(r.diagnosticPitch(0)));
    }
    private static void diagnosticStream() {
        LimelightBalls r=new LimelightBalls(0);
        check(r.read(0,0,1,0,1,2,false,packet(1,4))==INVALID_TARGET);
        check(r.count()==0 && r.diagnosticCount()==0);
        check(r.read(20,0,2,0,1,2,false,packet(2,4))==INVALID_TARGET);
        check(r.count()==0 && r.diagnosticCount()==4 && r.sequence()==2 && r.hasAngles());
        check(r.diagnosticX(0)==-.5 && r.diagnosticY(0)==.4 && r.diagnosticDiameter(3)==.12);
        check(r.diagnosticYaw(0)>0 && r.diagnosticPitch(3)<0);
        inaccessible(()->r.x(0));
        inaccessible(()->r.yaw(0));
        check(r.read(40,0,2,0,1,2,false,packet(2,4))==REPEATED);
        check(r.diagnosticCount()==0 && r.protocol()==0 && !r.hasAngles());
        inaccessible(()->r.diagnosticYaw(0));
        check(r.read(240,0,3,0,1,2,false,packet(2,4))==FROZEN);
        check(r.read(260,0,1,0,1,2,false,packet(1,4))==OUT_OF_ORDER);
        check(r.read(280,0,4,218,1,2,false,packet(4,4))==STALE);
        check(r.count()==0 && r.diagnosticCount()==0);
        check(r.read(300,0,5,0,1,2,true,packet(5,4))==WAIT_NEXT);
        check(r.count()==0 && r.diagnosticCount()==0);
        check(r.read(320,0,6,0,1,2,true,packet(6,4))==DETECTED && r.count()==4);
        check(r.read(340,0,7,0,1,2,false,packet(7,3))==INVALID_TARGET);
        check(r.count()==0 && r.diagnosticCount()==3);
        check(r.read(360,0,8,0,1,2,false,packet(8,0))==CLEAR);
        check(r.count()==0 && r.diagnosticCount()==0);
    }
    private static void malformed() {
        LimelightBalls r=new LimelightBalls();
        check(r.read(0,9,1,0,0,0,true,packet(1,1))==WAIT_NEXT);
        for (int i=0;i<32;i++) {
            double[] bad=packet(2,1);
            bad[i]=Double.NaN;
            check(r.read(10,9,2,0,0,0,true,bad)==BAD_PACKET);
        }
        for (double[] change:new double[][]{
                {2,-1},{2,2},{2,.5},{2,9},{3,79},{3,640.25},{4,4097},{4,59},
                {5,0},{5,2},{6,14.46},{7,5.41},{8,-1.1},{9,0},{10,.51},{31,.1}}) {
            double[] bad=packet(2,1);
            bad[(int)change[0]]=change[1];
            check(r.read(10,9,2,0,0,0,true,bad)==BAD_PACKET);
        }
        double[] empty=packet(2,0);
        empty[6]=.01;
        check(r.read(10,9,2,0,0,0,true,empty)==BAD_PACKET);
        double[] wide=packet(2,1);
        wide[4]=360;
        wide[5]=0;
        check(r.read(10,9,2,0,0,0,true,wide)==BAD_PACKET);
        check(r.read(10,9,2,0,0,0,true,Arrays.copyOf(packet(2,0),8))==BAD_PACKET);
        check(r.sequence()==1 && r.count()==0 && r.diagnosticCount()==0);
        double[] rounded=packet(2,1);
        rounded[7]+=.049;
        check(r.read(10,9,2,0,0,0,true,rounded)==DETECTED);
    }
    private static void frames() {
        LimelightBalls r=new LimelightBalls();
        check(r.read(0,9,12,10,4,6,true,sample(6))==WAIT_NEXT && r.count()==0);
        double[] padded=Arrays.copyOf(sample(11),32);
        check(r.read(70,9,75,10,4,6,true,padded)==DETECTED && r.count()==2);
        check(r.x(0)==-.5 && r.y(0)==.4 && r.diameter(0)==.12);
        check(r.x(1)==.3 && r.y(1)==.8 && r.diameter(1)==.24);
        padded[2]=1;
        check(r.x(0)==-.5);
        check(r.read(100,9,75,0,0,1,true,sample(12))==REPEATED && r.count()==0);
        check(r.read(140,9,107,0,0,1,true,sample(11))==REPEATED);
        check(r.read(271,9,212,0,0,1,true,sample(11))==FROZEN);
        check(r.read(300,9,70,0,4,6,true,sample(12))==OUT_OF_ORDER);
        check(r.read(310,9,221,0,4,6,true,sample(10))==OUT_OF_ORDER);
        check(r.read(320,9,222,0,4,6,true,sample(12))==DETECTED);
        check(r.read(319,9,223,0,4,6,true,sample(13))==OUT_OF_ORDER);
        double[] one={7301,13,1,.5,.1,0,0,0};
        check(r.read(330,9,232,0,4,6,true,one)==DETECTED && r.count()==1);
        double[] empty={7301,14,0,0,0,0,0,0};
        check(r.read(350,9,252,0,4,6,false,empty)==CLEAR && r.count()==0);
        try { r.x(0); throw new AssertionError("leaked previous target"); }
        catch (IndexOutOfBoundsException expected) { checks++; }
        LimelightBalls wrap=new LimelightBalls();
        check(wrap.read(500,9,300,0,4,6,true,sample(1000000))==WAIT_NEXT);
        check(wrap.read(501,9,301,0,4,6,true,sample(1))==DETECTED);
        check(wrap.read(502,9,302,0,4,6,true,sample(999999))==OUT_OF_ORDER);
    }
    private static void faults() {
        LimelightBalls r=new LimelightBalls();
        double[] data=sample(1);
        check(r.read(0,0,1,1,1,1,true,data)==WRONG_SLOT);
        check(r.read(0,9,1,1,1,1,false,data)==INVALID_TARGET);
        check(r.read(0,9,1,-1,1,1,true,data)==STALE);
        check(r.read(0,9,1,0,-1,1,true,data)==STALE);
        check(r.read(0,9,1,0,1,-1,true,data)==STALE);
        check(r.read(0,9,1,200,10,11,true,data)==STALE);
        check(r.read(0,9,1,0,Double.NaN,2,true,data)==STALE);
        check(r.read(0,9,1,0,2,Double.POSITIVE_INFINITY,true,data)==STALE);
        for (double ts:new double[]{0,-.1,Double.NaN,Double.POSITIVE_INFINITY})
            check(r.read(0,9,ts,0,1,1,true,data)==BAD_PACKET);
        check(r.read(0,9,1,0,1,1,true,null)==BAD_PACKET);
        for (int size:new int[]{0,1,7,9,12,31,33})
            check(r.read(0,9,1,0,1,1,true,Arrays.copyOf(data,size))==BAD_PACKET);
        for (int i=0;i<32;i++) {
            double[] bad=Arrays.copyOf(data,32);
            bad[i]=Double.NaN;
            check(r.read(0,9,1,0,1,1,true,bad)==BAD_PACKET);
        }
        for (double[] bad:new double[][]{
                {7302,1,0,0,0,0,0,0},{7301,0,0,0,0,0,0,0},{7301,1.5,0,0,0,0,0,0},
                {7301,1000001,0,0,0,0,0,0},{7301,1,0,0,0,.1,.2,.3},
                {7301,1,1.01,.5,.2,0,0,0},{7301,1,.1,0,.2,0,0,0},
                {7301,1,.1,.1,.51,0,0,0},{7301,1,.1,.2,.3,.1,.1,0}})
            check(r.read(0,9,1,0,1,1,true,bad)==BAD_PACKET);
        check(r.sequence()==0 && r.count()==0);
        check(r.read(0,9,1,200,10,10,true,data)==WAIT_NEXT);
    }
    public static void main(String[] args) {
        frames();
        faults();
        multiBall();
        diagnosticStream();
        malformed();
        System.out.println("LimelightBallsTest PASS checks="+checks);
    }
}

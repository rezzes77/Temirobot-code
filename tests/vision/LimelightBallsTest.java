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
        System.out.println("LimelightBallsTest PASS checks="+checks);
    }
}

package tests;

import org.firstinspires.ftc.teamcode.vision.StreamMetrics;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.Random;

/** Independent timestamp queue and sorted reference distributions. */
public final class StreamMetricsTest {
    private static int checks;
    private static void ok(boolean good) { checks++; if (!good) throw new AssertionError("check "+checks); }
    private static void limits() {
        StreamMetrics m=new StreamMetrics();
        ok(m.lastSecond(0)==0 && m.meanHz()==0 && m.frames()==0 && m.worstGapMs(0)<0 && m.ageMs(95)<0);
        ok(!m.accept(-1,0,0,0) && !m.accept(0,1,1,0) && !m.accept(1000,501,0,0));
        ok(!m.accept(1000,20,21,0) && !m.accept(1000,20,0,21) && !m.accept(1000,20,Double.NaN,5));
        ok(!m.accept(1000,20,-1,0) && !m.accept(1000,20,1,Double.POSITIVE_INFINITY));
        for(int i=0;i<100;i++) {
            long at=1000+20*i;
            ok(m.accept(at,25,15.3,7.1));
            ok(!m.accept(at+19,30,0,0));
            ok(m.lastSecond(at)==Math.min(i+1,50));
        }
        ok(m.meanHz()==50 && m.frames()==100 && m.pipelineMs(95)==16 && m.parseMs(95)==8);
        ok(m.lastSecond(2980)==50 && m.lastSecond(3000)==49 && m.lastSecond(3979)==1);
        ok(m.lastSecond(3980)==0 && m.worstGapMs(3980)==1000 && m.lastSecond(2979)==0);
        ok(m.accept(4980,500,500,0) && m.worstGapMs(4980)==2000 && m.ageMs(100)==500);
        ok(m.ageMs(95)==25 && m.ageMs(0)<0 && m.ageMs(101)<0);
        ok(FrameGate.estimateAgeMs(10,5.2,7.2,3.3)==23);
        ok(FrameGate.estimateAgeMs(10,5.2,7.2,11.3)==24);
        ok(FrameGate.estimateAgeMs(-1,0,0,0)==-1);
        ok(FrameGate.estimateAgeMs(0,0,0,Double.NaN)==-1);
    }
    public static void main(String[] args) {
        limits();
        Random rng=new Random(76702026);
        ArrayDeque<Long> history=new ArrayDeque<>();
        StreamMetrics m=new StreamMetrics();
        int n=50_000;
        int[] a=new int[n],b=new int[n],c=new int[n];
        long t=1234,first=0,peak=0;
        for(int i=0;i<n;i++) {
            int dt=20+rng.nextInt(40)+(i%401==0?rng.nextInt(5000):0);
            t+=dt;
            if (i==0) first=t;
            else peak=Math.max(peak,dt);
            history.addLast(t);
            while(history.peekFirst()<=t-1000) history.removeFirst();
            double cl=5*rng.nextDouble(),tl=130*rng.nextDouble(),parse=10*rng.nextDouble();
            int receipt=rng.nextInt(40);
            long age=FrameGate.estimateAgeMs(receipt,cl,tl,parse);
            ok(m.accept(t,age,cl+tl,parse));
            a[i]=(int)Math.ceil((parse<receipt?receipt:parse)+cl+tl);
            b[i]=(int)Math.ceil(cl+tl);
            c[i]=(int)Math.ceil(parse);
            ok(age==a[i] && m.frames()==i+1 && m.lastSecond(t)==history.size() && m.worstGapMs(t)==peak);
        }
        Arrays.sort(a); Arrays.sort(b); Arrays.sort(c);
        for(int p=1;p<=100;p++) {
            int i=(int)Math.ceil(n*p/100.)-1;
            ok(m.ageMs(p)==a[i] && m.pipelineMs(p)==b[i] && m.parseMs(p)==c[i]);
        }
        ok(Math.abs(m.meanHz()-1000*(n-1.)/(t-first))<1e-10);
        System.out.println("StreamMetricsTest PASS samples="+n+" checks="+checks+" seed=76702026");
    }
}

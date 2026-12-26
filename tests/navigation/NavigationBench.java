package tests;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator.Fix;

/** Identical synthetic encoder, IMU and delayed fixed-stand samples for every algorithm. */
public final class NavigationBench {
    static final int SEED=411306, STEPS=1500, RUNS=144;
    static final double WIDTH=34;
    static final ThreadMXBean CPU=ManagementFactory.getThreadMXBean();
    enum Method { TIME_ONLY, ENCODERS, FUSED, LATE_AS_NOW, REWIND }

    /** Synthetic, purposely different from the estimator. Follows a rounded square test track. */
    static final class Trace {
        final double[] left=new double[STEPS],right=new double[STEPS],imu=new double[STEPS],
                command=new double[STEPS],rotation=new double[STEPS];
        final int[] stamp=new int[STEPS];
        final Pose2[] truth=new Pose2[STEPS],lab=new Pose2[STEPS];
        Trace(int seed) {
            Random r=new Random(seed);
            double x=110,y=95,h=.02*r.nextGaussian(),leftVelocity=0,rightVelocity=0;
            double biasL=1+.009*r.nextGaussian(),biasR=1+.009*r.nextGaussian();
            double drift=Math.toRadians(.04*r.nextGaussian()),scale=1+.05*r.nextGaussian();
            double slip=.012+.044*r.nextDouble(),track=WIDTH*(1+.012*r.nextGaussian());
            truth[0]=new Pose2(x,y,h);
            imu[0]=h;
            for (int i=1;i<STEPS;i++) {
                double phase=i%200;
                command[i]=phase<125 ? 43 : phase<180 ? 9 : 0;
                rotation[i]=phase>=125 && phase<180 ? Math.PI/(2*55*.02) : 0;
                leftVelocity+=.22*((command[i]-rotation[i]*WIDTH*.5)*scale-leftVelocity);
                rightVelocity+=.22*((command[i]+rotation[i]*WIDTH*.5)*scale-rightVelocity);
                double dl=.02*leftVelocity,dr=.02*rightVelocity;
                left[i]=dl*biasL+.008*r.nextGaussian();
                right[i]=dr*biasR+.008*r.nextGaussian();
                double ll=dl*(1-slip+.025*r.nextGaussian()),rr=dr*(1-slip+.025*r.nextGaussian());
                double ds=.5*(ll+rr),dtheta=(rr-ll)/track;
                if (Math.abs(dtheta)<1e-7) { x+=ds*Math.cos(h); y+=ds*Math.sin(h); }
                else {
                    x+=ds*(Math.sin(h+dtheta)-Math.sin(h))/dtheta;
                    y+=ds*(Math.cos(h)-Math.cos(h+dtheta))/dtheta;
                }
                h=Pose2.wrap(h+dtheta);
                truth[i]=new Pose2(x,y,h);
                imu[i]=Pose2.wrap(h+drift*i*.02+Math.toRadians(.4*r.nextGaussian()));
                if (i%230>=215 || r.nextDouble()<.02) imu[i]=Double.NaN;
                if (i%377==0) imu[i]=Pose2.wrap(h+1.4);
                if (i%14==0 && r.nextDouble()>.14) {
                    int arrive=i+6+r.nextInt(5);
                    if (arrive<STEPS) {
                        stamp[arrive]=i;
                        lab[arrive]=new Pose2(x+r.nextGaussian(),y+r.nextGaussian(),
                                h+Math.toRadians(1.4*r.nextGaussian()));
                    }
                }
            }
        }
    }

    static volatile double sink;
    static final class Result {
        final Method method;
        final double[] errors=new double[RUNS*(STEPS-1)];
        final double[] end=new double[RUNS];
        final Pose2[] trajectory=new Pose2[STEPS];
        long cpuNs,ns;
        int accepted,rejected,used;
        double squares;
        Result(Method m) {method=m;}

        void trial(Trace t,int run) {
            boolean fused=method!=Method.ENCODERS;
            boolean vision=method==Method.LATE_AS_NOW || method==Method.REWIND;
            PoseEstimator estimator=new PoseEstimator(new PoseEstimator.Model(WIDTH,150,fused?.21:0,120,vision?77:-1));
            estimator.reset(0,t.truth[0],t.imu[0]);
            trajectory[0]=t.truth[0];
            int good=0,bad=0;
            long cpuStart=CPU.getCurrentThreadCpuTime(),start=System.nanoTime();
            for (int i=1;i<STEPS;i++) {
                if (method==Method.TIME_ONLY) {
                    trajectory[i]=trajectory[i-1].advance(.02*t.command[i],.02*t.rotation[i]);
                } else {
                    long ms=i*20L;
                    estimator.predict(ms,t.left[i],t.right[i],t.imu[i]);
                    if (vision && t.lab[i]!=null) {
                        long capture=method==Method.REWIND ? t.stamp[i]*20L : ms;
                        Fix f=estimator.correct(ms,capture,77,true,t.lab[i],1,Math.toRadians(1.4));
                        if (f==Fix.ADDED) good++;
                        else bad++;
                    }
                    trajectory[i]=estimator.pose();
                }
            }
            long wall=System.nanoTime()-start,cpu=CPU.getCurrentThreadCpuTime()-cpuStart;
            sink+=trajectory[STEPS-1].x;
            if (run<0) return;
            cpuNs+=cpu; ns+=wall; accepted+=good; rejected+=bad;
            for (int i=1;i<STEPS;i++) {
                Pose2 p=trajectory[i];
                if (p==null) throw new AssertionError("unexpected lost pose "+method+" trial "+run);
                double error=p.to(t.truth[i].x,t.truth[i].y);
                squares+=error*error; errors[used++]=error;
                if (i==STEPS-1) end[run]=error;
            }
        }
        double rms() {return Math.sqrt(squares/used);}
        String row() {
            Arrays.sort(errors); Arrays.sort(end);
            return String.format(Locale.ROOT,"%s,%d,%d,%.5f,%.5f,%.5f,%.5f,%d,%d,%.1f,%.1f",
                    method,RUNS,used,rms(),errors[used/2],errors[(int)(used*.95)],end[(int)(RUNS*.95)],
                    accepted,rejected,cpuNs/(double)used,ns/(double)used);
        }
    }

    private static void course(Trace t,Result[] rows,String path) throws IOException {
        try (PrintWriter out=new PrintWriter(Files.newBufferedWriter(Paths.get(path),StandardCharsets.UTF_8))) {
            out.print("ms,x,y,theta");
            for (Result row:rows) out.print(","+row.method+"_x,"+row.method+"_y");
            out.println();
            for (int i=0;i<STEPS;i+=5) {
                Pose2 p=t.truth[i];
                out.printf(Locale.ROOT,"%d,%.3f,%.3f,%.4f",i*20,p.x,p.y,p.heading);
                for (Result row:rows) {
                    p=row.trajectory[i];
                    out.printf(Locale.ROOT,",%.3f,%.3f",p.x,p.y);
                }
                out.println();
            }
            if (out.checkError()) throw new IOException("route write");
        }
    }

    public static void main(String[] args) throws IOException {
        if (!CPU.isCurrentThreadCpuTimeSupported()) throw new AssertionError("JVM thread CPU unavailable");
        if (!CPU.isThreadCpuTimeEnabled()) CPU.setThreadCpuTimeEnabled(true);
        Result[] rows=new Result[Method.values().length];
        for (Method m:Method.values()) rows[m.ordinal()]=new Result(m);
        for (int seed=-40;seed<RUNS;seed++) {
            Trace t=new Trace(seed+SEED);
            for (int k=0;k<rows.length;k++) rows[Math.floorMod(k+seed,rows.length)].trial(t,seed);
            if (seed==0 && args.length>=2) course(t,rows,args[1]);
        }
        StringBuilder summary=new StringBuilder("method,runs,samples,rms_cm,median_cm,p95_cm,end_p95_cm,fix_ok,fix_rejected,cpu_ns,wall_ns\n");
        for (Result r:rows) summary.append(r.row()).append('\n');
        System.out.print(summary);
        if (!(rows[4].rms()<rows[3].rms() && rows[4].rms()<rows[2].rms()
                && rows[2].rms()<rows[1].rms() && rows[4].accepted>10000))
            throw new AssertionError("estimator regression");
        if (args.length>0) Files.write(Paths.get(args[0]),summary.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("NavigationBench PASS simulations per method="+RUNS+" seed="+SEED);
    }
}

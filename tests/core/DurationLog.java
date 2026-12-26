package tests;

import java.io.StringWriter;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Diagnostics;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.core.Timing;
import static tests.Rig.ok;

/** Run the production 54-column recorder against memory and audit the result after simulated STOP. */
final class DurationLog {
    private static final String RUN="SIM_DURATION", VERSION="BENCH";
    private static final java.lang.management.OperatingSystemMXBean OS=ManagementFactory.getOperatingSystemMXBean();
    private static final int[] OPTIONAL_NUMBERS={6,7,8,9,10,11,12,13,19,21,22,23,24,25,26,32,47,48,49,50,51,52,53};
    private final String phase;
    private final int limit;
    private final DurationStream camera;
    private final StringWriter sink=new StringWriter(256*1024);
    private final Timing timing=new Timing();
    private final Diagnostics stats=new Diagnostics(timing);
    private final Recorder writer;
    private final long[] dt=new long[6100],us=new long[6100];
    private long last=-1;
    int n,samples,rows;
    long gaps,max,worstWork;
    DurationLog(String phase,int limit,DurationStream camera,boolean paced) {
        this.phase=phase; this.limit=limit; this.camera=camera;
        writer=new Recorder(paced?256:2048,()->sink,stats);
    }
    private void sample(long now) {
        long cpu=OS instanceof com.sun.management.OperatingSystemMXBean?
            ((com.sun.management.OperatingSystemMXBean)OS).getProcessCpuTime()/1_000_000:-1;
        Runtime r=Runtime.getRuntime();
        stats.sample(now,cpu,r.totalMemory(),r.freeMemory(),r.maxMemory());
    }
    void offer(long now,long workNs,Inputs input,Command c,Controller control,OutputGuard guard) {
        timing.tick(now,limit); stats.complete(workNs);
        if (camera!=null) stats.camera(camera.seen,camera.filter.repeats,camera.filter.dropped,camera.filter.interruptions);
        if (stats.due(now)) sample(now);
        if (input!=null) writer.record(RUN,VERSION,phase,now,timing.interval(),input,c,control.lastStatus(),guard.reason);
        // Independent raw lists are deliberately local to the test. The Android loop uses histograms only.
        ok(last<0 || now>last,"time must advance");
        if (n>0) {
            long interval=now-last;
            dt[n-1]=interval;
            if (interval>limit) gaps++;
            max=Math.max(max,interval);
        }
        us[n]=(workNs+999)/1000;
        worstWork=Math.max(worstWork,us[n]);
        n++;
        last=now;
    }
    private static long value(String[] f,int col) { return Long.parseLong(f[col]); }
    private static long pct(long[] sorted,int count,int percent) {
        return count==0 ? 0 : sorted[(count*percent+99)/100-1];
    }
    private void examine(String text,OutputGuard guard) {
        Arrays.sort(dt,0,Math.max(0,n-1)); Arrays.sort(us,0,n);
        String[] table=text.split("\n");
        ok(table[0].trim().equals(Recorder.HEADER+Diagnostics.COLUMNS) && table.length>1,"recorder header");
        rows=table.length-1;
        long cursor=-1,loop=-1,priorPicks=0,priorFeeds=0,priorFrames=0;
        for (int k=1;k<table.length;k++) {
            String[] f=table[k].trim().split(",",-1);
            ok(f.length==54 && RUN.equals(f[0]) && VERSION.equals(f[1]) && phase.equals(f[2]),"54 column identity");
            long t=value(f,3);
            boolean end=k==table.length-1;
            ok(t>=0 && (t>cursor || (end && t==cursor)) && "CLOSED".equals(f[4])==end,"csv order");
            cursor=t;
            if (f[4].isEmpty() || ((end || f[4].startsWith("HALT_")) && f[5].isEmpty())
                    || f[17].isEmpty() || f[18].isEmpty())
                throw new AssertionError("state labels "+table[k]);
            for (int j:OPTIONAL_NUMBERS)
                if (!f[j].isEmpty()) ok(Double.isFinite(Double.parseDouble(f[j])),"nonfinite sample");
            ok(f[6].isEmpty()==f[7].isEmpty() && (f[6].isEmpty() ||
                    value(f,6)>=0 && value(f,6)<=value(f,7) && value(f,7)<=4),"inventory range");
            ok(value(f,14)>=0 && value(f,15)>=priorPicks && value(f,16)>=priorFeeds,"attempt counters");
            priorPicks=value(f,15); priorFeeds=value(f,16);
            if (camera!=null) {
                ok(f[8].isEmpty() && f[9].isEmpty() && f[10].isEmpty() && f[11].isEmpty(),"inferred feedback");
                if (!f[13].isEmpty()) {
                    ok(value(f,13)>=25 && value(f,13)<camera.filter.maxAgeMs,"stale display");
                    if (camera.tags) ok(f[19].isEmpty() && f[20].isEmpty() && value(f,25)==4 &&
                            value(f,26)>=30 && value(f,26)<=42,"tag fields");
                    else ok(value(f,19)==2 && "POLLEN".equals(f[20]) && Double.parseDouble(f[23])>=.5 &&
                            f[25].isEmpty() && f[26].isEmpty(),"color fields");
                } else ok(f[19].isEmpty() && f[20].isEmpty() && f[25].isEmpty() && f[26].isEmpty(),"ghost target");
            }
            for (int j=27;j<=31;j++) ok(Math.abs(Double.parseDouble(f[j]))<=1,"motor range");
            ok(f[32].isEmpty() || Math.abs(Double.parseDouble(f[32])-.5)<=.5,"gate range");
            double left=Double.parseDouble(f[33]),right=Double.parseDouble(f[34]);
            ok("off".equals(f[35])?left==0 && right==0:"power".equals(f[35])?
                Math.abs(left)<=1 && Math.abs(right)<=1:"tps".equals(f[35]) && Double.isFinite(left+right),"roller units");
            ok(value(f,36)>=0 && value(f,36)<=1 && value(f,37)==0 && value(f,38)==0,"armed/zero/drop");
            if (!f[39].isEmpty()) {
                samples++;
                ok(value(f,39)>=loop && value(f,39)<=n && value(f,40)<=value(f,41) && value(f,41)<=value(f,42)
                    && value(f,42)<=value(f,43) && value(f,44)<=gaps && value(f,45)<=value(f,46),"timing sample");
                ok((f[47].isEmpty() || value(f,47)>=0) && value(f,48)>=0 && value(f,48)<=value(f,49),"resources");
                loop=value(f,39);
                if (camera!=null) {
                    ok(value(f,50)>=priorFrames && value(f,51)>=0 && value(f,52)>=0 && value(f,53)>=0,"frames");
                    priorFrames=value(f,50);
                } else for (int j=50;j<54;j++) ok(f[j].isEmpty(),"no LL counters");
            } else for (int j=40;j<54;j++) ok(f[j].isEmpty(),"partial snapshot");
            if (!end) continue;
            ok(guard.reason.equals(f[5]) && f[32].isEmpty() && "off".equals(f[35]),"csv closure");
            for (int j=27;j<=38;j++) if (j!=32 && j!=35) ok(Double.parseDouble(f[j])==0,"nonzero end vector");
            ok(value(f,39)==n && value(f,43)==max && value(f,44)==gaps && value(f,46)==worstWork,"terminal timing");
            for (int i=0;i<3;i++) {
                int percent=i==0?50:i==1?95:99;
                ok(value(f,40+i)==Math.min(1000,pct(dt,n-1,percent)),"period vs reference");
            }
            long goal=pct(us,n,95);
            long predicted=goal<=1000?goal:Math.min(101000,(goal+99)/100*100);
            ok(value(f,45)==Math.min(worstWork,predicted),"work vs reference");
            if (camera!=null) ok(value(f,50)==camera.seen && value(f,51)==camera.filter.repeats &&
                    value(f,52)==camera.filter.dropped && value(f,53)==camera.filter.interruptions,"camera vs record");
        }
    }
    void finish(long now,Controller control,OutputGuard guard) throws InterruptedException {
        try {
            ok(guard.latched() && guard.zeroFailures==0,"mock output was not stopped");
            sample(now);
            writer.finish(RUN,VERSION,phase,now,control.lastStatus(),guard.reason,guard.zeroFailures);
            ok(writer.await(2000) && !writer.failed() && writer.dropped==0,"writer stalled or lost rows");
            examine(sink.toString(),guard);
        } finally { writer.close(); }
    }
}

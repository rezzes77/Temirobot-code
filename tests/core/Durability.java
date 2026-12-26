package tests;

import java.io.StringWriter;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.core.Session;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import tests.MatchTest.Fault;
import static tests.Rig.ok;

/**
 * Desktop-only, bounded heap, synthetic feedback. --paced uses a monotonic clock,
 * including live lease checks at every mock output. --fast is deterministic CI.
 * No Android classes, sockets, physical device, file I/O or user controls.
 */
public final class Durability {
    private static final int STEP=20;
    private static final long MS=1_000_000L;
    private static final Fault[] AUTO={Fault.NONE,Fault.NO_EXIT,Fault.BLANK,
        Fault.FROZEN_NEAR,Fault.LOST_POSE,Fault.STALLED};
    private enum Event { TIMEOUT, DISCONNECT, GAP, TIMEOUT_2, STOP, LINK }

    /** Histogram in microseconds. The last bin represents all times >= 50 ms. */
    private static final class Measure {
        private final int[] us=new int[50_001];
        private long max,count,slow;
        void add(long ns) {
            ok(ns>=0,"non-monotone clock");
            us[(int)Math.min(us.length-1,(ns+999)/1000)]++;
            max=Math.max(ns,max); count++;
            if (ns>=STEP*MS) slow++;
        }
        long quantile(int percent) {
            long rank=(count*percent+99)/100;
            for (int n=0;n<us.length;n++) if ((rank-=us[n])<=0) return n;
            throw new AssertionError("empty histogram");
        }
        String report() {
            return count+"/"+quantile(50)+"/"+quantile(95)+"/"+quantile(99)+"/"+((max+999)/1000)+"/"+slow;
        }
    }

    private final boolean paced;
    private final long wallLimit;
    private long lateSlots,forcedSlots,maxHeapUsed;
    private final Measure workAuto=new Measure(),workTele=new Measure(),wake=new Measure();
    private long rows,accepted,breaks,cycles,driving,simulatedOpens,enters,exits;
    private long coldHalts;
    private final Runtime runtime=Runtime.getRuntime();
    private Durability(boolean paced,long wallLimit) {
        this.paced=paced; this.wallLimit=wallLimit;
    }
    private long heap() {
        long n=runtime.totalMemory()-runtime.freeMemory();
        maxHeapUsed=Math.max(maxHeapUsed,n);
        return n;
    }

    private final class Slots implements LongSupplier {
        final long origin=System.nanoTime();
        int next,now,previous;
        @Override public long getAsLong() {
            return paced ? (System.nanoTime()-origin)/MS : now;
        }
        void until(int ms) throws InterruptedException {
            if (!paced) { now=ms; return; }
            long delay;
            while ((delay=origin+ms*MS-System.nanoTime())>0) {
                if (Thread.interrupted() || System.currentTimeMillis()>=wallLimit)
                    throw new InterruptedException("wall time limit or operator interrupt");
                LockSupport.parkNanos(Math.min(delay,500*MS));
            }
            if (System.currentTimeMillis()>=wallLimit) throw new InterruptedException("wall time limit");
            now=Math.toIntExact(getAsLong());
        }
        int step() throws InterruptedException {
            previous=now;
            until(next);
            if (paced) wake.add(Math.max(0,System.nanoTime()-origin-next*MS));
            // Never deliver a burst of missed ticks.
            int skipped=Math.max(0,(now-next)/STEP);
            lateSlots+=skipped;
            next+=(1+skipped)*STEP;
            if (next%500==0) heap();
            return now;
        }
        void gap() { next+=STEP*7; forcedSlots+=7; }
    }
    private final class Record {
        private final String phase;
        private final StringWriter sink=new StringWriter(16_384);
        private final Recorder writer=new Recorder(paced?256:2048,()->sink);
        Record(String phase) { this.phase=phase; }
        void offer(Slots s,Inputs input,Command c,Controller control,OutputGuard guard) {
            writer.record("SIM","DURATION",phase,s.now,s.now-s.previous,input,c,control.lastStatus(),guard.reason);
            cycles++;
        }
        void finish(Slots s,Controller control,OutputGuard guard) throws InterruptedException {
            ok(guard.latched() && guard.zeroFailures==0,"mock output was not stopped");
            writer.finish("SIM","DURATION",phase,s.getAsLong(),control.lastStatus(),guard.reason,guard.zeroFailures);
            ok(writer.await(2000) && !writer.failed() && writer.dropped==0,"writer stalled or lost rows");
            String text=sink.toString().trim();
            ok(text.startsWith(Recorder.HEADER) && text.indexOf(",CLOSED,")>=0,"missing terminal row");
            String[] end=text.substring(text.lastIndexOf('\n')+1).split(",",-1);
            ok(end.length==39 && "CLOSED".equals(end[4]) && guard.reason.equals(end[5])
                && end[32].isEmpty() && "off".equals(end[35]),"csv closure");
            for (int j=27;j<=38;j++) if (j!=32 && j!=35) ok(Double.parseDouble(end[j])==0,"nonzero end vector");
            rows+=text.chars().filter(ch->ch=='\n').count();
        }
    }

    private String auto(int n) throws InterruptedException {
        Fault fault=AUTO[n%AUTO.length];
        Profile p=Rig.robot();
        if ((n/3)%2!=0) p.alliance=Profile.Alliance.BLUE;
        Profile.Plan plan=fault==Fault.STALLED || fault==Fault.LOST_POSE
                ? Profile.Plan.LEAVE_PARK : Profile.Plan.CYCLE_PARK;
        MatchTest.Run rig=new MatchTest.Run(p,plan,fault);
        Rig r=rig.r;
        r.traceIo=false;
        r.session=new Session(r,r.control,r.guard);
        Record log=new Record("AUTO");
        Slots s=new Slots();
        r.liveClock=s;
        try {
            while (true) {
                int t=s.step();
                long start=System.nanoTime();
                Command c=rig.tick(t,t-s.previous);
                log.offer(s,r.provided,c,r.control,r.guard);
                workAuto.add(System.nanoTime()-start);
                ok(c.halt || (t<MatchTimer.AUTO_MS-p.stopMarginMs && c.expiresMs<=MatchTimer.AUTO_MS-p.stopMarginMs),
                    "late auto lease");
                if (c.halt) break;
            }
        } finally {
            r.session.close();
            log.finish(s,r.control,r.guard);
        }
        int finish=s.now;
        ok(r.off() && r.released && !rig.firstHalt.isEmpty(),"AUTO idle");
        if (fault==Fault.NONE && (!rig.firstHalt.startsWith("ROUTE_COMPLETE") || r.opens!=2)) {
            coldHalts++;
            ok(paced,"nominal AUTO");
        }
        if (fault==Fault.BLANK || plan==Profile.Plan.LEAVE_PARK) ok(r.opens==0,"unseen shot");
        enters+=r.control.lastStatus().collected;
        exits+=r.control.lastStatus().released;
        // This delay models the field schedule. Only an independent test instance starts TELEOP.
        s.until(MatchTimer.AUTO_MS);
        int writes=r.writes;
        ok(!MatchTimer.allowsMotion(MatchTimer.AUTO_MS,true) && !MatchTimer.allowsMotion(MatchTimer.AUTO_MS,false),
            "transition permits movement");
        s.until(MatchTimer.DRIVER_START);
        ok(r.off() && writes==r.writes && r.session.tick(s.now).halt,"activity during transition");
        return fault+"/"+rig.firstHalt+"/"+finish;
    }

    /** Synthetic input stream at 25 Hz. Every block has three recoveries. */
    private static final class Camera {
        final FrameGate filter=new FrameGate(1,125);
        FrameGate.State last;
        ColorDetections sample(int t) {
            int u=t%10_000;
            if (u>=1_600 && u<2_000) {
                last=filter.reject(FrameGate.State.OFFLINE);
                return null;
            }
            int seq=(u>=3_000 && u<3_400 ? t-u+3_000 : t)/40+1;
            last=filter.check(t,1,seq*40,seq,u>=7_600 && u<8_000 ? 300 : 10,9,6,2);
            if (last!=FrameGate.State.FRESH) return null;
            double[] frame={7602,seq,2,1,.35+.10*Math.sin(t*.001),.66,.11,.93,
                            320,240,1,0,1,2,0,0,3,.82,.32,.03,.81,0,0,0,0,0,0,0,0,0,0,-seq};
            ColorDetections items=ColorDetections.decode(frame,filter.captureMs,CameraGeometry.LL3A_REFERENCE);
            ok(items!=null && items.visible()==2 && t-items.at(0).captureMs==25,"packet");
            return items;
        }
    }

    /** Time windows are wide enough for ordinary host scheduling jitter. */
    private Command drive(int t,Event event,DuoTest rig) {
        int u=t%10_000;
        String one="",two="";
        if (u<100) two="B";
        else if (u>=260 && u<380) one=two="A";
        else if (u>=820 && u<920) two="D";
        else if (u>=1_100 && u<1_300) one="R";
        else if (u>=1_300 && u<3_500) {
            one=u<2_500?"RF":"RFT";
            if (u>=1_500 && u<2_600) two="R";
        } else if (u>=3_960 && u<4_060) two=">";
        else if (u>=4_240 && u<4_360) two="D";
        else if (u>=4_600 && u<4_960) { one="A"; if (u>=4_800) two="U"; }
        else if (u>=5_300 && u<6_940) {
            one="A";
            if (u>=5_500) two=u>=6_280 && u<6_600 ? "YX" : "Y";
        } else if (u>=7_400 && u<7_500) two="<";
        else if (u>=7_700 && u<7_800) two="D";
        else if (u>=8_100 && u<8_260) one="R";
        else if (u>=8_260) one="RF";
        if (t>=118_700) {
            if (event==Event.DISCONNECT) two="?";
            if (event==Event.LINK) rig.link=false;
            if (event==Event.STOP) rig.stop=true;
        }
        rig.now=t;
        Command c=rig.run(one,two);
        if (rig.power[0]!=0) driving++;
        return c;
    }
    private String tele(int n) throws InterruptedException {
        Event event=Event.values()[n%Event.values().length];
        Camera camera=new Camera();
        DuoTest r=new DuoTest();
        Record log=new Record("TELEOP");
        Slots s=new Slots();
        r.liveClock=s;
        boolean injected=false;
        try {
            while (true) {
                if (event==Event.GAP && s.next>=118_700 && !injected) { s.gap(); injected=true; }
                int t=s.step();
                long start=System.nanoTime();
                r.detections=camera.sample(t);
                Command c=drive(t,event,r);
                r.in.cameraNote=camera.last.name();
                if (r.detections!=null) r.in.cameraAgeMs=t-camera.filter.captureMs;
                log.offer(s,r.in,c,r.control,r.guard);
                workTele.add(System.nanoTime()-start);
                if (c.halt) {
                    ok(c.quiet(),"halt active");
                    break;
                }
                ok(t<MatchTimer.TELEOP_MS-r.p.stopMarginMs && c.expiresMs<=MatchTimer.TELEOP_MS-r.p.stopMarginMs,
                    "late TELEOP lease");
                if (t%10_000>=1_600 && t%10_000<2_000) ok(r.detections==null,"USB stale");
            }
        } finally {
            r.close();
            log.finish(s,r.control,r.guard);
        }
        int finish=s.now;
        String expected=event==Event.LINK?"LINK":event==Event.STOP?"STOP":
            event==Event.DISCONNECT?"DUO_PAD_LOST":"DEADLINE_OR_GAP";
        boolean byTime=event==Event.TIMEOUT || event==Event.TIMEOUT_2;
        if (finish<(byTime?119_500:118_700) || !expected.equals(r.guard.reason)) {
            coldHalts++;
            ok(paced && Arrays.asList("DEADLINE_OR_GAP","STALE_OR_STOP","INIT_EXPIRED","STOP_AFTER_WRITE")
                    .contains(r.guard.reason),"unexpected halt "+r.guard.reason+" @" +finish);
        }
        if (!paced) {
            ok(r.opens==12 && r.homes==24,"explicit strokes "+r.homes+"/"+r.opens);
            // A controller gap also makes the last camera observation too old.
            ok(camera.filter.interruptions==(event==Event.GAP?37:36),"synthetic outages "+camera.filter.interruptions);
        }
        accepted+=camera.filter.accepted;
        breaks+=camera.filter.interruptions;
        simulatedOpens+=r.opens;
        int writes=r.writes;
        s.until(MatchTimer.TELEOP_MS);
        ok(writes==r.writes && r.released==1,"post-teleop writes");
        return event+"/"+r.guard.reason+"/"+finish+"/"+r.opens+"/"+camera.filter.interruptions;
    }

    private static long cpu() {
        java.lang.management.OperatingSystemMXBean os=ManagementFactory.getOperatingSystemMXBean();
        return os instanceof com.sun.management.OperatingSystemMXBean
                ? ((com.sun.management.OperatingSystemMXBean)os).getProcessCpuTime() : -1;
    }
    private void run(int count) throws InterruptedException {
        long startCpu=cpu(),start=System.nanoTime();
        System.out.printf(Locale.ROOT,"Durability start=%s paced=%s matches=%d step=%dms heapLimit=%d%n",
            Instant.now(),paced,count,STEP,runtime.maxMemory());
        for (int match=0;match<count;match++) {
            String a=auto(match),d=tele(match);
            System.out.printf(Locale.ROOT,"round=%d auto=%s tele=%s skipped=%d forced=%d heap=%d at=%s%n",
                    match+1,a,d,lateSlots,forcedSlots,heap(),Instant.now());
        }
        long gc=0,gcMs=0;
        for (GarbageCollectorMXBean pool:ManagementFactory.getGarbageCollectorMXBeans()) {
            gc+=pool.getCollectionCount(); gcMs+=pool.getCollectionTime();
        }
        long wall=System.nanoTime()-start,cpuNs=cpu()-startCpu;
        ok(rows>0 && (!paced || wall>=count*(long)MatchTimer.END_MS*MS),"wall time or recorder");
        ok(Thread.getAllStackTraces().keySet().stream().noneMatch(t->"Temirobot-log".equals(t.getName()) && t.isAlive()),
                "writer left running");
        System.out.printf(Locale.ROOT,"us=n/p50/p95/p99/max/over20ms auto=%s tele=%s wake=%s%n",
                workAuto.report(),workTele.report(),wake.report());
        System.out.printf(Locale.ROOT,"wall_s=%.3f cpu_s=%.3f cpuOneCore=%.3f%% peakSampleHeap=%d gc=%d gc_ms=%d%n",
                wall*1e-9,cpuNs*1e-9,startCpu<0?-1:100.0*cpuNs/wall,maxHeapUsed,gc,gcMs);
        System.out.printf(Locale.ROOT,"Durability PASS matches=%d cycles=%d drive=%d checks=%d rows=%d fresh=%d outages=%d"
                +" autoEntry=%d autoExit=%d manualOpen=%d skipped=%d forced=%d offSchedule=%d%n",
                count,cycles,driving,Rig.checks,rows,accepted,breaks,enters,exits,simulatedOpens,lateSlots,forcedSlots,coldHalts);
    }
    public static void main(String[] args) throws InterruptedException {
        if (args.length<2 || args.length>3 || !("--fast".equals(args[0]) || "--paced".equals(args[0])))
            throw new IllegalArgumentException("--fast|--paced matches [UTC-stop]");
        int count=Integer.parseInt(args[1]);
        if (count<1 || count>1000) throw new IllegalArgumentException("matches");
        new Durability("--paced".equals(args[0]),args.length==3 ? Instant.parse(args[2]).toEpochMilli() : Long.MAX_VALUE)
                .run(count);
    }
}

package tests;

import org.firstinspires.ftc.teamcode.config.*;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.*;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import java.util.*;
import static tests.Rig.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Replay a failed match by seed, e.g. Soak 1 20261226. No wall-clock delays. */
public final class Soak {
    private static long ticks, maxNs, dtMax, firstSlowSeed;
    private static int slowAt;
    private static long seed;
    private static Rig active;
    private static final ArrayDeque<String> trace=new ArrayDeque<>();
    private static final Map<String,Integer> reasons=new TreeMap<>();
    private static int shots, good;
    private static final String HEADER="seed,phase,ms,dt,state,reason,fl,fr,bl,br,intake,left,right,gate,low,high";
    private static PrintWriter recording;

    static void track(int t,int dt,long began,Command c) {
        long ns=System.nanoTime()-began;
        if (ns>maxNs) { maxNs=ns;firstSlowSeed=seed;slowAt=t; }
        dtMax=Math.max(dtMax,dt);
        ticks++;
        if (recording!=null || c.mech.feeding || c.halt && (t%200==0) || t%500==0) {
            String line=seed+","+active.mode+","+t+","+dt+","+c.state+","+c.reason+","
                +c.wheels[0]+","+c.wheels[1]+","+c.wheels[2]+","+c.wheels[3]+","
                +c.mech.intake+","+c.mech.leftTps+","+c.mech.rightTps+","+c.mech.gate+","
                +c.mech.low+","+c.mech.high;
            if(recording!=null)recording.println(line);
            trace.addLast(line); if(trace.size()>20)trace.removeFirst();
        }
    }
    static void run(long number) {
        seed=number; trace.clear();
        Random random=new Random(seed);
        Profile p=robot();
        if (random.nextBoolean())p.alliance=Alliance.BLUE;
        Plan plan=Plan.values()[random.nextInt(4)];
        // Preserve the original seed population through STOP. Added scenarios also run in MatchTest.
        MatchTest.Fault f=random.nextInt(3)==0 ? MatchTest.Fault.values()[random.nextInt(1+MatchTest.Fault.STOP.ordinal())] :
                MatchTest.Fault.NONE;
        if (recording!=null) System.out.println(seed+" "+p.alliance+" "+plan+" "+f);
        MatchTest.Run auto=new MatchTest.Run(p,plan,f);
        active=auto.r; active.traceIo=false;
        int dt=0; boolean stop=false;
        for (int t=0;;) {
            if(f==MatchTest.Fault.STOP && t>=400) auto.stopTime=t;
            long began=System.nanoTime();
            Command c=auto.tick(t,dt);
            track(t,dt,began,c);
            if(stop || t>=29500)ok(c.quiet() && active.off(),"auto after cutoff");
            stop|=c.halt;
            if(t==30000)break;
            dt=Math.min(30000-t, f==MatchTest.Fault.JUMP && t>=350 && t<400 ? 180 : 12+random.nextInt(19));
            t+=dt;
        }
        shots+=auto.delivered;
        if(auto.firstHalt.startsWith("ROUTE_COMPLETE"))good++;
        reasons.merge(auto.firstHalt,1,Integer::sum);
        // Independent TELEOP with unknown remainder. Both sticks, jerky triggers, occasional lost reports.
        p.layout=Layout.values()[1+random.nextInt(3)]; p.visualPickup=true;
        Mode mode=seed%10==0 ? Mode.DRY : Mode.TELEOP;
        active=new Rig(p,mode,Plan.HOLD); active.traceIo=false;
        int event=0, lost=seed%8==0 ? random.nextInt(120000) : 120001;
        double x=0,y=0,turn=0;
        boolean lastHalt=false;
        dt=0;
        for(int t=0;;) {
            Inputs i=input(t);
            if(t>0 && random.nextInt(8)==0) {
                event=random.nextInt(18);
                x=event<9?random.nextDouble()*2-1:0;
                y=event<9?random.nextDouble()*2-1:0;
                turn=event<9?random.nextDouble()*2-1:0;
            }
            Inputs.Pad g=i.driver;
            g.forward=x;g.strafe=y;g.turn=turn;
            g.a=event==1 || event==9; g.b=event==11;
            g.lt=random.nextDouble();g.y=event==12 || event==13;g.x=event==13 || event==3;
            g.up=event==16;g.down=event==14;
            g.rb=event==5 || event==10;g.lb=event==7 || event==5;g.right=g.rb;
            if(t<120 || event==17)g.lt=0;
            i.stationary=x==0 && y==0 && turn==0;
            i.observer.x=i.observer.y=true; i.observer.linked=random.nextBoolean();
            if(t>=lost)i.link=false;
            i.vision=g.rb?pollen(t,true):hive(t,p.alliance,random.nextDouble()*20-10);
            if(random.nextInt(12)==0)i.vision=VisionSample.none();
            if(random.nextInt(60)==0)i.vision=hive(t-200,p.alliance,5);
            if(g.y) {
                i.sensors.leftTps=1000; i.sensors.rightTps=900;
                i.sensors.leftTicks=t;i.sensors.rightTicks=(int)Math.round(t*.9);
            }
            long began=System.nanoTime();
            Command c=active.step(t,i);
            track(t,dt,began,c);
            ok(c.mech.gate==null && active.positions==0,"no confirmed preload");
            if(g.b || lastHalt || !i.link || t>=119500)ok(c.quiet(),"stale teleop");
            if(c.tracking && !c.halt)ok(i.vision.timeMs>0 && t-i.vision.timeMs<p.camera.maxAgeMs,"expired");
            lastHalt|=c.halt;
            if(t==120000)break;
            dt=Math.min(120000-t,10+random.nextInt(26));t+=dt;
        }
        ok(active.off(),"tele end");
    }
    public static void main(String[] args) throws Exception {
        int count=args.length>0 ? Integer.parseInt(args[0]):1000;
        long initial=args.length>1 ? Long.parseLong(args[1]):20261226L;
        if(count<1)throw new IllegalArgumentException("count");
        long begin=System.nanoTime();
        if(args.length>2) {
            recording=new PrintWriter(Files.newBufferedWriter(Paths.get(args[2]),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW));
            recording.println(HEADER);
        }
        try {
            for(int n=0;n<count;n++)run(initial+n);
        } catch(Throwable e) {
            System.err.println("FAIL profile=SIM schema=T1 replay: ./tools/verify.sh stress 1 "+seed);
            System.err.println(HEADER);
            for(String line:trace)System.err.println(line);
            throw e;
        } finally { if(recording!=null)recording.close(); }
        System.out.printf(Locale.ROOT,"Soak PASS matches=%d (30+120s) seeds=%d..%d ticks=%d checks=%d elapsed_s=%.3f%n",
                count,initial,initial+count-1,ticks,checks,(System.nanoTime()-begin)*1e-9);
        System.out.printf(Locale.ROOT,"Mac worst simulated step %.3f ms seed=%d at_ms=%d max_input_gap=%d ms%n",
                maxNs*1e-6,firstSlowSeed,slowAt,dtMax);
        System.out.println("Auto terminal conditions (faults deliberately injected) "+reasons);
        System.out.println("Route complete="+good+" synthetic stroke starts="+shots+"; no field measurements.");
    }
}

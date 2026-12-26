package tests;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Random;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Diagnostics;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.core.Timing;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import static tests.Rig.ok;

/** The entire example, including its CPU/heap values, is simulated. Never a field measurement. */
public final class DiagnosticsTest {
    private static final long MIB=1L<<20;
    private static final String TAG="SIM_HEALTH", PROFILE="T5-duo-synthetic";
    private static String simulate() throws InterruptedException {
        StringWriter contents=new StringWriter();
        Timing periods=new Timing();
        Diagnostics stats=new Diagnostics(periods);
        Recorder log=new Recorder(512,()->contents,stats);
        DuoTest rig=new DuoTest();
        long t=0,cpu=350;
        int fresh=0,rejected=0,repeats=0,lost=0;
        for (int tick=0;tick<=800;tick++) {
            boolean offline=tick>=360 && tick<430;
            if (tick==360) lost++;
            if (offline) rejected++;
            else if (tick%2==0) fresh++;
            else repeats++;
            int period=tick==0?0:tick==800?160:tick==325?90:tick%11==0?25:tick%5==0?17:20;
            t+=period;
            periods.tick(t,120);
            rig.now=t;
            boolean slow=tick>=280 && tick<=370;
            cpu+=slow?26:tick%3==0?5:7;
            rig.detections=null;
            if (!offline && tick<360) {
                double[] packet={7602,fresh,1,2,.3+tick*.00085,.5,.07,.95,320,240,0,1,0,1,0,0,
                    0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,-fresh};
                rig.detections=ColorDetections.decode(packet,Math.max(0,t-30),CameraGeometry.LL3A_REFERENCE);
            }
            String one=tick==9?"A":tick>=60 && tick<70?"R":tick>=70 && tick<740?(tick<300?"RF":"RFT"):"";
            String two=tick==9?"A":tick==40?"D":tick>=250 && tick<301?"R":"";
            Command c=rig.run(one,two);
            ok(c.halt==(tick==800),"unexpected stop "+tick+" "+c.reason);
            stats.complete(tick==325?82_000_000:(long)(slow?15_100:1200+tick%750)*1000L);
            if (rig.loop.latest!=null) {
                stats.camera(fresh,repeats,rejected,lost);
                Inputs i=rig.in;
                i.cameraNote=offline?"USB":tick<360?"COLORS":"CLEAR";
                i.cameraAgeMs=offline?-1:Math.min(t,30+tick%2*period);
                if (stats.due(t)) stats.sample(t,cpu,96*MIB,(57-tick%24)*MIB,128*MIB);
                log.record(TAG,PROFILE,"TELEOP",t,period,i,c,rig.control.lastStatus(),rig.guard.reason);
            }
        }
        rig.close();
        stats.sample(t,cpu,96*MIB,55*MIB,128*MIB);
        log.finish(TAG,PROFILE,"TELEOP",t,rig.control.lastStatus(),rig.guard.reason,rig.guard.zeroFailures);
        ok(log.await(2000) && !log.failed() && log.dropped==0,"recording");
        String text=contents.toString().replace("\r\n","\n");
        String[] lines=text.trim().split("\n");
        int snapshots=0;
        for(int j=0;j<lines.length;j++) {
            String[] columns=lines[j].split(",",-1);
            ok(columns.length==54,"health width");
            if(j==0) continue;
            if (columns[39].isEmpty()) {
                for(int k=40;k<54;k++) ok(columns[k].isEmpty(),"partial metrics");
            } else snapshots++;
        }
        String[] end=lines[lines.length-1].split(",",-1);
        ok("CLOSED".equals(end[4]) && "DEADLINE_OR_GAP".equals(end[5]),"closed");
        ok(end[39].equals("801") && end[43].equals("160") && end[44].equals("1"),"lost peak");
        ok(end[46].equals("82000") && end[53].equals("1") && snapshots>=16,"metrics");
        return text;
    }
    private static void bins() {
        Random rand=new Random(293019);
        for(int trial=0;trial<500;trial++) {
            Diagnostics d=new Diagnostics(new Timing());
            int[] us=new int[1+rand.nextInt(2000)];
            for(int i=0;i<us.length;i++) {
                us[i]=rand.nextInt(trial%2==0?1000:100000)+1;
                d.complete((long)us[i]*1000-rand.nextInt(1000));
            }
            Arrays.sort(us);
            int exact=us[(us.length*95+99)/100-1];
            ok(d.p95WorkUs()>=exact && d.p95WorkUs()<exact+(exact<=1000?1:100),"histogram rank");
        }
        Diagnostics stats=new Diagnostics(new Timing());
        stats.complete(150_000_000);
        ok(stats.p95WorkUs()==101000,"saturated work bin");
        stats.sample(500,-1,-1,-1,-1);
        ok(!stats.due(1499) && stats.due(1500) && stats.summary().contains("CPU ?, heap ?"),"unknown stats");
        stats.sample(1500,700,20*MIB,3*MIB,40*MIB);
        stats.sample(2500,2200,20*MIB,8*MIB,40*MIB);
        ok(stats.summary().contains("CPU 150%, heap 12MiB"),"whole process CPU");
    }
    public static void main(String[] args) throws Exception {
        bins();
        String text=simulate();
        ok(text.equals(simulate()),"unstable synthetic sample");
        Path path=Paths.get(args.length==0?"data/demo/health.csv":args[0]);
        byte[] raw=text.getBytes(StandardCharsets.UTF_8);
        if (args.length==0) ok(Arrays.equals(raw,Files.readAllBytes(path)),"static CSV");
        else Files.write(path,raw,java.nio.file.StandardOpenOption.CREATE_NEW);
        System.out.println("DiagnosticsTest PASS seed=293019 checks="+Rig.checks+" bytes="+raw.length);
    }
}

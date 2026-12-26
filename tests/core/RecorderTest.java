package tests;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.LineJournal;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import static tests.Rig.ok;

/** Reproducible, labelled simulation. The desktop and Android code share the CSV emitter. */
public final class RecorderTest {
    final DuoTest robot=new DuoTest();
    final StringWriter text=new StringWriter();
    final Recorder recorder=new Recorder(2048,()->text);
    private static final String RUN="SIM_DUO_01",PROFILE="T5-duo-synthetic";
    boolean stopCamera;
    int count;

    void frame(String one,String two) {
        long ms=robot.now;
        Command cmd=robot.run(one,two);
        Inputs i=robot.in;
        i.cameraNote=stopCamera ? "USB" : count>0 ? "COLORS" : "CLEAR";
        if (!stopCamera) {
            i.cameraAgeMs=35;
            double[] p=new double[32];
            p[0]=7602; p[1]=ms/20+1; p[2]=count; p[8]=320; p[9]=240;
            p[10]=count; p[13]=count; p[31]=-p[1];
            if (count>0) {
                p[3]=1; p[4]=.24+Math.min(.24,ms*.00015); p[5]=.57; p[6]=.075; p[7]=.90;
            }
            i.colors=ColorDetections.decode(p,Math.max(0,ms-35),CameraGeometry.LL3A_REFERENCE);
            ok(i.colors!=null,"example color packet");
        }
        recorder.record(RUN,PROFILE,"TELEOP",ms,ms==0?0:20,i,cmd,robot.control.lastStatus(),robot.guard.reason);
    }
    void ticks(String one,String two,int n) { while(n-->0) frame(one,two); }
    void idle(int n) { ticks("","",n); }

    String simulate() throws InterruptedException {
        stopCamera=true;
        idle(6); frame("A","A"); idle(5);
        stopCamera=false;
        idle(20); frame("","D"); idle(10);
        count=1;
        frame("R",""); ticks("RF","",24); ticks("RFT","R",21);
        count=0;
        ticks("","R",10); idle(22);
        ok(!robot.control.lastStatus().exact,"never infer a pickup");
        frame("",">"); idle(4); frame("","D"); idle(16);
        frame("A",""); frame("A","U"); idle(18);
        frame("A",""); ticks("A","Y",32);
        ticks("A","YX",9); ticks("A","Y",12);
        idle(22);
        ok(robot.opens==1 && robot.homes==2,"single explicit simulated stroke");
        stopCamera=true;
        idle(20); frame("","<"); idle(3); frame("","D"); idle(16);
        frame("R",""); ticks("RF","",14); frame("RF","B");
        idle(12); frame("A","A"); idle(10); frame("R",""); ticks("RF","",14);
        frame("RF","?");
        robot.loop.close();
        recorder.finish(RUN,PROFILE,"TELEOP",robot.now,robot.control.lastStatus(),
                robot.guard.reason,robot.guard.zeroFailures);
        ok(recorder.await(2000) && recorder.dropped==0 && !recorder.failed(),"replay write");
        String csv=text.toString().replace("\r\n","\n");
        String[] lines=csv.split("\n");
        int width=Recorder.HEADER.split(",").length;
        ok(lines.length>65 && width==39,"trace size");
        for (String row:lines) ok(row.split(",",-1).length==width,"CSV width "+row);
        ok(lines[lines.length-1].contains(",CLOSED,DUO_PAD_LOST,"),"missing terminal result");
        ok(csv.contains(",POLLEN,") && csv.contains(",COUNT_CONFIRMED,") && csv.contains(",CANCEL_BOTH,"),"user events");
        return csv;
    }
    static void fullQueue() throws Exception {
        CountDownLatch hold=new CountDownLatch(1);
        StringWriter target=new StringWriter();
        Recorder r=new Recorder(1,()->{
            try {hold.await();}catch(InterruptedException e) {throw new IOException(e);}
            return target;
        });
        r.offer("a"); r.offer("b");
        r.finish("TEST","T1","TELEOP",80,new Mechanisms.Output(),"ZERO_FAILED_FL",1);
        hold.countDown();
        ok(r.await(2000) && r.dropped==1,"writer exit");
        ok(target.toString().contains("CLOSED,ZERO_FAILED_FL") && target.toString().trim().endsWith(",0,1,1"),
                "terminal slot survives full queue");
    }

    private static void storage() throws Exception {
        Path folder=Files.createTempDirectory("temirobot-journal-");
        Path path=folder.resolve("T01.csv");
        try {
            for (String invalid:new String[]{"","/test.csv","../run","x/child","T\nfile","a\\b"}) {
                boolean rejected=false;
                try { LineJournal.newFile(folder.toFile(),invalid); }
                catch (IllegalArgumentException expected) { rejected=true; }
                ok(rejected,"local names only");
            }
            LineJournal.Destination file=LineJournal.newFile(folder.toFile(),"T01.csv");
            LineJournal sink=new LineJournal(1,file,"header");
            ok(sink.offer("one"),"queued");
            sink.finish("final"); sink.finish("second"); sink.close();
            ok(!sink.offer("late") && sink.await(2000) && sink.drained() && !sink.failed(),"drain");
            LineJournal duplicate=new LineJournal(1,file,"another");
            duplicate.finish("unexpected");
            ok(duplicate.await(2000) && duplicate.failed(),"existing file preserved");
            ok(Files.readAllLines(path).equals(java.util.Arrays.asList("header","one","final")),"line order");
            LineJournal broken=new LineJournal(1,()->{throw new IOException("full volume");},"test");
            broken.finish("no write");
            ok(broken.await(2000) && broken.drained() && broken.failed(),"file open failure");
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(folder);
        }
    }

    public static void main(String[] args) throws Exception {
        String trace=new RecorderTest().simulate();
        ok(trace.equals(new RecorderTest().simulate()),"non-deterministic capture");
        fullQueue();
        storage();
        Path stored=Paths.get(args.length==0 ? "data/demo/duo.csv" : args[0]);
        byte[] raw=trace.getBytes(StandardCharsets.UTF_8);
        if (args.length==1) Files.write(stored,raw);
        else ok(java.util.Arrays.equals(raw,Files.readAllBytes(stored)),"stored replay differs");
        System.out.println("RecorderTest PASS rows="+(trace.split("\n").length-1)+" bytes="+raw.length);
    }
}

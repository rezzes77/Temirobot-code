package org.firstinspires.ftc.teamcode.camera;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import com.qualcomm.hardware.limelightvision.LLResult;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.core.LineJournal;
import org.firstinspires.ftc.teamcode.vision.FrameGate.State;
import org.json.JSONArray;
import org.json.JSONObject;

/** SDK 12 parses the observations. Only simulated timing and I/O are supplied by this fixture. */
public final class VisionJournalTest {
    private static int checks;
    private static void check(boolean ok,String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static final class Sample extends LLResult {
        private final int arrival;
        Sample(JSONObject object,int delay) throws Exception { super(object); arrival=delay; }
        @Override public long getStaleness() { return arrival; }
        @Override public double getParseLatency() { return 1.25; }
    }
    private static final class TestDevice implements LimelightManager.Device {
        LLResult current;
        boolean online=true,failStop;
        int closes,reads;
        public void start(int hz) { check(hz==30,"polling"); }
        public boolean connected() { return online; }
        public LLResult latest() { reads++; return current; }
        public void stop() {
            closes++;
            if (failStop) throw new IllegalStateException("sample failure");
        }
    }
    static final class Trace {
        final TestDevice usb=new TestDevice();
        final LimelightManager stream;
        final VisionJournal journal;
        final StringWriter text;
        final Mode mode;
        int accepted;
        long now=10000;
        Trace(Mode mode) {
            this(mode,new StringWriter(),VisionJournal.LIMIT);
        }
        Trace(Mode mode,StringWriter data,int limit) {
            this(mode,()->data,128,limit,data);
        }
        Trace(Mode mode,LineJournal.Destination target,int queue,int limit,StringWriter text) {
            this(mode,target,queue,limit,text,"SIM_"+mode);
        }
        Trace(Mode mode,LineJournal.Destination target,int queue,int limit,StringWriter text,String name) {
            this.mode=mode; this.text=text;
            stream=new LimelightManager(usb,LimelightConfig.standard(),mode);
            check(stream.start(),"open");
            journal=new VisionJournal(target,stream,now,name,true,queue,limit);
        }
        State sample(int index,boolean faults) throws Exception {
            now+=50;
            int j=faults && index>=10 && index<=15 ? 9 : index;
            boolean color=mode==Mode.COLORS;
            JSONObject frame=new JSONObject().put("pID",stream.expectedSlot()).put("ts",1_000_000L+j*50L)
                    .put("cl",4.5).put("tl",color?11.25:23.5).put("v",1)
                    .put("pipelineType",color?"Python":"Fiducial");
            if (color) {
                double pos=.14+(j%40)*.018;
                double[] p={7602,j,3,1,pos,.52,.11,.92,320,240,1,1,1,3,0,0,
                        2,.28,.68,.07,.75,3,.76,.25,.06,.56,0,0,0,0,0,-j};
                if (faults && j==4) p=Arrays.copyOf(p,8);
                if (faults && (j==7 || j==8)) p[14]=4;
                if (faults && j>=21 && j<=23) {
                    p[2]=0; Arrays.fill(p,3,8,0); Arrays.fill(p,10,31,0); frame.put("v",0);
                }
                if (faults && j==26) p[31]=0;
                if (faults && j==32) frame.put("v",0);
                if (faults && j==40) { p[2]=5; p[10]=3; p[13]=4; p[26]=1; p[27]=.1; p[28]=.1; p[29]=.07; p[30]=.62; }
                frame.put("PythonOut",new JSONArray(p));
            } else {
                JSONArray targets=new JSONArray();
                double[] offset={-.1651,-.06985,.06985,.1651};
                int count=!faults?16:j==5?1:j==26?0:j>32?6:4;
                for (int i=0;i<count;i++) {
                    double x=.04+offset[i%4]+i/4*.4+(faults && j>38?.18:0);
                    JSONObject f=new JSONObject().put("fID",30+i).put("fam","36h11")
                        .put("txp",50*x).put("typ",-10).put("ta",1.25)
                        .put("t6t_cs",new JSONArray(new double[]{x,.07,1.2,0,0,0}));
                    if (faults && j==31 && i==0) f.put("t6t_cs",new JSONArray(new double[6]));
                    if (i%2==0) {
                        JSONArray corners=new JSONArray();
                        for (int k=0;k<4;k++) corners.put(new JSONArray(new double[]{
                            150+50*x+((k==0 || k==3)?-4:4),112+(k<2?-4:4)}));
                        f.put("pts",corners);
                    }
                    targets.put(f);
                }
                if (count==0) frame.put("v",0);
                frame.put("Fiducial",targets);
            }
            usb.online=!(faults && index>=17 && index<=18);
            if (faults && index==34) frame.put("pID",9);
            return accept(frame,faults && j==44?222:3+(j%7));
        }
        State accept(JSONObject frame,int age) throws Exception {
            usb.current=new Sample(frame,age);
            State state=stream.poll(now);
            journal.sample(now);
            journal.sample(now);
            stream.poll(now+1);
            journal.sample(now+1);
            if (state==State.FRESH) accepted++;
            return state;
        }
        void stop() {
            stream.close();
            journal.finish(now+35);
            journal.finish(now+50);
            journal.close();
            journal.sample(now+60);
            check(usb.closes==1,"one close");
        }
        String rows() throws Exception {
            check(journal.await(3000) && journal.drained() && !journal.failed(),"trace flushed");
            return text.toString().replace("\r\n","\n");
        }
    }

    private static String inspect(Mode mode) throws Exception {
        Trace run=new Trace(mode);
        for (int i=1;i<=52;i++) run.sample(i,true);
        run.stop();
        String raw=run.rows();
        String[] rows=raw.split("\n");
        check(run.journal.lost()==0 && !run.journal.full(),"no journal loss");
        check(raw.contains("\"USB\"") && raw.contains("\"SLOT\"") && raw.contains("\"STALE\""),"events");
        check(raw.contains("\"FROZEN\"") && !raw.contains("NaN") && !raw.contains("Infinity"),"invalid data");
        JSONObject header=new JSONObject(rows[0]);
        check(header.getInt("version")==1 && header.getString("source").equals("SYNTHETIC")
                && header.getString("mode").equals(mode.name()) && header.getInt("ttl")==180,"header");
        long previous=-1;
        int frames=0;
        for (int i=1;i<rows.length;i++) {
            JSONObject row=new JSONObject(rows[i]);
            long time=row.getLong("ms");
            String type=row.getString("type");
            check(time>previous && row.getInt("lost")==0,"time / lost"); previous=time;
            if (type.equals("FRAME")) {
                frames++;
                check(row.getInt("actual")==header.getInt("slot"),"slot");
                JSONArray lat=row.getJSONArray("time");
                check(lat.getDouble(3)==1.25 && lat.getInt(0)>=lat.getDouble(1)+lat.getDouble(2)
                        && lat.getInt(0)<180,"age");
                if (mode==Mode.COLORS) {
                    JSONArray c=row.getJSONArray("colors"),p=row.getJSONArray("targets");
                    check(c.length()==8 && p.length()==Math.min(c.getInt(1)==0?1:4,c.getInt(4)),"size");
                    if (c.getInt(1)==0) check(p.getJSONArray(0).isNull(5) && c.getInt(5)==-1,"compact");
                    boolean evidence=row.getBoolean("valid") && c.getInt(3)==0 && c.getInt(1)>0 &&
                            c.getInt(4)>0 && c.getInt(4)<=4;
                    check(row.getBoolean("evidence")==evidence,"strict colors");
                } else {
                    check(!row.getBoolean("evidence") && !row.has("colors") && row.has("tags") &&
                            row.has("clusters"),"relative only");
                }
            } else {
                check(!row.has("time") && !row.has("tags") && !row.has("targets"),"no stale frames");
                check(type.equals(i==rows.length-1?"END":"STATE"),"reserved footer");
            }
            JSONArray stats=row.getJSONArray("stats");
            check(stats.length()==9 && stats.getInt(0)==frames,"frame counter");
        }
        check(frames==run.stream.freshFrames() && frames==run.accepted && frames>=32,"one record per frame");
        if (mode==Mode.COLORS) check(raw.contains("8_VALUES_PREVIEW") && raw.contains("BLUE_UNCERTAIN")
                && raw.contains("TOP_4_ONLY") && raw.contains("SDK_V0_PREVIEW"),"preview labels");
        else check(raw.contains("SINGLE") && raw.contains("NO_POSE") && raw.contains("REACQUIRE")
                && raw.contains("STABLE") && raw.contains("MOVING"),"cluster status");
        return raw;
    }

    private static void failures() throws Exception {
        StringWriter text=new StringWriter();
        CountDownLatch hold=new CountDownLatch(1);
        Trace busy=new Trace(Mode.COLORS,()->{
            try { hold.await(); } catch (InterruptedException x) { throw new IOException(x); }
            return text;
        },1,VisionJournal.LIMIT,text);
        try {
            for (int j=1;j<=22;j++) busy.sample(j,false);
            busy.usb.failStop=true;
            busy.stop();
            check(busy.journal.lost()==21,"bounded queue");
        } finally { hold.countDown(); }
        String log=busy.rows();
        check(log.contains("STOP_FAILED") && log.contains("\"lost\":21") && log.split("\n").length==3,"terminal");
        Trace cap=new Trace(Mode.APRILTAG,new StringWriter(),4096);
        for (int j=1;j<=27;j++) cap.sample(j,false);
        cap.stop(); log=cap.rows();
        check(log.length()<=4096 && log.contains("\"full\":true") && cap.journal.lost()>0,"size bound");
        Trace failure=new Trace(Mode.COLORS,()->{ throw new IOException("disk full"); },4,4096,null);
        for (int j=1;j<=4;j++) failure.sample(j,false);
        failure.stop();
        check(failure.journal.await(1000) && failure.journal.failed() && failure.accepted==3,"capture unaffected");
        Trace invalid=new Trace(Mode.COLORS);
        invalid.sample(1,false);
        invalid.journal.sample(0);
        invalid.stop();
        check(invalid.journal.await(1000) && invalid.journal.failed()
              && invalid.text.toString().contains("\"error\":true"),"clock fault");
    }

    public static void main(String[] args) throws Exception {
        for (Mode mode:Mode.values()) {
            String trace=inspect(mode);
            String name=mode==Mode.COLORS?"color-trace.jsonl":"tag-trace.jsonl";
            byte[] data=trace.getBytes(StandardCharsets.UTF_8);
            if (args.length==1) Files.write(Paths.get(args[0]).resolve(name),data,StandardOpenOption.CREATE_NEW);
            else check(Arrays.equals(Files.readAllBytes(Paths.get("data/demo",name)),data),"example changed "+name);
        }
        MountExample.verify(args);
        failures();
        System.out.println("VisionJournalTest PASS checks="+checks+" deterministic colors/tags, slow/failed/full disk");
    }
}

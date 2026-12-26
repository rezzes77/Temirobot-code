package com.qualcomm.hardware.limelightvision;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

import org.firstinspires.ftc.teamcode.camera.LimelightManager;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.navigation.FloorObservation;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate.State;
import org.json.JSONArray;
import org.json.JSONObject;

/** Desktop only, SDK 12 parser and the same stream consumer as both diagnostic OpModes. */
public final class SeasonPacketTest {
    private static int assertions;
    private static final LimelightConfig CONFIG=LimelightConfig.standard();

    private static void expect(boolean condition,String explanation) {
        assertions++;
        if (!condition) throw new AssertionError(explanation);
    }
    private static void near(double actual,double expected) {
        expect(Math.abs(actual-expected)<1e-5,"value "+actual+" != "+expected);
    }
    private static final class Fake implements LimelightManager.Device {
        LLResult result;
        int stops,starts,reads;
        boolean online=true,badStart,badRead,badStop;
        public void start(int hz) {
            starts++;
            expect(hz==CONFIG.pollHz,"poll rate");
            if (badStart) throw new IllegalStateException();
        }
        public boolean connected() { return online; }
        public LLResult latest() {
            reads++;
            if (badRead) throw new IllegalStateException();
            return result;
        }
        public void stop() {
            stops++;
            if (badStop) throw new IllegalStateException();
        }
        void set(JSONObject obj) throws Exception {
            result=LLResult.parse(obj);
            result.setControlHubTimeStamp(System.currentTimeMillis());
        }
    }

    private static void stream(String path,boolean carpet) throws Exception {
        Fake f=new Fake();
        LimelightManager m=new LimelightManager(f,CONFIG,Mode.COLORS);
        expect(m.start(),"stream");
        int n=0, limited=0, warmed=0, good=0, seen=0;
        int labels=0, strictHits=0, strictPredictions=0;
        boolean warming=true;
        long t=10_000L;
        try (BufferedReader input=Files.newBufferedReader(Paths.get(path))) {
            String line;
            while ((line=input.readLine())!=null) {
                JSONObject row=new JSONObject(line);
                // Test labels stay outside LLResult and are never available to the application.
                JSONArray truth=carpet ? (JSONArray)row.remove("testTruth") : null;
                if (carpet) {
                    expect(truth.length()<=1,"single target evaluation");
                    labels+=truth.length();
                }
                f.set(row);
                double[] p=f.result.getPythonOutput();
                expect(p.length==32 && p[0]==7602 && p[31]==-p[1],"signature and end guard");
                t+=70;
                State state=m.poll(t);
                if (((int)p[14]&3)!=0) {
                    expect(state==State.MALFORMED && m.display(t)==null,"overload "+n);
                    limited++; warming=true;
                } else if (warming) {
                    expect(state==State.WARMING,"warmup "+n+" "+state);
                    warming=false; warmed++;
                } else {
                    expect(state==State.FRESH,"frame "+n+" "+state+" "+m.note());
                    ColorDetections c=m.display(t);
                    expect(c!=null && c.total==p[2] && c.visible()==p[13] && !c.compact,"count "+n);
                    expect(m.freshEvidence(t)==(c.complete() && c.total>0 && row.getInt("v")==1),"gate");
                    if (carpet && m.freshEvidence(t)) {
                        strictPredictions+=c.visible();
                        if (truth.length()==1 && matchesBlue(c,truth.getJSONArray(0))) strictHits++;
                    }
                    expect(!m.freshEvidence(t+1),"one tick only");
                    expect(m.age(t)>=17 && m.age(t)<CONFIG.maxAgeMs,"capture age");
                    for (int i=0;i<c.visible();i++) {
                        int j=i==0 ? 3 : 16+(i-1)*5;
                        ColorDetections.Detection d=c.at(i);
                        near(d.xPx,p[j+1]*p[8]-.5);
                        near(d.yPx,p[j+2]*p[9]-.5);
                        near(d.diameterPx,p[j+3]*p[8]);
                        near(d.confidence,p[j+4]);
                        expect(d.captureMs==t-m.age(t) && d.ray!=null,"time or ray");
                        seen++;
                    }
                    int prior=f.reads;
                    expect(m.poll(t+10)==State.DUPLICATE && f.reads==prior && !m.freshEvidence(t+10),
                            "rate limiting");
                    good++;
                }
                n++;
            }
        } finally { m.close(); }
        expect(m.freshFrames()==good && warmed+limited+good==n && n==(carpet?2160:1296)
                && seen>=(carpet?900:1500),"sample size");
        expect(f.reads==n && m.receiveHz()>10 && m.receiveHz()<15 && f.stops==1,"counters");
        if (carpet) expect(labels==1560 && strictHits>=1000 && strictPredictions-strictHits<=30,"strict recall");
        System.out.println((carpet?"Carpet":"Season")+" stream frames="+n+" accepted="+good+" warm="+warmed+
                " limit="+limited+" observations="+seen+" newHz="+m.receiveHz()+
                (carpet?" gatedTP="+strictHits+" FP="+(strictPredictions-strictHits)+" FN="+(labels-strictHits):""));
    }

    private static boolean matchesBlue(ColorDetections frame,JSONArray label) throws Exception {
        expect(label.getInt(0)==3,"blue truth");
        double radius=label.getDouble(3);
        for (int j=0;j<frame.visible();j++) {
            ColorDetections.Detection item=frame.at(j);
            double r=item.diameterPx/2;
            if (item.type==Element.BLUE_NECTAR && r>=.60*radius && r<=1.45*radius &&
                    Math.hypot(item.xPx-label.getDouble(1),item.yPx-label.getDouble(2))<=Math.max(2.5,.4*radius))
                return true;
        }
        return false;
    }

    private static JSONObject frame(int seq) throws Exception {
        double[] p={7602,seq,1,2,.7,.8,.1,.88,320,240,0,1,0,1,0,0,
                0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,-seq};
        return new JSONObject().put("pID",1).put("v",1).put("ts",1000L+40L*seq)
                .put("cl",4).put("tl",10).put("PythonOut",new JSONArray(p));
    }

    private static void faults() throws Exception {
        Fake f=new Fake();
        LimelightManager m=new LimelightManager(f,CONFIG,Mode.COLORS);
        expect(m.poll(10)==State.OFFLINE && f.reads==0,"no autostart");
        expect(m.start() && !m.start() && f.starts==1,"single open");
        expect(m.poll(100)==State.OFFLINE,"null");
        f.set(frame(1).put("pID",9)); expect(m.poll(150)==State.WRONG_PIPELINE,"black preserved");
        f.set(frame(2).put("pipelineType","AprilTag")); expect(m.poll(200)==State.WRONG_PIPELINE,"wrong type");
        f.set(frame(3)); expect(m.poll(250)==State.WARMING,"first");
        f.set(frame(4).put("v",0)); expect(m.poll(300)==State.FRESH,"native v=0");
        expect(m.display(300)!=null && !m.nativeValid(300) && !m.freshEvidence(300),"preview");
        f.set(frame(5)); expect(m.poll(350)==State.FRESH && m.freshEvidence(350),"native v=1");
        expect(m.floor(350,0,true,3.55,null).state==FloorObservation.State.NO_CALIBRATION,"default mount disabled");
        long age=m.age(350);
        expect(m.poll(400)==State.DUPLICATE && m.age(400)==age+50 && !m.freshEvidence(400),"cached result");
        expect(m.display(350+180-age)==null && m.age(550)==-1,"passive expiry");
        expect(m.poll(550)==State.FROZEN && m.display(550)==null,"frozen");
        f.set(frame(6)); expect(m.poll(600)==State.WARMING,"recovery first");
        f.set(frame(7)); expect(m.poll(650)==State.FRESH && m.freshEvidence(650),"recovered");
        f.online=false;
        expect(m.poll(700)==State.OFFLINE && m.display(700)==null && m.interruptions()==2,"disconnect");
        f.online=true;
        f.set(frame(8)); f.result.setControlHubTimeStamp(System.currentTimeMillis()-250L);
        expect(m.poll(750)==State.STALE,"old receipt");
        f.set(frame(9).put("tl",175).put("cl",5)); expect(m.poll(800)==State.STALE,"latency exactly TTL");
        f.set(frame(10)); f.result.setControlHubTimeStamp(System.currentTimeMillis()+3000L);
        expect(m.poll(850)==State.MALFORMED,"future receipt");
        f.badRead=true; expect(m.poll(900)==State.MALFORMED && m.note().startsWith("SDK_"),"exceptions");
        f.badRead=false;
        f.set(frame(11)); expect(m.poll(950)==State.WARMING,"warm");
        JSONObject cut=frame(12);
        cut.put("PythonOut",new JSONArray(Arrays.copyOf(LLResult.parse(cut).getPythonOutput(),8)));
        f.set(cut); expect(m.poll(1000)==State.FRESH && m.display(1000).compact && !m.freshEvidence(1000),"eight");
        cut=frame(13);
        cut.put("PythonOut",new JSONArray(Arrays.copyOf(LLResult.parse(cut).getPythonOutput(),31)));
        f.set(cut); expect(m.poll(1050)==State.MALFORMED && m.display(1050)==null,"missing tail");
        f.set(frame(14)); m.poll(1100);
        f.set(frame(15)); m.poll(1150);
        expect(m.poll(1140)==State.REORDERED && m.display(1150)==null,"clock");
        f.badStop=true;
        m.close(); m.close();
        expect(f.stops==1 && m.note().equals("STOP_FAILED") && !m.start() && m.poll(1300)==State.OFFLINE,"close");
        Fake broken=new Fake();
        broken.badStart=true;
        try (LimelightManager bad=new LimelightManager(broken,CONFIG,Mode.COLORS)) {
            expect(!bad.start() && !bad.start() && bad.note().equals("OPEN_FAILED"),"start failure");
        }
        expect(broken.stops==1,"cleanup partial open");
        Fake both=new Fake();
        both.badStart=both.badStop=true;
        try (LimelightManager bad=new LimelightManager(both,CONFIG,Mode.COLORS)) {
            expect(!bad.start() && !bad.start() && bad.stopFailed(),"stop failure has priority");
            expect(bad.actualSlot()==-1 && bad.freshFrames()==0 && bad.display(500)==null,"closed after two faults");
        }
        expect(both.stops==1 && both.starts==1,"no reopen after failed close");
    }

    private static void consistency() throws Exception {
        Fake f=new Fake();
        try (LimelightManager m=new LimelightManager(f,CONFIG,Mode.COLORS)) {
            expect(m.start(),"color identity");
            f.set(frame(1)); expect(m.poll(300)==State.WARMING,"warm color");
            f.set(frame(2)); expect(m.poll(350)==State.FRESH,"color");
            f.set(frame(2)); expect(m.poll(400)==State.DUPLICATE && m.display(400)!=null,"same content");
            JSONObject pair=frame(2);
            pair.getJSONArray("PythonOut").put(4,.3);
            f.set(pair);
            expect(m.poll(450)==State.MALFORMED && m.display(450)==null,"mutated repeated sequence");
            expect(m.interruptions()==1 && m.freshFrames()==1,"one interrupted color stream");
            f.set(frame(3)); expect(m.poll(500)==State.WARMING,"reacquire");
            pair=frame(4); pair.getJSONArray("PythonOut").put(31,0);
            f.set(pair);
            expect(m.poll(550)==State.MALFORMED && m.interruptions()==1,"broken warmup not an outage");
            f.set(frame(5)); expect(m.poll(600)==State.WARMING,"warm again");
            f.set(frame(6)); expect(m.poll(650)==State.FRESH,"fresh");
            expect(m.lastSecond(650)==2 && m.worstGapMs(650)==300 && m.pipelineP95Ms()==14 &&
                    m.ageMedianMs()>=14 && m.ageP95Ms()<CONFIG.maxAgeMs && m.parseP95Ms()>=0,"real receipt stats");
            f.set(frame(6).put("v",0));
            expect(m.poll(700)==State.MALFORMED && m.display(700)==null,"mutated native validity");
            f.online=false;
            expect(m.poll(750)==State.OFFLINE && m.actualSlot()==-1,"no previous slot during outage");
            expect(m.lastSecond(1650)==0 && m.worstGapMs(1650)==1000 && m.freshFrames()==2,"no stale Hz");
        }
        f=new Fake();
        try (LimelightManager m=new LimelightManager(f,CONFIG,Mode.APRILTAG)) {
            expect(m.start(),"tag identity");
            JSONObject a=fid(30,-.0651),b=fid(31,.03015);
            f.set(tag(1,a,b)); expect(m.poll(200)==State.WARMING,"warm tags");
            f.set(tag(2,a,b)); expect(m.poll(250)==State.FRESH,"new tags");
            f.set(tag(2,a,b)); expect(m.poll(300)==State.DUPLICATE,"same tags");
            f.set(tag(2,a,fid(31,.1)));
            expect(m.poll(350)==State.MALFORMED && m.members(350)==0,"mutated tag geometry");
            f.set(tag(3,a,b)); expect(m.poll(400)==State.WARMING,"warm tags");
            f.set(tag(3,a)); expect(m.poll(450)==State.MALFORMED,"different member set in warmup");
            f.set(tag(4,a,b)); expect(m.poll(500)==State.WARMING,"two sound frames needed");
            f.set(tag(5,a,b)); expect(m.poll(550)==State.FRESH && m.members(550)==2,"back");
            expect(m.interruptions()==1,"tag lost events");
        }
    }
    private static JSONObject fid(int id,double x) throws Exception {
        return new JSONObject().put("fID",id).put("fam","36h11").put("ta",1.25)
                .put("txp",20.5).put("typ",-8.5)
                .put("t6t_cs",new JSONArray(new double[]{x,.07,1.20,0,0,0}));
    }
    private static JSONObject tag(int i,JSONObject... items) throws Exception {
        JSONArray a=new JSONArray();
        for (JSONObject o:items) a.put(o);
        return new JSONObject().put("pID",2).put("ts",5000L+i*50L).put("v",items.length==0?0:1)
                .put("Fiducial",a).put("cl",2.0).put("tl",10.0).put("pipelineType","Fiducial");
    }

    private static void tags() throws Exception {
        Fake f=new Fake();
        try (LimelightManager m=new LimelightManager(f,CONFIG,Mode.APRILTAG)) {
            expect(m.start(),"tag stream");
            JSONObject a=fid(30,-.0651), b=fid(31,.03015), c=fid(32,.16985), d=fid(33,.2651);
            for (int i=1;i<=4;i++) {
                f.set(tag(i,a,c,d,b));
                State st=m.poll(1000L+60*i);
                expect(st==(i==1 ? State.WARMING : State.FRESH),"fiducial "+st+" "+m.note());
            }
            expect(m.members(1240)==4 && m.display(1240)==null && !m.freshEvidence(1240),"mode");
            AprilTagLocalization.Cluster g=m.cluster(1240,0);
            expect(g!=null && g.state==AprilTagLocalization.State.STABLE && !g.fixedLandmark()
                    && g.includes(32) && g.body==null,"cluster");
            near(g.right,10); near(g.down,7); near(g.forward,120);
            near(m.member(1240,0).offsetXPx,20.5); near(m.member(1240,0).offsetYPx,-8.5);
            expect(m.member(1240,-1)==null && m.cluster(1240,4)==null,"bounds");
            f.set(tag(5)); expect(m.poll(1300)==State.FRESH && m.cluster(1300,0)==null,"lost");
            f.set(tag(6,a,b)); expect(m.poll(1360)==State.FRESH &&
                    m.cluster(1360,0).state==AprilTagLocalization.State.REACQUIRE,"reacquire");
            f.set(tag(7,a,a)); expect(m.poll(1420)==State.MALFORMED && m.members(1420)==0,"duplicate tag");
            f.set(tag(8,a)); m.poll(1480);
            f.set(tag(9,fid(32,0).put("fam","QR"))); expect(m.poll(1540)==State.MALFORMED,"wrong family");
            f.set(tag(10,b)); m.poll(1600);
            f.set(tag(11,fid(46,0))); expect(m.poll(1660)==State.MALFORMED,"ID");
            f.set(tag(12)); m.poll(1720);
            f.set(tag(13,fid(45,0).put("t6t_cs",new JSONArray())));
            expect(m.poll(1780)==State.FRESH && m.cluster(1780,3).state==AprilTagLocalization.State.NO_POSE,
                    "no solvePnP");
            f.set(tag(14)); expect(m.poll(1840)==State.FRESH,"empty");
            f.set(tag(15,a).put("v",0)); expect(m.poll(1900)==State.MALFORMED,"inconsistent v");
        }
    }
    private static void pixels(String path) throws Exception {
        Fake f=new Fake();
        int n=0, tags=0, centers=0;
        double[][] errors=new double[3][80];
        int[] valid=new int[3], possible=new int[3];
        try (BufferedReader input=Files.newBufferedReader(Paths.get(path));
             LimelightManager m=new LimelightManager(f,CONFIG,Mode.APRILTAG)) {
            expect(m.start(),"pixel stream");
            String line;
            while ((line=input.readLine())!=null) {
                JSONObject row=new JSONObject(line), truth=row.getJSONObject("truth");
                if (n==0) {
                    JSONObject empty=tag(0);
                    empty.put("ts",940);
                    f.set(empty);
                    expect(m.poll(20000)==State.WARMING,"warm tag stream");
                }
                long now=20000+60L*(++n);
                f.set(row);
                State state=m.poll(now);
                expect(state==State.FRESH,"pixel stream "+n+" "+state+" "+m.note());
                int first=truth.getInt("first"), width=truth.getInt("width"), group=width/320-1;
                int found=row.getJSONArray("Fiducial").length();
                expect(m.members(now)==found,"pixel count");
                for (int i=0;i<found;i++) {
                    AprilTagLocalization.Member item=m.member(now,i);
                    expect(item.hasImageCenter() && item.hasPose() && item.captureMs==now-m.age(now),"member data");
                    near(item.xPx,item.offsetXPx+width*.5);
                    near(item.yPx,item.offsetYPx+width*.375);
                    tags++;
                }
                AprilTagLocalization.Cluster c=m.cluster(now,(first-30)/4);
                if (found==0) { expect(c==null,"empty image"); continue; }
                expect(c!=null && !c.fixedLandmark() && c.percent==found*25,"coverage");
                if (found<2) { expect(!c.hasStickerCenter(),"one marker"); continue; }
                possible[group]++;
                if (!c.hasStickerCenter()) { expect(c.state==AprilTagLocalization.State.GEOMETRY,"guard"); continue; }
                JSONArray ref=truth.getJSONArray("t");
                double e=Math.hypot(Math.hypot(c.right-ref.getDouble(0),c.down-ref.getDouble(1)),
                        c.forward-ref.getDouble(2));
                errors[group][valid[group]++]=e;
                expect(Math.abs(Math.IEEEremainder(c.rollDeg-truth.getDouble("roll"),360))<7,"roll");
                centers++;
            }
        }
        expect(n==216 && centers>95 && tags>560,"incomplete 36h11 test");
        for (int g=0;g<3;g++) {
            expect(valid[g]>14,"low coverage");
            Arrays.sort(errors[g],0,valid[g]);
            double median=errors[g][valid[g]/2], p95=errors[g][(int)Math.ceil(valid[g]*.95)-1];
            System.out.printf(java.util.Locale.ROOT,"Tag pixels width=%d centers=%d/%d median=%.3fcm p95=%.3fcm%n",
                    (1+g)*320,valid[g],possible[g],median,p95);
            expect(median<4 && p95<17,"layout or scale error");
        }
    }

    private static void passiveFloor() throws Exception {
        Fake f=new Fake();
        LimelightConfig fixture=new LimelightConfig("limelight",1,2,30,180,
            CameraGeometry.LL3A_REFERENCE,new CameraGeometry.Mount(6,2,32,3,18,-2));
        PoseEstimator history=new PoseEstimator(new PoseEstimator.Model(28,110,0,150,-1));
        history.reset(400,new Pose2(55,12,0),Double.NaN);
        try (LimelightManager m=new LimelightManager(f,fixture,Mode.COLORS)) {
            expect(m.start(),"lab start");
            for (int i=1;i<=8;i++) {
                long t=400+i*60;
                history.predict(t,1.2,.9,Double.NaN);
                f.online=i!=4;
                f.set(frame(i).put("v",i==6?0:1));
                if (i==8) f.result.setControlHubTimeStamp(System.currentTimeMillis()-300);
                m.poll(t);
                boolean fresh=i==2 || i==3 || i==7;
                FloorObservation item=m.floor(t,0,true,4.55,history);
                expect(item.measured()==fresh,"one fresh result "+i+" "+m.note());
                if (fresh) {
                    expect(item.captureMs==t-m.age(t) && item.observedMs==t && item.type==Element.RED_NECTAR,
                        "native exposure time");
                    expect(item.left<0 && item.forward>0 && item.bearingDeg()<0,"axis sign");
                    expect(!m.floor(t,0,false,4.55,history).measured(),"no target plane");
                    expect(!m.floor(t,1,true,4.55,history).measured(),"absent second ball");
                }
                m.poll(t+10);
                expect(!m.floor(t+10,0,true,4.55,history).measured(),"cached read");
            }
        }
        expect(f.stops==1,"lab close");
    }
    public static void main(String[] args) throws Exception {
        faults();
        passiveFloor();
        tags();
        consistency();
        if (args.length>0) stream(args[0],false);
        if (args.length>1) pixels(args[1]);
        if (args.length>2) stream(args[2],true);
        System.out.println("SeasonPacketTest PASS assertions="+assertions);
    }
}

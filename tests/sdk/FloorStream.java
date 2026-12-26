package com.qualcomm.hardware.limelightvision;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.firstinspires.ftc.teamcode.camera.LimelightManager;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.intake.Inventory;
import org.firstinspires.ftc.teamcode.navigation.FloorObservation;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate.State;

/** Desktop only. No device API, labels, field coordinates, or image truth enter the consumer.
 * Use the SDK 12 JSON constructor exactly as the real stream does. Only timing is synthetic.
 */
public final class FloorStream {
    private static final class Timed extends LLResult {
        final long receiptAge;
        Timed(JSONObject json,int ms) throws JSONException {
            super(json);
            receiptAge=ms-Math.round(getCaptureLatency()+getTargetingLatency());
            if (receiptAge<0) throw new AssertionError("invalid injected latency");
        }
        @Override public long getStaleness() { return receiptAge; }
        @Override public double getParseLatency() { return 0; }
    }
    private static final class Source implements LimelightManager.Device {
        LLResult result;
        boolean open;
        @Override public void start(int hz) {
            if (hz!=30 || open) throw new AssertionError("camera lifecycle");
            open=true;
        }
        @Override public boolean connected() { return open && result!=null; }
        @Override public LLResult latest() { return result; }
        @Override public void stop() { open=false; }
    }

    private static final class Track {
        final int id;
        final double speed,yaw;
        final Alliance side;
        final int onboard;
        final boolean plane,pulse;
        final JSONArray frames;
        Track(JSONObject trial) throws JSONException {
            id=trial.getInt("track");
            speed=trial.getDouble("speed");
            yaw=trial.getDouble("yaw");
            side=Alliance.valueOf(trial.getString("alliance"));
            onboard=trial.getInt("onboard");
            plane=trial.getBoolean("plane");
            pulse=trial.getBoolean("pulse");
            frames=trial.getJSONArray("stream");
        }
    }

    /** A test-only transaction, NOT an enabled pickup algorithm. No output interface exists here. */
    private static final class Ledger {
        final Inventory load;
        final Track track;
        FloorObservation prev;
        int run,firstAttempt=-1;
        Element attempted=Element.UNKNOWN;
        Ledger(Track t) {
            track=t;
            load=new Inventory(4,t.onboard,0);
        }
        void see(int i,FloorObservation f) {
            boolean can=f.measured() && load.hasRoom() && f.rangeCm()<=200 &&
                Math.abs(f.bearingDeg())<24 && BioBuzz.next(track.side,f.type,load.high(),!load.exact(),
                    false,false,Alliance.UNKNOWN)==BioBuzz.Control.OK;
            if (!can) { run=0; prev=null; }
            else {
                boolean same=prev!=null && prev.type==f.type && f.captureMs-prev.captureMs==40 &&
                    Math.hypot(f.fieldX-prev.fieldX,f.fieldY-prev.fieldY)<12;
                prev=f;
                run=same ? run+1 : 1;
                if (run==3) {
                    load.reserve();
                    firstAttempt=i;
                    attempted=f.type;
                }
            }
            if (load.collected()!=0 || load.attempts()>1 || (load.reserved() && load.hasRoom()))
                throw new AssertionError("frame changed physical count");
        }
        void finish() {
            if (load.reserved()) {
                if (track.pulse) load.entered();
                else load.unknown("NO_ENTRY_PULSE");
            }
            int expected=track.pulse && firstAttempt>=0 ? 1 : 0;
            if (load.collected()!=expected || (!load.exact() && load.hasRoom()) ||
                    (!track.pulse && firstAttempt>=0 && load.exact()) ||
                    (expected==1 && (load.high()!=track.onboard+1 || !load.exact())))
                throw new AssertionError("simulated evidence");
        }
    }

    private static void play(Track t,JSONObject model) throws JSONException {
        String name=model.getString("name");
        int age=model.getInt("age"), estimate=age+model.optInt("bias");
        double slip=model.optDouble("slip",0), pitch=model.optDouble("pitch",0);
        boolean mounted=model.optBoolean("mounted",true);
        Source stream=new Source();
        LimelightConfig cfg=new LimelightConfig("limelight",1,2,30,180,CameraGeometry.LL3A_REFERENCE,
            mounted ? new CameraGeometry.Mount(6,2,32,3,18+pitch,0) : null);
        PoseEstimator history=new PoseEstimator(new PoseEstimator.Model(28,120,.45,150,-1));
        history.reset(1000,new Pose2(0,0,0),0);
        Ledger ledger=new Ledger(t);
        int measured=0,stale=0,warming=0,duplicate=0,offline=0,frozen=0;
        try (LimelightManager camera=new LimelightManager(stream,cfg,LimelightConfig.Mode.COLORS)) {
            if (!camera.start()) throw new AssertionError("stream start");
            for (int i=0;i<t.frames.length();i++) {
                long now=1000+40L*i+age;
                while (history.timestamp()<now) {
                    long next=Math.min(now,history.timestamp()+10L);
                    double dt=.001*(next-history.timestamp()), d=dt*t.speed, turn=dt*14*t.yaw;
                    double imu=.001*t.yaw*(next-1000);
                    history.predict(next,(d-turn)*(1+slip),(d+turn)*(1-slip*.5),imu);
                    if (!history.valid()) throw new AssertionError(history.reason());
                }
                JSONObject json=t.frames.optJSONObject(i);
                stream.result=json==null ? null : new Timed(json,estimate);
                State state=camera.poll(now);
                switch (state) {
                    case STALE: stale++; break;
                    case FROZEN: frozen++; break;
                    case WARMING: warming++; break;
                    case DUPLICATE: duplicate++; break;
                    case OFFLINE: offline++; break;
                    case FRESH: break;
                    default: throw new AssertionError(state+" "+camera.note());
                }
                ColorDetections visible=camera.display(now);
                boolean pollen=visible!=null && visible.visible()>0 && visible.at(0).type==Element.POLLEN;
                double h=pollen ? 3.55 : 4.55;
                FloorObservation f=camera.floor(now,0,t.plane,h,history);
                if (f.measured()) {
                    if (state!=State.FRESH || estimate>=180 || f.captureMs!=now-estimate ||
                            !t.plane || !mounted || !camera.freshEvidence(now)) throw new AssertionError("admission");
                    measured++;
                    System.out.println("M "+t.id+" "+name+" "+i+" "+f.type+" "+f.oldForward+" "+
                        f.oldLeft+" "+f.forward+" "+f.left+" "+f.fieldX+" "+f.fieldY);
                }
                ledger.see(i,f);
                if (camera.floor(now+1,0,t.plane,h,history).measured())
                    throw new AssertionError("expired cycle");
            }
        }
        if (stream.open) throw new AssertionError("leaked stream");
        ledger.finish();
        System.out.println("S "+t.id+" "+name+" "+measured+" "+warming+" "+duplicate+" "+offline+" "+
            stale+" "+ledger.firstAttempt+" "+ledger.attempted+" "+ledger.load.collected()+" "+
            ledger.load.exact()+" "+frozen);
    }

    public static void main(String[] args) throws Exception {
        try (BufferedReader input=Files.newBufferedReader(Paths.get(args[0]))) {
            JSONArray models=new JSONArray(input.readLine());
            String line;
            while ((line=input.readLine())!=null) {
                Track track=new Track(new JSONObject(line));
                for (int i=0;i<models.length();i++) play(track,models.getJSONObject(i));
            }
        }
    }
}

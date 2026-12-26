package org.firstinspires.ftc.teamcode.camera;

import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.hardware.limelightvision.LLResultTypes;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import java.util.Arrays;
import java.util.List;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.robotcore.external.navigation.Pose3D;
import org.firstinspires.ftc.robotcore.external.navigation.Position;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.navigation.FloorObservation;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import org.firstinspires.ftc.teamcode.vision.FrameGate.State;
import org.firstinspires.ftc.teamcode.vision.StreamMetrics;

/** One owner of a read-only camera stream. Never issues pipeline, motor or servo commands.
 * Reads the latest cached SDK result. No synchronous network requests in the control loop.
 */
public final class LimelightManager implements AutoCloseable {
    public interface Device {
        void start(int hz);
        boolean connected();
        LLResult latest();
        void stop();
    }
    private static final class SdkDevice implements Device {
        private final Limelight3A device;
        SdkDevice(Limelight3A device) { this.device=device; }
        @Override public void start(int hz) {
            device.setPollRateHz(hz);
            device.start();
            if (!device.isRunning()) throw new IllegalStateException("SDK start failed");
        }
        @Override public boolean connected() { return device.isRunning() && device.isConnected(); }
        @Override public LLResult latest() { return device.getLatestResult(); }
        @Override public void stop() { device.stop(); }
    }

    private final Device device;
    private final LimelightConfig config;
    private final AprilTagLocalization tags;
    private final FrameGate gate;
    public final Mode mode;
    private final int intervalMs;
    private long nextRead, lastCall=-1, lastAccepted=-1;
    private final StreamMetrics metrics=new StreamMetrics();
    private boolean started,closed,nativeValid;
    private String note="OFF";
    private State state=State.OFFLINE;
    private ColorDetections colors;
    private double[] priorPacket;
    private Cluster[] clusters;
    private Member[] members;
    private long captured=-1;
    private double captureMs, processingMs, parseMs;
    private int actualSlot=-1;

    public static LimelightManager sdk(Limelight3A camera,LimelightConfig cfg,Mode mode) {
        if (camera==null) throw new IllegalArgumentException("missing camera");
        return new LimelightManager(new SdkDevice(camera),cfg,mode);
    }

    public LimelightManager(Device device,LimelightConfig config,Mode mode) {
        if (device==null || config==null) throw new IllegalArgumentException("device");
        this.device=device; this.config=config; this.mode=mode;
        tags=new AprilTagLocalization(config.mount);
        gate=new FrameGate(config.slot(mode),config.maxAgeMs);
        intervalMs=Math.max(1,1000/config.pollHz);
    }

    public boolean start() {
        if (closed || started) return false;
        started=true;
        try {
            device.start(config.pollHz);
            note="WAIT_USB";
            return true;
        } catch (RuntimeException ex) {
            close();
            if (!stopFailed()) note="OPEN_FAILED";
            return false;
        }
    }

    private void clear() {
        colors=null; priorPacket=null; members=null; clusters=null; captured=-1; nativeValid=false;
        tags.invalidate();
    }
    private State invalid(State reason,String why) {
        clear(); note=why; state=reason;
        return state;
    }
    private State fail(State reason,String why) { return invalid(gate.reject(reason),why); }

    public State poll(long now) {
        if (closed || !started) return State.OFFLINE;
        if (now<0 || now<lastCall || now>Long.MAX_VALUE-intervalMs)
            return fail(State.REORDERED,"LOCAL_CLOCK");
        lastCall=now;
        if (now<nextRead) {
            if (captured>=0 && !recent(now)) return fail(State.STALE,"EXPIRED");
            if (state==State.FRESH) state=State.DUPLICATE;
            return state;
        }
        nextRead=now+intervalMs;
        actualSlot=-1;
        try {
            if (!device.connected()) return fail(State.OFFLINE,"USB");
            LLResult r=device.latest();
            if (r==null) return fail(State.OFFLINE,"NO_RESULT");
            actualSlot=r.getPipelineIndex();
            if (actualSlot!=gate.slot) return fail(State.WRONG_PIPELINE,"SLOT");
            if (!matchesType(r.getPipelineType())) return fail(State.WRONG_PIPELINE,"TYPE");
            double[] packet=mode==Mode.COLORS ? r.getPythonOutput() : null;
            int seq=0;
            if (mode==Mode.COLORS) {
                if (packet==null || packet.length<8 || packet[0]!=ColorDetections.SIGNATURE
                    || !(packet[1]>=1 && packet[1]==(int)packet[1] && packet[1]<=ColorDetections.MAX_SEQUENCE))
                    return fail(State.MALFORMED,"SIGNATURE");
                seq=(int)packet[1];
            }
            double cl=r.getCaptureLatency(),tl=r.getTargetingLatency(),parse=r.getParseLatency();
            long age=FrameGate.estimateAgeMs(r.getStaleness(),cl,tl,parse);
            if (age<0) return fail(State.MALFORMED,"MALFORMED");
            if (age>=config.maxAgeMs || age>now) return fail(State.STALE,"STALE");
            long at=now-age;
            boolean valid=r.isValid();
            ColorDetections frame=null;
            Member[] next=null;
            // Validate even during warm-up and cached reads. A bad frame cannot start a stream.
            if (mode==Mode.COLORS) {
                frame=ColorDetections.decode(packet,at,config.lens);
                if (frame==null) return fail(State.MALFORMED,"COLOR_PACKET");
                if ((frame.flags&3)!=0) return fail(State.MALFORMED,"SCENE_LIMIT");
            } else {
                List<LLResultTypes.FiducialResult> raw=r.getFiducialResults();
                if (raw==null || raw.size()>16 || valid==raw.isEmpty())
                    return fail(State.MALFORMED,"TAG_PACKET");
                next=new Member[raw.size()];
                int ids=0;
                for (int i=0;i<next.length;i++) {
                    Member candidate=member(raw.get(i),at);
                    if (candidate==null || !candidate.valid()) return fail(State.MALFORMED,"ID_FAMILY_OR_POSE");
                    int bit=1<<(candidate.id-30);
                    if ((ids&bit)!=0) return fail(State.MALFORMED,"DUPLICATE_ID");
                    ids|=bit;
                    next[i]=candidate;
                }
            }
            State seen=gate.checkAge(now,actualSlot,r.getTimestamp(),seq,age);
            if (seen==State.DUPLICATE) {
                if (nativeValid!=valid || !(mode==Mode.COLORS ? Arrays.equals(priorPacket,packet) : sameMembers(next)))
                    return fail(State.MALFORMED,"FRAME_CONFLICT");
                // Do not refresh the original timestamp, coordinates or stability.
                if (captured>=0 && !recent(now)) return fail(State.STALE,"EXPIRED");
                state=seen;
                return seen;
            }
            if (seen!=State.FRESH && seen!=State.WARMING) return invalid(seen,seen.name());
            if (seen==State.WARMING) invalid(seen,seen.name());
            // SDK 12 returns a distinct 32-value array. Warm-up evidence stays private.
            priorPacket=packet; members=next; nativeValid=valid;
            if (seen==State.WARMING) return seen;
            if (mode==Mode.COLORS) {
                colors=frame;
                note=frame.compact ? "8_VALUES_PREVIEW" : frame.flags!=0 ? "BLUE_UNCERTAIN" :
                    frame.total>frame.visible() ? "TOP_4_ONLY" : frame.total==0 ? "CLEAR" :
                    !nativeValid ? "SDK_V0_PREVIEW" : "COLORS";
            } else {
                clusters=tags.observe(at,next);
                if (clusters==null) return fail(State.MALFORMED,"DUPLICATE_ID");
                note=next.length==0 ? "NO_TAG" : "RELATIVE_ONLY";
            }
            captured=at;
            lastAccepted=now;
            captureMs=cl; processingMs=tl; parseMs=parse;
            metrics.accept(now,age,cl+tl,parse);
            state=State.FRESH;
            return state;
        } catch (RuntimeException ex) {
            return fail(State.MALFORMED,"SDK_"+ex.getClass().getSimpleName());
        }
    }

    private boolean sameMembers(Member[] next) {
        if (members==null || next==null || members.length!=next.length) return false;
        for (int i=0;i<next.length;i++) if (!members[i].sameMeasurement(next[i])) return false;
        return true;
    }

    // The SDK reads "pipelineType", whereas some firmware only emits pTYPE.
    // If absent, rely on slot plus packet signature or 36h11 members.
    private boolean matchesType(String type) {
        if (type==null || type.isEmpty()) return true;
        if (mode==Mode.COLORS) return "Python".equalsIgnoreCase(type)
                || "pipe_python".equalsIgnoreCase(type) || "SnapScript".equalsIgnoreCase(type);
        return "Fiducial".equalsIgnoreCase(type) || "AprilTag".equalsIgnoreCase(type)
                || "AprilTags".equalsIgnoreCase(type) || "pipe_fiducial".equalsIgnoreCase(type)
                || "pipe_apriltag".equalsIgnoreCase(type);
    }

    private static Member member(LLResultTypes.FiducialResult f,long at) {
        if (f==null) return null;
        Pose3D pose=f.getTargetPoseCameraSpace();
        Position p=pose==null ? null : pose.getPosition();
        if (p!=null && p.unit==null) return null;
        double cm=p==null ? 1 : DistanceUnit.CM.fromUnit(p.unit,1);
        double x=Double.NaN, y=Double.NaN;
        List<List<Double>> corners=f.getTargetCorners();
        if (corners!=null && !corners.isEmpty()) {
            if (corners.size()!=4) return null;
            x=y=0;
            for (List<Double> xy:corners) {
                if (xy==null || xy.size()!=2) return null;
                double u=xy.get(0),v=xy.get(1);
                if (!(u>=0 && u<4096 && v>=0 && v<4096)) return null;
                x+=u*.25; y+=v*.25;
            }
        }
        return new Member(f.getFiducialId(),f.getFamily(),p==null?0:p.x*cm,p==null?0:p.y*cm,
                p==null?0:p.z*cm,f.getTargetXPixels(),f.getTargetYPixels(),f.getTargetArea(),at,x,y);
    }

    private boolean recent(long now) {
        return started && !closed && captured>=0 && now>=captured && now>=lastCall
            && now-captured<config.maxAgeMs;
    }
    public ColorDetections display(long now) { return recent(now) ? colors : null; }
    public boolean freshEvidence(long now) {
        return recent(now) && state==State.FRESH && nativeValid && colors!=null && colors.complete()
            && colors.total>0 && lastAccepted==now;
    }
    /** Optional, passive geometry only. The default profile has no surveyed mount. */
    public FloorObservation floor(long now,int index,boolean restingOnFloor,double centerCm,PoseEstimator history) {
        return FloorObservation.project(now,display(now),index,freshEvidence(now),config.maxAgeMs,
                config.mount,restingOnFloor,centerCm,history);
    }
    public int members(long now) { return recent(now) && members!=null ? members.length : 0; }
    public Member member(long now,int i) { return i>=0 && i<members(now) ? members[i] : null; }
    public Cluster cluster(long now,int i) {
        return recent(now) && clusters!=null && i>=0 && i<4 ? clusters[i] : null;
    }
    public String note() { return note; }
    public boolean stopFailed() { return closed && note.equals("STOP_FAILED"); }
    public int actualSlot() { return actualSlot; }
    double captureLatency(long now) { return recent(now) ? captureMs : Double.NaN; }
    double processingLatency(long now) { return recent(now) ? processingMs : Double.NaN; }
    double parseLatency(long now) { return recent(now) ? parseMs : Double.NaN; }
    boolean freshAt(long now) { return recent(now) && state==State.FRESH && lastAccepted==now; }
    int pollHz() { return config.pollHz; }
    int maxAgeMs() { return config.maxAgeMs; }
    public int expectedSlot() { return gate.slot; }
    public long age(long now) { return recent(now) ? now-captured : -1; }
    public int freshFrames() { return metrics.frames(); }
    public int interruptions() { return gate.interruptions; }
    public int repeats() { return gate.repeats; }
    public int drops() { return gate.dropped; }
    public double receiveHz() { return metrics.meanHz(); }
    public int lastSecond(long now) { return metrics.lastSecond(now); }
    public long worstGapMs(long now) { return metrics.worstGapMs(now); }
    public int ageMedianMs() { return metrics.ageMs(50); }
    public int ageP95Ms() { return metrics.ageMs(95); }
    public int pipelineP95Ms() { return metrics.pipelineMs(95); }
    public int parseP95Ms() { return metrics.parseMs(95); }
    public boolean nativeValid(long now) { return recent(now) && nativeValid; }

    @Override public void close() {
        if (closed) return;
        closed=true;
        clear(); actualSlot=-1; note="OFF"; state=State.OFFLINE;
        if (started) {
            try { device.stop(); }
            catch (RuntimeException e) { note="STOP_FAILED"; }
        }
        started=false;
    }
}

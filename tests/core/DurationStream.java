package tests;

import java.util.function.ObjLongConsumer;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import static tests.Rig.ok;

/**
 * Pure JVM input stream at 25 Hz. One mode for an entire match.
 * A duplicate may be displayed for the remainder of its original lifetime.
 * It never increments the number of new frames, primes a reset or refreshes the capture time.
 */
final class DurationStream implements ObjLongConsumer<Inputs> {
    private static final double[] OFFSETS={-16.51,-6.985,6.985,16.51};
    final FrameGate filter;
    final boolean tags;
    private final AprilTagLocalization tracker=new AprilTagLocalization(null);
    private long captured=-1;
    private ColorDetections items;
    private Cluster sticker;
    private String note="WAIT_USB";
    private boolean waiting;
    int recoveries,stable,warm,kept,seen,newColors,newTags;
    DurationStream(boolean tags) {
        this.tags=tags;
        LimelightConfig config=LimelightConfig.standard();
        filter=new FrameGate(config.slot(tags?Mode.APRILTAG:Mode.COLORS),config.maxAgeMs);
    }
    private void colors(int seq,int time) {
        double[] frame={ColorDetections.SIGNATURE,seq,2,1,.35+.10*Math.sin(time*.001),.66,.11,.93,
                320,240,1,0,1,2,0,0,3,.82,.32,.03,.81,0,0,0,0,0,0,0,0,0,0,-seq};
        items=ColorDetections.decode(frame,captured,CameraGeometry.LL3A_REFERENCE);
        ok(items!=null && items.visible()==2 && time-items.at(0).captureMs==25,"packet");
        note="COLORS";
        newColors++;
    }
    private void tags(int time) {
        int group=(time/5_000)%4,first=30+4*group;
        Member[] raw=new Member[4];
        for (int j=0;j<4;j++) {
            double x=OFFSETS[j]+3*Math.sin(.002*time);
            double u=226*x/120;
            raw[j]=new Member(first+j,"36h11",x,0,120,u,0,1,captured,u+160,120);
        }
        Cluster[] result=tracker.observe(captured,raw);
        ok(result!=null && result[group]!=null,"missing tag group");
        sticker=result[group];
        ok(sticker.first==first && sticker.percent==100 && sticker.captureMs==captured &&
                !sticker.fixedLandmark(),"false fixed pose");
        if (sticker.state==AprilTagLocalization.State.STABLE) stable++;
        note="RELATIVE_ONLY";
        newTags++;
    }
    private void clear(FrameGate.State state) {
        items=null; sticker=null;
        tracker.invalidate(); captured=-1;
        note=state.name();
        if (state==FrameGate.State.WARMING) warm++;
        if (seen>0) waiting=true;
    }
    @Override public void accept(Inputs in,long now) {
        if (in.stop || !in.link || !in.driver.linked || !in.observer.linked) return;
        int t=Math.toIntExact(now),u=t%10_000;
        FrameGate.State state;
        int seq=(u>=3_000 && u<3_400?t-u+3_000:t)/40+1;
        int slot=u>=9000 && u<9400 ? 8 : filter.slot;
        if (u>=1_600 && u<2_000) state=filter.reject(FrameGate.State.OFFLINE);
        else state=filter.check(t,slot,seq*40,tags?0:seq,u>=7_600 && u<8_000?300:10,9,6,2);
        if (state==FrameGate.State.FRESH) {
            captured=filter.captureMs;
            if (tags) tags(t); else colors(seq,t);
            if (waiting) { recoveries++; waiting=false; }
            seen++;
        } else if (state==FrameGate.State.DUPLICATE) {
            if (captured>=0 && t-captured<filter.maxAgeMs) kept++;
            else if (captured>=0) clear(filter.reject(FrameGate.State.STALE));
        } else clear(state);
        in.cameraNote=note;
        if (captured>=0) {
            in.colors=items; in.sticker=sticker;
            in.tagCount=sticker==null?0:4;
            in.cameraAgeMs=t-captured;
            ok((items==null)!=(sticker==null) && (tags==(sticker!=null)) &&
                    in.cameraAgeMs>=25 && in.cameraAgeMs<filter.maxAgeMs,"display age");
        } else ok(in.colors==null && in.sticker==null && in.tagCount==0 && in.cameraAgeMs<0,"retained target");
        if ((u>=1600 && u<2000) || (u>=7600 && u<8000) || (u>=9000 && u<9400))
            ok(captured<0,"fault evidence");
        ok(seen==filter.accepted && seen==newColors+newTags && recoveries<=filter.interruptions,"frame accounting");
    }
}

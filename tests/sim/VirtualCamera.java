package tests.sim;

import java.util.Arrays;
import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Intent;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import tests.sim.Journal.Event;
import tests.sim.Scenario.Fault;
import static tests.sim.Arena.*;

/** One delayed, synthetic pinhole view. Two virtual lenses for legibility on the tactics board.
 * It does not test the detector; the separate image benchmark tests pixels and the SDK parser. */
final class VirtualCamera {
    enum Status { WARM, FLOOR, TAG, STALE, OFF, PAUSED }
    static final int WIDTH=320, HEIGHT=240;
    static final double FOCAL=226;
    private static final double[] OFFSETS={-6.5*2.54,-2.75*2.54,2.75*2.54,6.5*2.54};
    private static final Member[] EMPTY=new Member[0];
    private static final double PITCH_TAG=Math.toRadians(43),PITCH_FLOOR=Math.toRadians(-18);
    private static final class View {
        final int[][] targets=new int[TOTAL+4][5];
        int at=-1, count;
        boolean tags;
        Member[] members=EMPTY;
        void add(int id,double x,double y,double radius,double confidence) {
            int[] a=targets[count++];
            a[0]=id; a[1]=(int)Math.round(x); a[2]=(int)Math.round(y);
            a[3]=(int)Math.max(1,Math.round(radius)); a[4]=(int)Math.round(confidence*100);
        }
    }
    private final Field field;
    private final Robot bot;
    private final boolean drawing;
    private final Random noise;
    private final AprilTagLocalization localizer=new AprilTagLocalization(null);
    private final Member[] work=new Member[4];
    private View received=new View(), pending=new View();
    private boolean interrupted;
    private double cx,cy,cos,sin,cp,sp,right,down,depth,u,v;
    Status status=Status.WARM;
    Cluster cluster;
    int frames,dropped,stable;
    VirtualCamera(Field field,boolean drawing) {
        this.field=field; this.drawing=drawing;
        bot=field.robots[field.s.main];
        noise=field.s.stream(61);
    }
    int at() { return received.at; }
    int count() { return valid() ? received.count : 0; }
    int[] target(int i) { return received.targets[i]; }
    boolean valid() { return status==Status.FLOOR || status==Status.TAG; }
    boolean stable() { return cluster!=null && cluster.state==AprilTagLocalization.State.STABLE; }
    private boolean project(double x,double y,double z) {
        double f=(x-cx)*cos+(y-cy)*sin;
        right=(x-cx)*sin-(y-cy)*cos;
        down=f*sp-(z-32)*cp;
        depth=f*cp+(z-32)*sp;
        if (f<5 || depth<15 || depth>260) return false;
        u=160+FOCAL*right/depth; v=120+FOCAL*down/depth;
        return u>=1 && u<319 && v>=1 && v<239;
    }
    private Member[] sticker(Hive h,View view) {
        if (h.moving()) return EMPTY;
        double drop=field.s.variant==Scenario.Variant.DIM ? .27 : .04;
        // Only a visible cluster gets per-member noise. Project along the actual field X axis.
        if (!project(h.x(),h.y(),125) || noise.nextDouble()<drop*.45) return EMPTY;
        int first=h.group(),n=0;
        for (int j=0;j<4;j++) {
            int id=first+j;
            double x=h.x()+((first==30 || first==42)?-1:1)*OFFSETS[j];
            if (!project(x,h.y(),125) || noise.nextDouble()<drop) continue;
            double sigma=.11+.001*depth;
            double px=FOCAL*AprilTagLocalization.SIDE_CM/depth;
            double sx=clamp(u+noise.nextGaussian()*.2,0,319),sy=clamp(v+noise.nextGaussian()*.2,0,239);
            work[n++]=new Member(id,"36h11",right+noise.nextGaussian()*sigma,down+noise.nextGaussian()*sigma,
                depth+noise.nextGaussian()*sigma,sx-160,120-sy,100*px*px/(320*240),view.at,sx,sy);
            if (drawing) view.add(-id,sx,sy,px*.5,1-drop);
        }
        return n==0 ? EMPTY : Arrays.copyOf(work,n);
    }
    private void floor(View view) {
        for (Piece b:field.balls) {
            if (b.place!=Piece.Place.FLOOR && b.place!=Piece.Place.ROLL
                    && !(b.place==Piece.Place.FLOWER && b.layer==0)) continue;
            if (project(b.x,b.y,b.z)) {
                double quality=clamp(.99-depth*.0016-(field.s.variant==Scenario.Variant.DIM?.18:0),0,1);
                view.add(b.id,u,v,b.r*FOCAL/depth,quality);
            }
        }
    }
    void capture(int t) {
        pending.at=-1;
        if (!MatchTimer.allowsMotion(t,t<MatchTimer.AUTO_MS) || field.s.fault(Fault.CAMERA,t) || field.s.fault(Fault.STALE,t)) return;
        pending.at=t; pending.count=0;
        pending.tags=t<MatchTimer.AUTO_MS || bot.intent==Intent.HIVE;
        Pose2 p=bot.pose;
        double pitch=pending.tags ? PITCH_TAG : PITCH_FLOOR;
        cos=Math.cos(p.heading); sin=Math.sin(p.heading);
        cx=p.x; cy=p.y;
        cp=Math.cos(pitch); sp=Math.sin(pitch);
        pending.members=pending.tags ? sticker(field.hives[bot.side],pending) : EMPTY;
        if (drawing && !pending.tags) floor(pending);
    }
    void read(int t) {
        cluster=null;
        if (!MatchTimer.allowsMotion(t,t<MatchTimer.AUTO_MS)) {
            status=Status.PAUSED;
            received.at=pending.at=-1;
        } else if (field.s.fault(Fault.CAMERA,t) || field.s.fault(Fault.STALE,t)) {
            status=field.s.fault(Fault.CAMERA,t) ? Status.OFF : Status.STALE;
            if (status==Status.OFF) received.at=-1;
            if (!interrupted) field.log.record(t,Event.CAMERA_LOST,bot.id,status.ordinal());
            interrupted=true;
            dropped++;
        } else if (pending.at<0 || t-pending.at>=180) {
            status=Status.WARM;
        } else {
            View tmp=received; received=pending; pending=tmp;
            status=received.tags?Status.TAG:Status.FLOOR;
            if (interrupted) field.log.record(t,Event.CAMERA_BACK,bot.id,status.ordinal());
            interrupted=false;
            frames++;
            Cluster[] found=localizer.observe(received.at,received.members);
            if (found!=null) for (Cluster c:found) if (c!=null) cluster=c;
            if (stable()) stable++;
            return;
        }
        localizer.invalidate();
    }
}

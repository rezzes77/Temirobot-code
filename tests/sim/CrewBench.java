package tests.sim;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.config.LimelightConfig;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.vision.FrameGate;
import static tests.sim.Arena.*;

/**
 * Empty practice lane, synthetic signed shaft response and a tray. No launcher
 * trajectory, scoring or RPM. Geometry does not calibrate a physical drivetrain.
 * The driver's report and the simulated ground truth are deliberately independent.
 */
final class CrewBench {
    private static final double[] X={74,109,76,87,105,84};
    private static final double[] Y={186,186,228,279,299,111};
    private static final double[] OFFSET={-16.51,-6.985,6.985,16.51};
    private static final int FLOOR=0, INSIDE=1, TRAY=2;
    private static final int PERIOD_MS=40;
    private final double[] x=X.clone(),y=Y.clone();
    private final int[] place=new int[X.length];
    private final AprilTagLocalization tracker=new AprilTagLocalization(null);
    private FrameGate gate;
    private final Member[] ids=new Member[4];
    private final double[] packet=new double[32];
    private final Pose2[] poses=new Pose2[3];
    private int captured=-1,next,contact=-1,dwell;
    private boolean reversed;
    private ColorDetections colors;
    private AprilTagLocalization.Cluster sticker;
    private int members;
    Pose2 center=new Pose2(36,186,0);
    int cargo,tray,bumps,misses,overfills;
    boolean usb=true;
    String camera="OFF";

    // Positive y on the pad means stick up. The T4 mix applies different signs per side.
    void advance(double[] motor,boolean opened) {
        double forward=.5*(motor[0]-motor[1]);
        double ccw=-.5*(motor[0]+motor[1]);
        Pose2 step=center.advance(54*forward*.02,2.10*ccw*.02);
        if (safeCenter(step.x,step.y) && step.x<=MID-ROBOT_R) center=step;
        else { center=new Pose2(center.x,center.y,step.heading); bumps++; }
        double cs=Math.cos(center.heading),sn=Math.sin(center.heading);
        if (opened && !remove(true)) misses++;
        if (motor[4]==Profile.MANUAL_OUT) {
            if (!reversed) remove(false);
            reversed=true;
        } else reversed=false;
        int candidate=-1;
        if (motor[4]==Profile.MANUAL_IN) for(int j=0;j<x.length;j++) {
            if (place[j]!=FLOOR) continue;
            double dx=x[j]-center.x,dy=y[j]-center.y;
            double depth=dx*cs+dy*sn,side=-dx*sn+dy*cs;
            if (depth>=11 && depth<=28 && Math.abs(side)<=9) { candidate=j;break; }
        }
        if (contact!=candidate) { contact=candidate; dwell=0; }
        if (candidate>=0 && ++dwell==5) {
            if (cargo>=BioBuzz.CAPACITY) overfills++;
            else { place[candidate]=INSIDE; cargo++; }
        }
        int held=0,out=0;
        for (int state:place) {
            if (state==INSIDE) held++;
            if (state==TRAY) out++;
        }
        check(held==cargo && out==tray && cargo<=BioBuzz.CAPACITY,"practice inventory");
    }
    private boolean remove(boolean feed) {
        for (int j=0;j<place.length;j++) if (place[j]==INSIDE) {
            if (feed) { tray++; place[j]=TRAY; }
            else {
                place[j]=FLOOR;
                x[j]=clamp(center.x+24*Math.cos(center.heading),4,SIZE-4);
                y[j]=clamp(center.y+24*Math.sin(center.heading),4,SIZE-4);
            }
            cargo--;
            return true;
        }
        return false;
    }
    boolean inZone() { return lz(0,center.x,center.y,ROBOT_R); }

    // One remembered pose per tick, with 40 ms delivery delay. The practice floor is not a legal match setup.
    void observe(Inputs i,int ms,Mode mode) {
        poses[ms/20%3]=center;
        if (mode==null) return;
        LimelightConfig config=LimelightConfig.standard();
        int slot=config.slot(mode);
        if (gate==null || gate.slot!=slot) gate=new FrameGate(slot,config.maxAgeMs);
        if (!usb) {
            gate.reject(FrameGate.State.OFFLINE); tracker.invalidate();
            captured=-1; members=0; colors=null; sticker=null;
            i.cameraNote=camera="USB"; return;
        }
        if (ms>=next) {
            next=ms+PERIOD_MS;
            int seq=ms/PERIOD_MS+1;
            FrameGate.State state=gate.check(ms,slot,seq*PERIOD_MS,mode==Mode.COLORS?seq:0,20,12,8,1);
            captured=-1; colors=null; sticker=null; members=0;
            if (state==FrameGate.State.FRESH) {
                captured=(int)gate.captureMs;
                Pose2 old=poses[captured/20%3];
                if (mode==Mode.COLORS) balls(old,seq);
                else tags(old);
            } else camera="WARMING";
        }
        i.cameraNote=camera;
        if (captured>=0) {
            i.cameraAgeMs=ms-captured;
            i.colors=colors; i.sticker=sticker; i.tagCount=members;
        }
    }
    private void balls(Pose2 old,int seq) {
        Arrays.fill(packet,0);
        packet[0]=ColorDetections.SIGNATURE; packet[1]=seq;
        packet[8]=320; packet[9]=240; packet[31]=-seq;
        double cs=Math.cos(old.heading),sn=Math.sin(old.heading);
        int n=0;
        for (int j=0;j<x.length;j++) {
            if (place[j]!=FLOOR) continue;
            double dx=x[j]-old.x,dy=y[j]-old.y;
            double f=dx*cs+dy*sn,right=dx*sn-dy*cs;
            if (f<20 || f>155 || Math.abs(right)>.62*f) continue;
            if (n<4) {
                int p=n==0?3:16+(n-1)*5;
                packet[p]=1; packet[p+1]=.5+.7*right/f;
                packet[p+2]=.35+12/f;
                packet[p+3]=4.96/f; packet[p+4]=.93-.001*f;
            }
            n++;
        }
        packet[2]=packet[10]=n; packet[13]=Math.min(n,4);
        colors=ColorDetections.decode(packet,captured,CameraGeometry.LL3A_REFERENCE);
        // Two dropped items can occupy exactly the same schematic point. Ambiguous data is never evidence.
        camera=colors==null?"COLOR_PACKET":n==0?"CLEAR":n>4?"TOP_4_ONLY":"COLORS";
    }
    private void tags(Pose2 old) {
        // Exercise the actual cluster tracker with a synthetic stationary group at the training jig.
        double cs=Math.cos(old.heading),sn=Math.sin(old.heading);
        for (int j=0;j<4;j++) {
            double dx=hiveX(0)-old.x,dy=hiveY(0,0)-old.y-OFFSET[j];
            double f=dx*cs+dy*sn,right=dx*sn-dy*cs;
            if(f<22 || f>230 || Math.abs(right)>.68*f) continue;
            double u=226*right/f;
            ids[members++]=new Member(34+j,"36h11",right,0,f,u,0,1,captured,u+160,120);
        }
        AprilTagLocalization.Cluster[] groups=tracker.observe(captured,Arrays.copyOf(ids,members));
        sticker=groups==null?null:groups[1];
        camera=members==0?"NO_TAG":"RELATIVE_ONLY";
    }
    void objects(StringBuilder out) {
        out.append('[');
        for(int j=0;j<x.length;j++) {
            if (j>0) out.append(',');
            out.append('[').append(Trace.mm(x[j])).append(',').append(Trace.mm(y[j])).append(',').append(place[j]).append(']');
        }
        out.append(']');
    }
    void targets(StringBuilder out) {
        out.append('[');
        if (colors!=null && usb) for(int j=0;j<colors.visible();j++) {
            if(j!=0) out.append(',');
            ColorDetections.Detection d=colors.at(j);
            out.append('[').append(1).append(',').append(Math.round(d.xPx)).append(',')
                .append(Math.round(d.yPx)).append(',').append(Math.round(d.diameterPx)).append(']');
        }
        else if (usb) for(int j=0;j<members;j++) {
            Member d=ids[j];
            if(j!=0) out.append(',');
            out.append('[').append(d.id).append(',').append(Math.round(d.xPx)).append(",120,")
                .append(Math.round(226*AprilTagLocalization.SIDE_CM/d.forward)).append(']');
        }
        out.append(']');
    }
}

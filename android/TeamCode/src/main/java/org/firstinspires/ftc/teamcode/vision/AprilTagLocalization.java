package org.firstinspires.ftc.teamcode.vision;

import java.util.Locale;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;

/**
 * Diagnostic, camera-relative BIOBUZZ sticker locations from Limelight single tags.
 * This is not the SDK's UVC cluster opening pose. Nothing in this class yields a FIELD pose.
 * Axes of the input translations are camera right, down, forward. Distances here are cm.
 */
public final class AprilTagLocalization {
    public static final double SIDE_CM=3.25*2.54;
    private static final double[] X_INCH={-6.5,-2.75,2.75,6.5}; // §9.9, Figure 9-15
    public enum State { NONE, SINGLE, NO_POSE, GEOMETRY, TRACKING, STABLE, MOVING, REACQUIRE }
    public static int group(int id) { return id>=30 && id<=45 ? 30+4*((id-30)/4) : -1; }
    public static Alliance alliance(int id) {
        int first=group(id);
        return first<0 ? Alliance.UNKNOWN : first<38 ? Alliance.RED : Alliance.BLUE;
    }
    public static boolean family(String value) {
        if (value==null || value.length()>40) return false;
        String s=value.trim().toLowerCase(Locale.ROOT).replace(" ","").replace("_","").replace("-","");
        return s.equals("36h11") || s.equals("tag36h11") || s.equals("apriltag36h11")
            || s.equals("apriltagclassic36h11");
    }

    public static final class Member {
        public final int id;
        public final double right,down,forward,offsetXPx,offsetYPx,areaPercent;
        public final long captureMs;
        public final double xPx,yPx;
        public final String family;
        public Member(int id,String family,double right,double down,double forward,
                      double offsetXPx,double offsetYPx,double areaPercent) {
            this(id,family,right,down,forward,offsetXPx,offsetYPx,areaPercent,-1,Double.NaN,Double.NaN);
        }
        public Member(int id,String family,double right,double down,double forward,
                      double offsetXPx,double offsetYPx,double areaPercent,long at,double x,double y) {
            this.id=id; this.family=family; this.right=right; this.down=down; this.forward=forward;
            this.offsetXPx=offsetXPx; this.offsetYPx=offsetYPx; this.areaPercent=areaPercent;
            this.captureMs=at; this.xPx=x; this.yPx=y;
        }
        public boolean hasImageCenter() { return xPx>=0 && xPx<4096 && yPx>=0 && yPx<4096; }
        /** Compare observations from the same camera frame, excluding host receipt time. */
        public boolean sameMeasurement(Member other) {
            return other!=null && id==other.id && family!=null && family.equals(other.family)
                && right==other.right && down==other.down && forward==other.forward
                && offsetXPx==other.offsetXPx && offsetYPx==other.offsetYPx && areaPercent==other.areaPercent
                && Double.compare(xPx,other.xPx)==0 && Double.compare(yPx,other.yPx)==0;
        }
        public boolean valid() {
            return group(id)>=0 && AprilTagLocalization.family(family)
                && (hasImageCenter() || (Double.isNaN(xPx) && Double.isNaN(yPx)))
                && Math.abs(offsetXPx)<=4096 && Math.abs(offsetYPx)<=4096 && areaPercent>0 && areaPercent<=100
                && Double.isFinite(right) && Double.isFinite(down) && Double.isFinite(forward)
                && (hasPose() || (right==0 && down==0 && forward==0));
        }
        public boolean hasPose() {
            return Math.abs(right)<=600 && Math.abs(down)<=600 && forward>0 && forward<=600;
        }
    }

    public static final class Cluster {
        public final int first,mask,percent;
        public final State state;
        public final long captureMs;
        public final double right,down,forward,residualCm,rollDeg,confidence;
        public final CameraGeometry.BodyPoint body;
        Cluster(int first,int mask,State state,long at,double x,double y,double z,
                double residual,double roll,CameraGeometry.Mount mount) {
            this.first=first; this.mask=mask; this.state=state; captureMs=at;
            percent=Integer.bitCount(mask)*25;
            right=x; down=y; forward=z; residualCm=residual; rollDeg=roll;
            // A conservative quality index, not a probability or a field-location accuracy.
            confidence=state==State.STABLE ? percent*.01*Math.max(0,1-residual/6) : 0;
            body=mount==null ? null : mount.fromCamera(x,y,z);
        }
        public boolean hasStickerCenter() { return Double.isFinite(forward); }
        public boolean includes(int id) { return group(id)==first && (mask & (1<<(id-first)))!=0; }
        public boolean fixedLandmark() { return false; }
    }

    private final CameraGeometry.Mount mount;
    private final Cluster[] last=new Cluster[4];
    private final Cluster[] reference=new Cluster[4];
    private final int[] streak=new int[4];
    private final long[] began=new long[4];
    private final boolean[] lost=new boolean[4];
    private long prior=-1;

    public AprilTagLocalization(CameraGeometry.Mount mount) { this.mount=mount; }
    private void forget(int index) {
        if (last[index]!=null) lost[index]=true;
        last[index]=reference[index]=null;
        streak[index]=0;
    }
    public void invalidate() {
        for (int i=0;i<4;i++) forget(i);
        prior=-1;
    }

    /** Only validated, unique, fresh, same-frame observations are admitted. */
    public Cluster[] observe(long captureMs, Member[] members) {
        if (captureMs<0 || captureMs<=prior || members==null || members.length>16) return invalid();
        int seen=0;
        for (Member m:members) {
            if (m==null || !m.valid() || (m.captureMs!=-1 && m.captureMs!=captureMs)) return invalid();
            int bit=1<<(m.id-30);
            if ((seen&bit)!=0) return invalid();
            seen|=bit;
        }
        if (prior>=0 && captureMs-prior>=200) invalidate();
        prior=captureMs;
        Cluster[] result=new Cluster[4];
        for (int i=0;i<4;i++) {
            int mask=(seen>>(i*4))&15;
            if (mask==0) { forget(i); continue; }
            result[i]=fit(i,mask,captureMs,members);
        }
        return result;
    }

    private Cluster[] invalid() { invalidate(); return null; }

    private Cluster unavailable(int i,int mask,State status,long at) {
        forget(i);
        return new Cluster(30+i*4,mask,status,at,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null);
    }

    private static double norm(double x,double y,double z) { return Math.sqrt(x*x+y*y+z*z); }

    /** The four printed centers are collinear. Regress each camera axis against its
     * known signed displacement; the intercept is the sticker center, even for asymmetric subsets. */
    private Cluster fit(int i,int mask,long at,Member[] members) {
        int first=30+4*i, n=Integer.bitCount(mask);
        double sx=0,sy=0,sz=0,st=0,stt=0,tx=0,ty=0,tz=0;
        for (Member m:members) if (group(m.id)==first) {
            if (!m.hasPose()) return unavailable(i,mask,State.NO_POSE,at);
            double t=X_INCH[m.id-first]*2.54;
            st+=t; stt+=t*t;
            sx+=m.right; sy+=m.down; sz+=m.forward;
            tx+=t*m.right; ty+=t*m.down; tz+=t*m.forward;
        }
        if (n<2) return unavailable(i,mask,State.SINGLE,at);
        double div=n*stt-st*st;
        double dx=(n*tx-st*sx)/div,dy=(n*ty-st*sy)/div,dz=(n*tz-st*sz)/div;
        double scale=norm(dx,dy,dz);
        double x=(sx-dx*st)/n,y=(sy-dy*st)/n,z=(sz-dz*st)/n;
        double error=0;
        for (Member m:members) if (group(m.id)==first) {
            double t=X_INCH[m.id-first]*2.54;
            error=Math.max(error,norm(m.right-x-dx*t,m.down-y-dy*t,m.forward-z-dz*t));
        }
        if (!(scale>=.68 && scale<=1.32 && z>0 && z<=600 && error<6 && Math.hypot(dx,dy)>.18))
            return unavailable(i,mask,State.GEOMETRY,at);
        double roll=Math.toDegrees(Math.atan2(dy,dx));
        Cluster old=last[i], origin=reference[i];
        boolean jump=old!=null && (moved(old,x,y,z,roll,8,15) || moved(origin,x,y,z,roll,9,17));
        if (old==null || jump) { streak[i]=0; began[i]=at; }
        if (jump) lost[i]=true;
        streak[i]++;
        boolean stable=streak[i]>=3 && at-began[i]>=80;
        if (stable) lost[i]=false;
        State state=jump ? State.MOVING : stable ? State.STABLE : lost[i] ? State.REACQUIRE : State.TRACKING;
        last[i]=new Cluster(first,mask,state,at,x,y,z,error,roll,mount);
        if (old==null || jump) reference[i]=last[i];
        return last[i];
    }

    private static boolean moved(Cluster a,double x,double y,double z,double roll,double cm,double degrees) {
        return norm(a.right-x,a.down-y,a.forward-z)>cm
                || Math.abs(Math.IEEEremainder(a.rollDeg-roll,360))>degrees;
    }
}

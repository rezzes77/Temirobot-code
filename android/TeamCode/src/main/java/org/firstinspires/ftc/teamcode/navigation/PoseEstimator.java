package org.firstinspires.ftc.teamcode.navigation;

import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;

/**
 * Incremental differential odometry, optional absolute heading and delayed lab measurements.
 * No hardware access. Missing calibration must be represented by no estimator, never guessed.
 * Standard deviations are engineering uncertainty indicators, not certified error bounds.
 */
public final class PoseEstimator {
    public enum Status { UNINITIALIZED, WHEELS, FUSED, IMU_REJECTED, LOST }
    public enum Fix { ADDED, OFF, NOT_FIXED, STALE, DUPLICATE, OUTLIER, BAD_DATA }
    public static final int HISTORY=64, MAX_FIX_AGE_MS=320;
    public static final class Model {
        public final double trackCm,maxWheelCmPerSec,headingWeight;
        public final int maxGapMs,labTag;
        public Model(double trackCm,double maxWheelCmPerSec,double headingWeight,int maxGapMs,int labTag) {
            if (!(trackCm>4 && trackCm<=100 && maxWheelCmPerSec>0 && maxWheelCmPerSec<=600
                    && headingWeight>=0 && headingWeight<=1 && maxGapMs>=10 && maxGapMs<=250
                    && labTag>=-1 && labTag<587 && AprilTagLocalization.group(labTag)<0))
                throw new IllegalArgumentException("estimator calibration or lab reference");
            this.trackCm=trackCm; this.maxWheelCmPerSec=maxWheelCmPerSec;
            this.headingWeight=headingWeight; this.maxGapMs=maxGapMs; this.labTag=labTag;
        }
    }
    private final Model model;
    private final Pose2[] samples=new Pose2[HISTORY];
    private final long[] times=new long[HISTORY];
    private final double[] variance=new double[HISTORY], yawVar=new double[HISTORY];
    private int head=-1,size;
    private long lastFix=-1;
    private Status status=Status.UNINITIALIZED;
    private String reason="START_POSE";
    private int imuDrops,fixes;
    private double imuAlignment;
    private boolean aligned;

    public PoseEstimator(Model model) {
        if (model==null) throw new IllegalArgumentException("model");
        this.model=model;
    }
    public void reset(long at,Pose2 initial,double imuYawRad) {
        if (at<0 || !plausible(initial)) throw new IllegalArgumentException("initial pose");
        java.util.Arrays.fill(samples,null);
        size=0; head=-1; lastFix=-1; imuDrops=fixes=0;
        aligned=model.headingWeight>0 && angle(imuYawRad);
        imuAlignment=aligned ? Pose2.wrap(initial.heading-imuYawRad) : 0;
        status=aligned ? Status.FUSED : Status.WHEELS;
        reason="";
        append(at,initial,.25,sq(Math.toRadians(.6)));
    }
    private static boolean plausible(Pose2 p) { return p!=null && Math.abs(p.x)<=800 && Math.abs(p.y)<=800; }
    private static boolean angle(double a) { return Double.isFinite(a) && Math.abs(a)<=Math.PI+.001; }
    private static double sq(double v) { return v*v; }
    private void append(long t,Pose2 pose,double v,double a) {
        head=(head+1)%HISTORY;
        size=Math.min(HISTORY,size+1);
        times[head]=t; samples[head]=pose; variance[head]=v; yawVar[head]=a;
    }
    public Status status() { return status; }
    public int imuDrops() { return imuDrops; }
    public int fixes() { return fixes; }
    public int historySize() { return size; }
    public String reason() { return reason; }
    public boolean valid() { return head>=0 && status!=Status.LOST; }
    public Pose2 pose() { return valid() ? samples[head] : null; }
    public long timestamp() { return valid() ? times[head] : -1; }
    public double sigmaCm() { return valid() ? Math.sqrt(variance[head]) : Double.POSITIVE_INFINITY; }
    public double sigmaYawRad() { return valid() ? Math.sqrt(yawVar[head]) : Double.POSITIVE_INFINITY; }
    public boolean recent(long now) {
        return valid() && now>=times[head] && now-times[head]<model.maxGapMs;
    }
    public void invalidate(String detail) {
        status=Status.LOST; reason=detail==null ? "LOST" : detail;
        size=0; head=-1; aligned=false;
    }
    private Status lost(String why) { invalidate(why); return status; }

    /** Signed wheel travel in cm, already corrected for encoder direction and scale. */
    public Status predict(long now,double leftCm,double rightCm,double imuYawRad) {
        if (!valid()) return status;
        long dt=now-times[head];
        if (now<0 || dt<=0 || dt>model.maxGapMs) return lost("SAMPLE_TIME");
        double limit=.35+model.maxWheelCmPerSec*dt*.001;
        if (!(Math.abs(leftCm)<=limit && Math.abs(rightCm)<=limit)) return lost("WHEEL_STEP");
        double ds=(leftCm+rightCm)*.5, turn=(rightCm-leftCm)/model.trackCm;
        if (Math.abs(turn)>Math.PI/2) return lost("TURN_ALIAS");
        Pose2 p=samples[head];
        double direction=turn;
        double varYaw=yawVar[head]+sq(Math.toRadians(.25))*Math.abs(ds)+sq(.045)*Math.abs(turn)+.00000002*dt;
        status=Status.WHEELS;
        if (model.headingWeight>0) {
            if (!aligned && angle(imuYawRad)) {
                // The first recovered reading establishes a local reference, not a pose jump.
                aligned=true;
                imuAlignment=Pose2.wrap(p.heading+turn-imuYawRad);
            } else if (aligned && angle(imuYawRad)) {
                double error=Pose2.wrap(imuYawRad+imuAlignment-(p.heading+turn));
                if (Math.abs(error)<Math.toRadians(20)+.25*Math.abs(turn)) {
                    double gain=model.headingWeight;
                    direction+=gain*error;
                    varYaw=sq(1-gain)*varYaw+sq(gain*Math.toRadians(1));
                    status=Status.FUSED;
                } else status=Status.IMU_REJECTED;
            } else status=Status.IMU_REJECTED;
            if (status==Status.IMU_REJECTED) imuDrops++;
        }
        Pose2 next=p.advance(ds,direction);
        if (!plausible(next)) return lost("OUT_OF_RANGE");
        double var=variance[head]+Math.abs(ds)*(.035+Math.min(1,varYaw*35))+.20*Math.abs(turn);
        append(now,next,var,varYaw);
        return status;
    }

    private int index(int offset) { return (head+HISTORY-offset)%HISTORY; }
    private int before(long t) {
        for (int i=0;i<size;i++) if (times[index(i)]<=t) return i;
        return -1;
    }
    private double fraction(int at,long t) {
        int j=index(at);
        return times[j]==t ? 0 : (double)(t-times[j])/(times[index(at-1)]-times[j]);
    }
    public Pose2 at(long t) {
        if (!valid() || t<0 || t>times[head]) return null;
        int a=before(t);
        if (a<0) return null;
        double fraction=fraction(a,t);
        Pose2 prev=samples[index(a)];
        return fraction==0 ? prev : prev.interpolate(samples[index(a-1)],fraction);
    }

    /** Only a surveyed, stationary lab target outside the seasonal ID range is eligible.
     * The measurement is an independently reconstructed robot FIELD pose at captureMs.
     * A CELL/member translation cannot be supplied as an absolute fix.
     */
    public Fix correct(long now,long captureMs,int id,boolean surveyed,Pose2 observed,double stdCm,double stdYawRad) {
        if (!valid() || model.labTag<0) return Fix.OFF;
        if (!surveyed || id!=model.labTag || AprilTagLocalization.group(id)>=0) return Fix.NOT_FIXED;
        if (!(plausible(observed) && stdCm>=.2 && stdCm<=30 && stdYawRad>=.001 && stdYawRad<=.6))
            return Fix.BAD_DATA;
        if (!recent(now) || captureMs<0 || captureMs>times[head] || now-captureMs>=MAX_FIX_AGE_MS) return Fix.STALE;
        if (captureMs<=lastFix) return Fix.DUPLICATE;
        int a=before(captureMs);
        if (a<0) return Fix.STALE;
        Pose2 old=at(captureMs);
        double f=fraction(a,captureMs);
        int j=index(a),k=f==0 ? j : index(a-1);
        double v=variance[j]+(variance[k]-variance[j])*f;
        double w=yawVar[j]+(yawVar[k]-yawVar[j])*f;
        double vx=observed.x-old.x,vy=observed.y-old.y,dh=Pose2.wrap(observed.heading-old.heading);
        double distanceSq=vx*vx+vy*vy;
        if (distanceSq>35*35 || Math.abs(dh)>Math.toRadians(24)
                || distanceSq>25*(v+sq(stdCm)) || dh*dh>25*(w+sq(stdYawRad))) return Fix.OUTLIER;
        double gain=v/(v+sq(stdCm)),gYaw=w/(w+sq(stdYawRad));
        double change=gYaw*dh;
        double cx=old.x+gain*vx, cy=old.y+gain*vy, c=Math.cos(change),s=Math.sin(change);
        // Rigidly transform the retained increments, preserving all motion since exposure.
        // Keep the corrected pose at the interpolation time as the oldest history entry.
        Pose2 anchor=new Pose2(cx,cy,old.heading+change);
        if (!plausible(anchor)) return Fix.OUTLIER;
        for (int i=0;i<a;i++) {
            Pose2 p=samples[index(i)];
            double x=p.x-old.x,y=p.y-old.y;
            if (Math.abs(cx+c*x-s*y)>800 || Math.abs(cy+s*x+c*y)>800) return Fix.OUTLIER;
        }
        for (int i=0;i<a;i++) {
            int at=index(i);
            Pose2 p=samples[at];
            double x=p.x-old.x,y=p.y-old.y;
            samples[at]=new Pose2(cx+c*x-s*y,cy+s*x+c*y,p.heading+change);
            variance[at]=Math.max(0,variance[at]-v*gain);
            yawVar[at]=Math.max(0,yawVar[at]-w*gYaw);
        }
        times[j]=captureMs;
        samples[j]=anchor;
        variance[j]=v*(1-gain); yawVar[j]=w*(1-gYaw);
        size=a+1; lastFix=captureMs; fixes++;
        if (aligned) imuAlignment=Pose2.wrap(imuAlignment+change);
        return Fix.ADDED;
    }
}

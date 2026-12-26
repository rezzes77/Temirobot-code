package org.firstinspires.ftc.teamcode.navigation;

import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;

/**
 * A passive measurement in centimetres. Only meaningful for a stationary target whose centre
 * height and support by the surveyed floor were established independently. Never a robot pose fix.
 */
public final class FloorObservation {
    public enum State { NO_CALIBRATION, UNCONFIRMED_PLANE, INVALID_FRAME, EXPIRED, NO_POSE,
                        NO_HISTORY, GEOMETRY, BEHIND, MEASURED }
    public final State state;
    public final Element type;
    public final long captureMs, observedMs;
    /** At exposure, relative to the chassis then. */
    public final double oldForward,oldLeft;
    /** Projected on the field at exposure, then re-expressed in the current body frame. */
    public final double fieldX,fieldY,forward,left;
    public final int sequence;
    private FloorObservation(State why) {
        state=why; type=Element.UNKNOWN; captureMs=observedMs=-1; sequence=-1;
        oldForward=oldLeft=fieldX=fieldY=forward=left=Double.NaN;
    }
    private FloorObservation(ColorDetections frame,ColorDetections.Detection d,long now,
                             CameraGeometry.BodyPoint p,double x,double y,double f,double l) {
        state=State.MEASURED; type=d.type; captureMs=d.captureMs; observedMs=now; sequence=frame.sequence;
        oldForward=p.forwardCm; oldLeft=p.leftCm;
        fieldX=x; fieldY=y; forward=f; left=l;
    }
    public boolean measured() { return state==State.MEASURED; }
    public double bearingDeg() { return Math.toDegrees(Math.atan2(left,forward)); }
    public double rangeCm() { return Math.hypot(forward,left); }

    /** The admission bit belongs to the single fresh sample in the calling cycle. No dead reckoning
     * beyond the newest pose, no extrapolation across a lost fix, no inference from a missing ball. */
    public static FloorObservation project(long now,ColorDetections frame,int index,boolean admitted,int ttlMs,
            CameraGeometry.Mount mount,boolean restingOnFloor,double centerCm,PoseEstimator history) {
        if (mount==null) return new FloorObservation(State.NO_CALIBRATION);
        if (!restingOnFloor || !(centerCm>0 && centerCm<100)) return new FloorObservation(State.UNCONFIRMED_PLANE);
        if (!admitted || frame==null || !frame.complete() || index<0 || index>=frame.visible()
                || frame.at(index).ray==null) return new FloorObservation(State.INVALID_FRAME);
        ColorDetections.Detection d=frame.at(index);
        if (ttlMs<35 || ttlMs>500 || d.captureMs<0 || now<d.captureMs || now-d.captureMs>=ttlMs)
            return new FloorObservation(State.EXPIRED);
        if (history==null || !history.valid() || history.timestamp()!=now)
            return new FloorObservation(State.NO_POSE);
        Pose2 past=history.at(d.captureMs),current=history.pose();
        if (past==null) return new FloorObservation(State.NO_HISTORY);
        CameraGeometry.BodyPoint p=mount.floor(d.ray,centerCm);
        if (p==null) return new FloorObservation(State.GEOMETRY);
        double c=Math.cos(past.heading),s=Math.sin(past.heading);
        double x=past.x+c*p.forwardCm-s*p.leftCm;
        double y=past.y+s*p.forwardCm+c*p.leftCm;
        c=Math.cos(current.heading); s=Math.sin(current.heading);
        double dx=x-current.x,dy=y-current.y;
        double f=dx*c+dy*s,l=dy*c-dx*s;
        if (!(p.forwardCm>0 && f>0)) return new FloorObservation(State.BEHIND);
        return new FloorObservation(frame,d,now,p,x,y,f,l);
    }
}

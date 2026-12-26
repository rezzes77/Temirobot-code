package org.firstinspires.ftc.teamcode.strategy;

import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Point;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;

/** High-level, software-only match plan. A study opportunity is a numbered token
 * for a virtual field. There are no motor powers, gate settings or device bindings.
 */
public final class AutonomousManager {
    public enum Profile { CONSERVATIVE, BALANCED, NAVIGATION, PARKING }
    public enum Stage { SETUP, ROUTE, OBSERVE, WAIT_ACK, PARK, DONE, STOP }
    public enum Reason {
        START, CHECKPOINT, VIEW, PENDING, COMPLETED, BUDGET, NO_VIEW, IMU_LIMIT,
        LOAD_LIMIT, SENSOR, LOST, CLOCK, CANCEL, BLOCKED, TIME_LIMIT, LATE_ACK, STALLED, BAD_ACK, VETO,
        DIVERGENCE
    }
    public static final class Course {
        public final Alliance side;
        public final Point park;
        private final Point[] path;
        public Course(Alliance side,Point park,Point... path) {
            if (!BioBuzz.known(side) || park==null || path==null || path.length>10)
                throw new IllegalArgumentException("course");
            for (Point p:path) if (p==null) throw new IllegalArgumentException("empty waypoint");
            this.side=side; this.park=park; this.path=path.clone();
        }
        public int length() { return path.length; }
        public Point waypoint(int i) { return path[i]; }
    }
    public static final class Limits {
        public final int parkMs,attemptMs,stopMs,progressMs,visionWaitMs,sampleMs;
        public final double maxErrorCm,maxYawRad;
        public Limits(int parkMs,int attemptMs,int stopMs,int progressMs,int visionWaitMs,int sampleMs,
                      double maxErrorCm,double maxYawRad) {
            if (!(parkMs>=500 && parkMs<=24000 && attemptMs>=100 && attemptMs<=10000
                    && stopMs>=300 && stopMs<=3000 && progressMs>=500 && progressMs<=6000
                    && visionWaitMs>=250 && visionWaitMs<=5000 && sampleMs>=20 && sampleMs<=250
                    && maxErrorCm>0 && maxErrorCm<=30 && maxYawRad>0 && maxYawRad<=.8))
                throw new IllegalArgumentException("safety envelope");
            this.parkMs=parkMs; this.attemptMs=attemptMs; this.stopMs=stopMs;
            this.progressMs=progressMs; this.visionWaitMs=visionWaitMs; this.sampleMs=sampleMs;
            this.maxErrorCm=maxErrorCm; this.maxYawRad=maxYawRad;
        }
    }
    public static final class Frame {
        public Pose2 pose;
        public long poseAt=-1, tagAt=-1;
        public double sigmaCm=Double.NaN,sigmaYaw=Double.NaN,confidence;
        public boolean encoders,imu,clear,cancel,stationary,tagStable,atTarget,odometryFault;
        /** One-tick, positive confirmation that a virtual offer was refused BEFORE any transfer. */
        public boolean veto;
        public int pollen=-1,tag=-1,ack;
    }

    private final Limits limits;
    private final Profile profile;
    private final Course course;
    private Stage stage=Stage.SETUP;
    private Reason reason=Reason.START,detour;
    private long last=-1,entered,lastProgress,viewAt=-1;
    private double best=Double.POSITIVE_INFINITY;
    private int index,offers,settled,seen,viewGroup=-1;
    private boolean opportunity;
    public AutonomousManager(Profile profile,Course course,Limits limits) {
        if (profile==null || course==null || limits==null ||
                (profile!=Profile.PARKING && course.length()==0)) throw new IllegalArgumentException("auto");
        this.profile=profile; this.course=course; this.limits=limits;
    }
    public Stage stage() { return stage; }
    public Reason reason() { return reason; }
    public Reason detour() { return detour; }
    public boolean terminal() { return stage==Stage.DONE || stage==Stage.STOP; }
    public int offers() { return offers; }
    public int index() { return index; }
    public boolean offered() { return opportunity; }
    public Point goal() {
        if (stage==Stage.PARK) return course.park;
        return stage==Stage.ROUTE ? course.waypoint(index) : null;
    }
    private Stage change(long now,Stage next,Reason why) {
        stage=next; reason=why;
        entered=lastProgress=now;
        settled=seen=0; best=Double.POSITIVE_INFINITY; viewAt=-1; viewGroup=-1;
        return next;
    }
    private Stage usePark(long now,Reason why) {
        if (why!=Reason.CHECKPOINT && why!=Reason.COMPLETED && why!=Reason.START) detour=why;
        return change(now,Stage.PARK,why);
    }
    private Stage stop(long now,Reason why) {
        opportunity=false;
        return change(now,Stage.STOP,why);
    }
    public Stage cancel() { return terminal()?stage:stop(Math.max(0,last),Reason.CANCEL); }

    private boolean visible(long now,Frame f) {
        return f.tagAt>=entered && f.tagAt<=now && now-f.tagAt<180 && f.tagStable
                && f.confidence>=.65 && f.confidence<=1 && AprilTagLocalization.alliance(f.tag)==course.side;
    }

    /** Elapsed time must be measured from START. Only the caller decides how to visualize a token. */
    public Stage step(long now,Frame f) {
        opportunity=false;
        if (terminal()) return stage;
        if (now<0 || (last>=0 && (now<=last || now-last>limits.sampleMs))) return stop(now,Reason.CLOCK);
        last=now;
        if (f==null || f.cancel) return stop(now,Reason.CANCEL);
        long remaining=MatchTimer.AUTO_MS-now;
        if (remaining<=limits.stopMs) return stop(now,Reason.TIME_LIMIT);
        if (!f.encoders) return stop(now,Reason.SENSOR);
        if (f.odometryFault) return stop(now,Reason.DIVERGENCE);
        if (f.pose==null || f.poseAt<0 || f.poseAt>now || now-f.poseAt>=limits.sampleMs
                || !(f.sigmaCm>=0 && f.sigmaCm<=limits.maxErrorCm
                && f.sigmaYaw>=0 && f.sigmaYaw<=limits.maxYawRad)) return stop(now,Reason.LOST);
        if (!f.clear) return stop(now,Reason.BLOCKED);
        if (f.ack<offers-(stage==Stage.WAIT_ACK?1:0) || f.ack>offers
                || f.veto && (stage!=Stage.WAIT_ACK || f.ack!=offers)) return stop(now,Reason.BAD_ACK);
        if ((stage==Stage.OBSERVE || stage==Stage.WAIT_ACK)
                && !course.waypoint(course.length()-1).contains(f.pose)) return stop(now,Reason.LOST);
        if (stage==Stage.WAIT_ACK) {
            if (now-entered>=limits.attemptMs) return stop(now,Reason.LATE_ACK);
            if (f.ack!=offers) return stage;
            if (f.veto) return usePark(now,Reason.VETO);
            if (f.pollen==0 || offers>=BioBuzz.PRELOAD) return usePark(now,Reason.COMPLETED);
            change(now,Stage.OBSERVE,Reason.VIEW);
        }
        if (stage!=Stage.PARK) {
            if (!f.imu && (profile==Profile.NAVIGATION || profile==Profile.BALANCED))
                return usePark(now,Reason.IMU_LIMIT);
            if (remaining<=(long)limits.parkMs+limits.stopMs) return usePark(now,Reason.BUDGET);
        }
        switch (stage) {
            case SETUP:
                if (profile==Profile.PARKING) return usePark(now,Reason.START);
                return change(now,Stage.ROUTE,Reason.START);
            case ROUTE:
            case PARK:
                Point p=goal();
                if (p.contains(f.pose)) {
                    if (f.stationary) settled++; else settled=0;
                    if (settled>=2) {
                        if (stage==Stage.PARK) return change(now,Stage.DONE,Reason.COMPLETED);
                        if (++index<course.length()) return change(now,Stage.ROUTE,Reason.CHECKPOINT);
                        if (profile==Profile.BALANCED) return change(now,Stage.OBSERVE,Reason.VIEW);
                        return usePark(now,Reason.CHECKPOINT);
                    }
                } else settled=0;
                // Count rotation toward the next point as progress, but never reset on jitter.
                double cost=p.distance(f.pose)+(p.contains(f.pose)?0:10*Math.abs(f.pose.bearing(p.x,p.y)));
                if (cost<best-.3) { best=cost; lastProgress=now; }
                if (now-lastProgress>=limits.progressMs) return stop(now,Reason.STALLED);
                return stage;
            case OBSERVE:
                if (f.pollen<=0 || f.pollen>BioBuzz.CAPACITY) return usePark(now,Reason.LOAD_LIMIT);
                if (!StrategyEngine.fits(remaining,limits.attemptMs,limits.parkMs,limits.stopMs))
                    return usePark(now,Reason.BUDGET);
                if (now-entered>=limits.visionWaitMs) return usePark(now,Reason.NO_VIEW);
                if (!visible(now,f) || !f.stationary || !f.atTarget || f.tagAt<viewAt) {
                    seen=0;
                    return stage;
                }
                int group=AprilTagLocalization.group(f.tag);
                if (group!=viewGroup || f.tagAt-viewAt>=180) seen=0;
                if (f.tagAt==viewAt) return stage;
                viewGroup=group;
                viewAt=f.tagAt;
                if (++seen>=2) {
                    offers++;
                    opportunity=true;
                    return change(now,Stage.WAIT_ACK,Reason.PENDING);
                }
                return stage;
            default: return stop(now,Reason.CLOCK);
        }
    }
}

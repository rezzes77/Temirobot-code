package org.firstinspires.ftc.teamcode.navigation;

/** Geometric guidance for the simulator. Outputs linear and angular speeds, never motor power. */
public final class WaypointFollower {
    public static final class Point {
        public final double x,y,radius;
        public Point(double x,double y,double radius) {
            if (!(Math.abs(x)<=800 && Math.abs(y)<=800 && radius>=1 && radius<=30))
                throw new IllegalArgumentException("waypoint");
            this.x=x; this.y=y; this.radius=radius;
        }
        public double distance(Pose2 p) { return p.to(x,y); }
        public boolean contains(Pose2 p) { return distance(p)<=radius; }
    }
    public static final class Motion {
        public static final Motion ZERO=new Motion(0,0);
        public final double cmSec,radSec;
        private Motion(double cmSec,double radSec) { this.cmSec=cmSec; this.radSec=radSec; }
        public boolean still() { return cmSec==0 && radSec==0; }
    }
    private final BoundedPid distance,heading;
    private final double stoppingAcceleration;
    private Point target;
    private boolean rotation;
    public WaypointFollower(BoundedPid distance,BoundedPid heading,double stoppingAcceleration) {
        if (distance==null || heading==null || distance==heading
                || !(stoppingAcceleration>0 && stoppingAcceleration<=1000))
            throw new IllegalArgumentException("follower");
        this.heading=heading; this.distance=distance; this.stoppingAcceleration=stoppingAcceleration;
    }
    public void reset() { distance.reset(); heading.reset(); target=null; rotation=false; }
    public Motion track(Pose2 from,Point goal,double dt,boolean turnOnly,double faceToleranceRad) {
        if (from==null || goal==null || !(dt>=.0001 && dt<=.25)
                || !(faceToleranceRad>0 && faceToleranceRad<=Math.PI/2)) {
            reset(); throw new IllegalArgumentException("tracking sample");
        }
        if (target!=goal || turnOnly!=rotation) { reset(); target=goal; rotation=turnOnly; }
        double range=goal.distance(from);
        if (range<=goal.radius) { reset(); return Motion.ZERO; }
        double error=from.bearing(goal.x,goal.y);
        if (turnOnly && Math.abs(error)<=faceToleranceRad) { reset(); return Motion.ZERO; }
        double omega=heading.step(error,dt,true);
        if (turnOnly || Math.abs(error)>.64) {
            distance.reset();
            return new Motion(0,omega);
        }
        double directed=Math.max(0,distance.step(range,dt,false))*Math.max(0,Math.cos(error*2));
        double braking=Math.sqrt(2*stoppingAcceleration*(range-goal.radius));
        return new Motion(Math.min(directed,braking),omega);
    }
}

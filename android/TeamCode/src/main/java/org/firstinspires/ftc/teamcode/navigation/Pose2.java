package org.firstinspires.ftc.teamcode.navigation;

/** Right-handed field plane in centimetres. Origin at audience-left, x right, y away.
 * Heading in radians CCW from +X. Robot +forward, +left.
 */
public final class Pose2 {
    public final double x,y,heading;
    public Pose2(double x,double y,double heading) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(heading))
            throw new IllegalArgumentException("nonfinite pose");
        this.x=x; this.y=y; this.heading=wrap(heading);
    }
    public static double wrap(double a) {
        double v=Math.IEEEremainder(a,2*Math.PI);
        return v==Math.PI ? -Math.PI : v;
    }
    public double to(double tx,double ty) { return Math.hypot(tx-x,ty-y); }
    public double bearing(double tx,double ty) { return wrap(Math.atan2(ty-y,tx-x)-heading); }

    /** Arc traveled by the axle midpoint for a constant-curvature segment. */
    public Pose2 advance(double distance,double turn) {
        double half=turn*.5;
        double chord=distance*(Math.abs(half)<1e-7 ? 1-half*half/6 : Math.sin(half)/half);
        return new Pose2(x+chord*Math.cos(heading+half),y+chord*Math.sin(heading+half),heading+turn);
    }
    public Pose2 interpolate(Pose2 other,double fraction) {
        if (other==null || !(fraction>=0 && fraction<=1)) throw new IllegalArgumentException("interpolation");
        return new Pose2(x+(other.x-x)*fraction,y+(other.y-y)*fraction,
                heading+wrap(other.heading-heading)*fraction);
    }
}

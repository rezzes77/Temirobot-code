package org.firstinspires.ftc.teamcode.drive;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Layout;

/** Robot +X forward, +Y left, +yaw CCW. Wheel order FL, FR, BL, BR. */
public final class Drive {
    private final Profile p;
    private boolean slow;
    private final double[] last = new double[4];
    public Drive(Profile p) { this.p = p; }

    public static double[] mix(Layout layout, double x, double y, double yaw) {
        if (!Double.isFinite(x+y+yaw) || layout == null || layout == Layout.UNKNOWN) return new double[4];
        if (layout != Layout.MECANUM) y = 0;
        double[] w = {x-y-yaw, x+y+yaw, x+y-yaw, x-y+yaw};
        if (layout == Layout.DIFFERENTIAL_2) w[2] = w[3] = 0;
        double peak = 1;
        for (double n : w) {
            if (!Double.isFinite(n)) return new double[4];
            peak = Math.max(peak, Math.abs(n));
        }
        for (int i=0; i<4; i++) w[i] /= peak;
        return w;
    }
    public static double wrap(double deg) { return Math.IEEEremainder(deg, 360); }
    public static double clamp(double v, double cap) { return Math.max(-cap, Math.min(cap, v)); }
    public double shape(double v) {
        double abs = Math.abs(v);
        if (abs <= p.deadband) return 0;
        double a = (abs-p.deadband)/(1-p.deadband);
        return Math.copySign(.4*a+.6*a*a*a, v);
    }
    /** Live veto for the two-axis named drive. Ignore noise inside the dead zone.
     * Keep at least one common active axis, with no reversal on any common axis. */
    public static boolean sameStick(double sampleX,double sampleY,double x,double y,double dead) {
        if (!(dead>=0 && dead<1 && Math.abs(sampleX)<=1 && Math.abs(sampleY)<=1
                && Math.abs(x)<=1 && Math.abs(y)<=1)) return false;
        boolean sharedX=Math.abs(sampleX)>dead && Math.abs(x)>dead;
        boolean sharedY=Math.abs(sampleY)>dead && Math.abs(y)>dead;
        return (sharedX || sharedY) && (!sharedX || sampleX*x>0) && (!sharedY || sampleY*y>0);
    }
    public void clearRamp() { java.util.Arrays.fill(last,0); }
    public void reset() { slow = false; clearRamp(); }
    public double[] manual(double forward, double left, double turn, double precision,
                           double heading, long dt, boolean assist) {
        slow = precision >= .55 || (slow && precision > .35);
        double x = shape(forward), y = shape(left), angle = Math.toRadians(heading);
        double[] w = mix(p.layout, x*Math.cos(angle)+y*Math.sin(angle), y*Math.cos(angle)-x*Math.sin(angle),
                assist ? turn : shape(turn));
        double cap = p.driveLimit * (slow ? p.precision : 1);
        double delta = p.slewPerSec * dt / 1000.;
        for (int i=0; i<4; i++) {
            double request = w[i]*cap;
            w[i] = request == 0 ? 0 : clamp(last[i]+clamp(request-last[i],delta), cap);
            last[i] = w[i];
        }
        return w;
    }
}

package org.firstinspires.ftc.teamcode.navigation;

/** Single-axis controller. Time in seconds. Gains are supplied by the caller for a named model. */
public final class BoundedPid {
    private final double p,i,d,windup,limit,tau;
    private double integral,previous,velocity;
    private boolean seeded;
    public BoundedPid(double kp,double ki,double kd,double integralLimit,double outputLimit,double filterSeconds) {
        if (!(Double.isFinite(kp+ki+kd+integralLimit+outputLimit+filterSeconds) && kp>=0
                && ki>=0 && kd>=0 && integralLimit>=0 && outputLimit>0 && filterSeconds>=0))
            throw new IllegalArgumentException("PID configuration");
        p=kp; i=ki; d=kd; windup=integralLimit; limit=outputLimit; tau=filterSeconds;
    }
    public void reset() { seeded=false; integral=previous=velocity=0; }
    private static double clamp(double v,double cap) { return Math.min(cap,Math.max(-cap,v)); }
    public double integral() { return integral; }
    public double step(double error,double dt,boolean angular) {
        if (!Double.isFinite(error) || !(dt>=.0001 && dt<=.25)) {
            reset();
            throw new IllegalArgumentException("PID sample");
        }
        if (angular) error=Pose2.wrap(error);
        double diff=angular ? Pose2.wrap(error-previous) : error-previous;
        double raw=seeded ? diff/dt : 0;
        velocity+=(raw-velocity)*dt/(tau+dt);
        previous=error; seeded=true;
        double proposed=clamp(integral+error*dt,windup);
        double value=p*error+d*velocity+i*proposed;
        if (!Double.isFinite(value)) { reset(); throw new IllegalArgumentException("PID range"); }
        // Conditional integration: don't build error while driving further into a limit.
        if (Math.abs(value)<=limit || error*value<0) integral=proposed;
        return clamp(value,limit);
    }
}

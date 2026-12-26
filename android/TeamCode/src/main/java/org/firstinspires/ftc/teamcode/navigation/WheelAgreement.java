package org.firstinspires.ftc.teamcode.navigation;

/**
 * Compare calibrated wheel travel with an independently measured speed ceiling
 * and (when available) consecutive IMU increments. No absolute position is inferred.
 * Slow symmetric slip or a common scale error on a straight is not observable here.
 */
public final class WheelAgreement {
    public enum Result { START, OK, NO_YAW, TIME, INVALID, SPEED, ROTATION }
    private final double track,maxChassis,maxWheel,noise,ratio;
    private final int gapMs;
    private long previous=-1;
    private double lastYaw,priorResidual;
    private Result result=Result.START;

    public WheelAgreement(double trackCm,double maxChassisCmSec,double maxWheelCmSec,
                          double yawNoiseRad,double relativeTurnTolerance,int maxGapMs) {
        if (!(trackCm>4 && trackCm<=100 && maxChassisCmSec>0 && maxChassisCmSec<=maxWheelCmSec
                && maxWheelCmSec<=600 && yawNoiseRad>=.001 && yawNoiseRad<=.25
                && relativeTurnTolerance>=0 && relativeTurnTolerance<=.5 && maxGapMs>=10 && maxGapMs<=250))
            throw new IllegalArgumentException("wheel agreement calibration");
        track=trackCm; maxChassis=maxChassisCmSec; maxWheel=maxWheelCmSec;
        noise=yawNoiseRad; ratio=relativeTurnTolerance; gapMs=maxGapMs;
    }
    private static boolean angle(double a) { return Math.abs(a)<=Math.PI+.001; }
    public Result result() { return result; }
    public boolean failed() {
        return result==Result.TIME || result==Result.INVALID || result==Result.SPEED || result==Result.ROTATION;
    }
    public void reset(long at,double yaw) {
        if (at<0) throw new IllegalArgumentException("clock");
        previous=at; lastYaw=yaw; priorResidual=0;
        result=angle(yaw)?Result.START:Result.NO_YAW;
    }
    public Result accept(long at,double leftCm,double rightCm,double yaw) {
        if (failed()) return result;
        if (previous<0 || at<=previous || at-previous>gapMs) return result=Result.TIME;
        if (!Double.isFinite(leftCm) || !Double.isFinite(rightCm)) return result=Result.INVALID;
        double seconds=(at-previous)*.001;
        double forward=(leftCm+rightCm)*.5;
        if (Math.abs(forward)>maxChassis*seconds+.35
                || Math.max(Math.abs(leftCm),Math.abs(rightCm))>maxWheel*seconds+.35) return result=Result.SPEED;
        double prior=lastYaw;
        previous=at; lastYaw=yaw;
        if (!angle(yaw) || !angle(prior)) {
            priorResidual=0;
            return result=Result.NO_YAW;
        }
        double wheels=(rightCm-leftCm)/track;
        double imu=Pose2.wrap(yaw-prior);
        double allowance=noise+ratio*Math.max(Math.abs(imu),Math.abs(wheels));
        double residual=wheels-imu;
        if (Math.abs(residual)<=allowance) residual=0;
        // An isolated IMU spike generally gives opposite residuals. Require a persistent discrepancy.
        if (residual*priorResidual>0) return result=Result.ROTATION;
        priorResidual=residual;
        return result=Result.OK;
    }
}

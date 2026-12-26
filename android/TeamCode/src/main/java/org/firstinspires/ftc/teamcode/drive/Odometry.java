package org.firstinspires.ftc.teamcode.drive;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.core.Inputs;

/** Straight corridor only. Encoder disagreement, implausible steps, unknown yaw => no pose. */
public final class Odometry {
    private final Profile p;
    private final int[] start=new int[4], last=new int[4];
    private long at=-1;
    private double zero=Double.NaN, x;
    private boolean lost;

    public Odometry(Profile profile) { p=profile; }
    public void sample(Inputs in, long now, int[] ticks, double yaw) {
        int n=p.layout==Profile.Layout.DIFFERENTIAL_2 ? 2 : 4;
        Profile.Lane lane=p.lane();
        if (at<0) {
            System.arraycopy(ticks,0,start,0,n);
            System.arraycopy(ticks,0,last,0,n);
            zero=yaw;
        }
        in.headingDeg=Drive.wrap(yaw-zero);
        double min=Double.POSITIVE_INFINITY, max=Double.NEGATIVE_INFINITY, sum=0;
        boolean stopped=at>=0;
        for (int j=0;j<n;j++) {
            if (last[j]!=ticks[j]) stopped=false;
            last[j]=ticks[j];
            double wheel=(ticks[j]-start[j])/lane.ticksPerCm;
            min=Math.min(min,wheel); max=Math.max(max,wheel); sum+=wheel;
        }
        in.stationary=p.wheelEncoders && stopped && (!p.imuVerified || (p.yawLimitOk() && Math.abs(in.yawRate)<=p.stillYawRate));
        double position=sum/n;
        if (at>=0 && (now<at || now-at>p.maxTickMs
                || Math.abs(position-x)>lane.maxCmSec*(now-at)/1000.0+1)) lost=true;
        at=now; x=position;
        if (max-min>lane.maxSlipCm || !Double.isFinite(in.headingDeg)) lost=true;
        in.positionValid=!lost && p.wheelEncoders && lane.encoders && Double.isFinite(x)
            && Double.isFinite(in.yawRate) && lane.ticksPerCm>0 && lane.maxCmSec>0;
        in.xCm=x;
    }
}

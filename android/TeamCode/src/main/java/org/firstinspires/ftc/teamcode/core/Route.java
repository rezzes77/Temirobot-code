package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Lane;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.drive.Drive;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine;
import org.firstinspires.ftc.teamcode.vision.VisionSample;

/**
 * Bounded one-lane routes. Optional second shot from a measured point inside that lane.
 * No blind search, inferred TIP, time-only travel, teleop controls or fallback turn.
 */
public final class Route {
    private enum Stage { CHECK, PRELOAD, PICKUP, SECOND, PARK, DONE, STOP }
    private Stage stage = Stage.CHECK;
    private final Profile p;
    private final Plan plan;
    private final Lane lane;
    private long since, lastProgress;
    private double highWater;
    private int target = -1;
    private boolean requested;
    private String reason = "";

    Route(Profile p, Plan plan, long start) {
        this.p=p; this.plan=plan; this.since=start; lane=p.lane();
    }
    public boolean pollenMode() { return stage == Stage.PICKUP; }
    public String stage() { return stage.name(); }
    public static boolean budget(long remaining, int next, int park, int margin) {
        return StrategyEngine.fits(remaining,next,park,margin);
    }
    public static String block(Profile p, Ports ports, Plan plan) {
        if (plan == null || plan == Plan.HOLD) return "HOLD";
        if (p.alliance != Profile.Alliance.RED && p.alliance != Profile.Alliance.BLUE) return "ALLIANCE";
        if (!ports.driveBlock().isEmpty()) return ports.driveBlock();
        Lane l=p.lane();
        if (l.maximum == null || plan.ordinal() > l.maximum.ordinal()) return "PLAN_UNVERIFIED";
        if (!p.imuVerified || !p.yawLimitOk() || !ports.ok(Profile.Role.IMU) || !ports.ok(Profile.Role.CLEAR)) return "NAV_SENSORS";
        if (!l.placement || l.onboard < 0 || l.onboard > 4 || l.tiles != 4-l.onboard
            || l.outsideControlled < 0 || l.outsideControlled > l.tiles
            || (l.tiles>0 && !l.contactsClear)) return "FOUR_POLLEN";
        if (!l.corridor || !l.encoders || !p.wheelEncoders || l.start.trim().isEmpty() || l.partner.trim().isEmpty()
            || !(l.maxCmSec>0 && l.maxCmSec<=500 && l.ticksPerCm>0 && l.ticksPerCm<=10000 && l.parkCm>0 && l.parkCm<400
            && l.toleranceCm>0 && l.toleranceCm<l.parkCm/4 && l.power>0
            && l.power<=Math.min(.45,p.driveLimit) && l.maxYawDeg>0 && l.maxYawDeg<=15
            && l.maxSlipCm>0 && l.maxSlipCm<=20 && l.obstacleCm>0 && l.obstacleCm<200
            && l.stallMs>=100 && l.stallMs<l.travelMs && l.travelMs<=Controller.AUTO_MS-p.stopMarginMs)) return "LANE";
        if (plan == Plan.LEAVE_PARK) return "";
        if (!l.preloadPose || !ports.feed() || !p.mechanisms.ballSensor || !p.cameraEnabled
            || !ports.ok(Profile.Role.CAMERA) || !p.camera.hiveOk() || !(l.alignMs>0 && l.alignMs<=10000)
            || l.onboard == 0 || l.onboard+l.outsideControlled > Math.min(4,p.mechanisms.capacity)
            || l.parkP95<1 || l.parkP95>l.travelMs || l.parkSamples<20) return "PRELOAD_UNVERIFIED";
        if (plan == Plan.CYCLE_PARK && (!l.cycleVerified || !ports.intake() || !p.mechanisms.entrySensor
            || !p.camera.pollenOk() || l.pickupMs<=0 || l.pickupMs>10000
            || !(l.pickupLimitCm>0 && l.pickupLimitCm<l.parkCm-l.toleranceCm)
            || l.cycleP95<=0 || l.cycleSamples<20)) return "CYCLE_UNVERIFIED";
        return "";
    }

    private void enter(Stage next, long now, double x) {
        stage=next; since=now; lastProgress=-1; highWater=x; requested=false; target=-1;
    }
    private void end(Command out, String why) {
        reason=why; stage=Stage.STOP; out.state=stage(); out.stop(why);
    }
    private boolean progress(long now, double x) {
        if (lastProgress<0 || x > highWater + .4) { highWater=x; lastProgress=now; }
        return now-lastProgress < lane.stallMs;
    }
    private void park(long now, Inputs in, String why) {
        reason=why;
        enter(Stage.PARK,now,in.xCm);
    }
    void step(long now, long remaining, Inputs in, Command out, Mechanisms.Output prev,
              boolean cell, boolean pollen, boolean aligned) {
        out.state=stage();
        if (stage==Stage.DONE || stage==Stage.STOP) { out.stop(reason); return; }
        if (!in.positionValid || !(in.xCm>=-lane.toleranceCm && in.xCm<=lane.parkCm+lane.toleranceCm)
                || !(Math.abs(in.headingDeg)<=lane.maxYawDeg)
                || !(Double.isFinite(in.obstacleCm) && in.obstacleCm>lane.obstacleCm)) {
            end(out,"LANE_UNSAFE"); return;
        }
        if (stage==Stage.CHECK) {
            if (plan==Plan.LEAVE_PARK) park(now,in,"LEAVE");
            else enter(Stage.PRELOAD,now,in.xCm);
            return;
        }
        long age=now-since;
        if (stage==Stage.PARK) {
            if (in.xCm >= lane.parkCm-lane.toleranceCm) {
                if (in.stationary) { stage=Stage.DONE; reason="ROUTE_COMPLETE_CHECK_PARK"; out.stop(reason); }
                else if (age>=lane.travelMs) end(out,"TRAVEL_LIMIT");
                return;
            }
            if (age>=lane.travelMs || !progress(now,in.xCm)) { end(out,"NO_PROGRESS"); return; }
            double forward=lane.power*Math.min(1, Math.max(.25,(lane.parkCm-in.xCm)/20.0));
            move(out,forward,-in.headingDeg*.015);
            return;
        }
        if (stage==Stage.PICKUP && ("COLOR_CONFLICT".equals(in.vision.status)
                || "MULTIPLE_AT_ENTRY".equals(in.vision.status) || "BAD_VIEW".equals(in.vision.status))) {
            end(out,"PICKUP_CONFLICT"); return;
        }
        long parkAt=now+remaining-lane.parkP95-p.stopMarginMs;
        if (now>=parkAt) {
            if (prev.busy || prev.reserved) { end(out,"NO_SAFE_RESERVE"); return; }
            park(now,in,"PARK_RESERVE"); return;
        }
        VisionSample v=in.vision;
        Mechanisms.Input m=in.sensors;
        if (stage==Stage.PICKUP) {
            if (prev.collected>0) { enter(Stage.SECOND,now,in.xCm); return; }
            if (age>=lane.pickupMs || in.xCm>=lane.pickupLimitCm) {
                if (prev.reserved) end(out,"UNRESOLVED_ENTRY");
                else park(now,in,"PICKUP_LIMIT");
                return;
            }
            // The full entry pulse must fit both the pickup window and the parking budget.
            long startBefore=Math.min(since+lane.pickupMs,parkAt)-p.mechanisms.maxCollectMs;
            if (!prev.reserved && now>=startBefore) {
                park(now,in,"PICKUP_BUDGET"); return;
            }
            if (!pollen || (target>=0 && target!=v.trackId) || (!prev.canCollect && !prev.reserved)) {
                lastProgress=-1;
                if (target>=0 && !prev.reserved) park(now,in,"TRACK_LOST");
                return;
            }
            if (target>=0 && prev.reserved && prev.intake==0) return; // wait for beam, never re-drive
            target=v.trackId;
            out.tracking=true;
            if (v.intakeRange) {
                if (!prev.reserved) out.expiresMs=Math.min(out.expiresMs,startBefore);
                m.safePickup=true; m.collect=true;
            }
            else if (!prev.reserved) {
                // Switching processors and turning in place consume pickupMs, but require no forward progress.
                if (v.chaseForward==0) lastProgress=-1;
                else if (!progress(now,in.xCm)) { end(out,"NO_PROGRESS"); return; }
                move(out,Math.min(lane.power,v.chaseForward),v.chaseTurn);
            }
            return;
        }
        // Only a complete, confirmed stroke can advance the scoring route.
        if (requested && !prev.busy) {
            if (prev.released < (stage==Stage.PRELOAD ? 1 : 2)) { end(out,"UNCONFIRMED"); return; }
            if (stage==Stage.PRELOAD && plan==Plan.CYCLE_PARK
                    && budget(remaining,lane.cycleP95,lane.parkP95,p.stopMarginMs))
                enter(Stage.PICKUP,now,in.xCm);
            else park(now,in,"SHOT_COMPLETE");
            return;
        }
        long fireBefore=Math.min(since+lane.alignMs,parkAt-p.mechanisms.exitTimeoutMs);
        if (!prev.busy && now>=fireBefore) {
            park(now,in,"ALIGN_LIMIT"); return;
        }
        m.poseOk=aligned && m.stationary;
        if (prev.busy) { m.spin=true; out.tracking=prev.feeding; return; }
        if (!prev.ball || !cell) return;
        out.tracking=true;
        if (!aligned && Math.abs(v.bearingDeg)>p.yawToleranceDeg) {
            move(out,0, v.bearingDeg*.012);
        } else if (m.poseOk) {
            m.spin=true;
            if (prev.ready && !requested) {
                out.expiresMs=Math.min(out.expiresMs,fireBefore);
                m.fire=true; requested=true;
            }
        }
    }

    private void move(Command out, double x, double yaw) {
        double[] w=Drive.mix(p.layout,x,0,Drive.clamp(yaw,Math.min(.15,lane.power)));
        double peak=p.driveLimit;
        for (double v : w) peak=Math.max(peak,Math.abs(v));
        for (int i=0;i<4;i++) w[i]*=p.driveLimit/peak;
        out.wheels=w;
    }
}

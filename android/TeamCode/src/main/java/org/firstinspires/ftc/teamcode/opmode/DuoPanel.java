package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.hardware.Gamepad;
import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.teamcode.camera.LimelightManager;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.CrewSetup;
import org.firstinspires.ftc.teamcode.core.Diagnostics;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.TeleOpManager;
import org.firstinspires.ftc.teamcode.hardware.Hub;
import org.firstinspires.ftc.teamcode.hardware.Pads;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;

/** Camera and presentation only. Optional, after an explicit two-pad INIT selection. */
final class DuoPanel implements AutoCloseable {
    final CrewSetup setup=new CrewSetup();
    private final Inputs.Pad first=new Inputs.Pad(),second=new Inputs.Pad();
    private LimelightManager camera;
    private String status="OFF",notice="";
    private long showUntil=-1;
    private int initFrames,initRepeats,initRejects,initLost;

    void choose(Hub hub,Inputs.Pad d,Gamepad gamepad2,long now) {
        if (stopFailed()) return;
        Pads.read(gamepad2,second);
        CrewSetup.Action action=setup.apply(d,second,hub.p.deadband);
        if (action==CrewSetup.Action.CLEAR) close();
        if (action==CrewSetup.Action.CONFIRM && setup.camera()!=null) {
            try {
                camera=LimelightManager.sdk(hub.limelight(),hub.p.limelight,setup.camera());
                if (!camera.start()) { close(); if (!stopFailed()) status="OPEN_FAILED"; }
            } catch (RuntimeException e) { close(); if (!stopFailed()) status="CAMERA_UNAVAILABLE"; }
        }
        if (camera!=null) {
            camera.poll(now);
            status=camera.note();
        }
    }

    boolean permits(Gamepad d,Gamepad o,TeleOpManager manager,Command c) {
        Pads.live(d,first); Pads.live(o,second);
        return setup.owners(first.id,second.id) && manager.permits(first,second,c);
    }

    void markStart() {
        if (camera==null) return;
        initFrames=camera.freshFrames();
        initRepeats=camera.repeats();
        initRejects=camera.drops();
        initLost=camera.interruptions();
    }

    void initScreen(Telemetry t,Hub hub) {
        if (stopFailed()) {
            t.addData("STOP", "Camera STOP_FAILED. End OpMode and check with mentor.");
            return;
        }
        String drive=hub.ports.driveBlock();
        t.addData("DUO",setup.message());
        t.addLine("GP1 L/R camera | GP2 L/R keys | GP1 X lock | B reset");
        t.addData("Keys",setup.keys().guide());
        t.addData("Camera",setup.camera()==null ? "OFF" : setup.camera()+" slot "+
                hub.p.limelight.slot(setup.camera())+" / "+status);
        t.addData("Chassis",drive.isEmpty() ? "T4 by name, max 100%" : drive);
        t.addData("Intake / feed",(hub.ports.intake() ? "FOUND" : hub.ports.intakeReason())+" / "
                +(hub.ports.feed() ? "MENTOR ONLY" : hub.ports.feedReason()));
        t.addLine("No lock = no run. START > release both > both A > release.");
        t.addLine("B cancels both. STOP ends. Count ALL controlled elements.");
    }

    void read(Inputs i,long now,Diagnostics stats) {
        i.cameraNote=status;
        if (camera==null) return;
        camera.poll(now);
        stats.camera(camera.freshFrames()-initFrames,camera.repeats()-initRepeats,
                camera.drops()-initRejects,camera.interruptions()-initLost);
        i.cameraNote=status=camera.note();
        i.cameraAgeMs=camera.age(now);
        i.colors=camera.display(now);
        i.tagCount=camera.members(now);
        for (int k=0;k<4;k++) {
            Cluster c=camera.cluster(now,k);
            if (c!=null && (i.sticker==null || c.percent>i.sticker.percent)) i.sticker=c;
        }
    }

    void remember(long now,Command c) {
        if (c.halt || c.manualVeto || c.manualDisarm || c.reason.equals("COUNT_CONFIRMED")
                || c.reason.equals("DOWN_TO_CONFIRM") || c.reason.equals("GATE_HOME_COMMAND")
                || c.reason.equals("RELEASE_X") || c.reason.endsWith("_LIMIT")) {
            notice=c.reason; showUntil=now+1400;
        }
    }

    void show(Telemetry t,Controller control,Inputs in,Command c,long now) {
        TeleOpManager team=control.crew();
        Mechanisms.Output m=control.lastStatus();
        t.addData("DUO",c.state+" / "+c.reason);
        if (now<showUntil) t.addData("Recent",notice);
        t.addLine(team.guide());
        t.addData("Drive L/R / intake","%+.2f %+.2f / %+.2f",c.wheels[0],c.wheels[1],c.mech.intake);
        t.addData("GP2 L/R count, DOWN set",team.proposedTotal()+" | "+m.low+".."+m.high+" "+m.source);
        t.addData("Requests in / feed",m.attempts+" / "+m.feedAttempts+" | NO SENSORS");
        t.addData("Gate / RPM",(!control.manualGateEnabled() ? "LOCKED" : c.manual.toString())+" / unknown");
        t.addLine("Mentor only. GP1 A first, GP2 UP home. B cancels both.");
        t.addData("Camera",in.cameraNote+(in.cameraAgeMs<0?"":" / "+in.cameraAgeMs+" ms"));
        if (camera!=null) t.addData("New in 1s / breaks after START","%d / %d",
                camera.lastSecond(now),camera.interruptions()-initLost);
        if (in.colors!=null) {
            ColorDetections f=in.colors;
            if (!f.compact) t.addData("Seen P/R/B","%d / %d / %d",f.count(Element.POLLEN),
                    f.count(Element.RED_NECTAR),f.count(Element.BLUE_NECTAR));
            if (f.visible()>0) {
                ColorDetections.Detection b=f.at(0);
                t.addData("Preview "+b.type,"u %.2f v %.2f Q %.2f",b.u,b.v,b.confidence);
                if (b.ray!=null) t.addData("Camera left+ est. deg","%+.1f",b.ray.leftDeg);
            }
        }
        if (in.sticker!=null) t.addData("Tag count / group",in.tagCount+" / "+in.sticker.first+" "+
                in.sticker.state+" "+in.sticker.percent+"%");
    }

    boolean stopFailed() { return "STOP_FAILED".equals(status); }
    @Override public void close() {
        if (camera!=null) {
            camera.close();
            status=camera.note();
            camera=null;
        } else if (!stopFailed()) status="OFF";
    }
}

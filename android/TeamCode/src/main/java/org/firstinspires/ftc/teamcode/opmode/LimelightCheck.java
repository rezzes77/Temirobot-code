package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.hardware.Gamepad;
import java.io.File;
import org.firstinspires.ftc.teamcode.camera.LimelightManager;
import org.firstinspires.ftc.teamcode.camera.VisionJournal;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;

/** No motor/session access. A reads the selected slot, X reads it and logs observations. */
abstract class LimelightCheck extends DiagnosticMode {
    private final Mode mode;
    private LimelightManager stream;
    private VisionJournal journal;
    private boolean recording;
    private String logError="";
    private int released=-1, owner=-1;
    private String status="OFF";
    private Element filter=Element.UNKNOWN;

    LimelightCheck(Mode mode) { this.mode=mode; }
    private static long now() { return System.nanoTime()/1_000_000L; }

    @Override final void handleInput() {
        if ("STOP_FAILED".equals(status)) return;
        Gamepad g=gamepad1;
        int id=g.getGamepadId();
        if (id<0 || (owner>=0 && id!=owner) || g.b || g.circle || g.start || g.back || g.guide
                || g.ps || g.share || g.options || !running()) {
            release();
            return;
        }
        if (stream!=null) {
            if (g.dpad_up) filter=Element.POLLEN;
            else if (g.dpad_left) filter=Element.RED_NECTAR;
            else if (g.dpad_right) filter=Element.BLUE_NECTAR;
            else if (g.dpad_down) filter=Element.UNKNOWN;
            long tick=now();
            stream.poll(tick);
            if (recording) journal.sample(tick);
            status=stream.note();
            return;
        }
        double dead=profile().deadband;
        boolean view=g.a || g.cross, trace=g.x || g.square;
        if ((view && trace) || g.y || g.triangle || g.left_bumper || g.right_bumper
                || g.left_stick_button || g.right_stick_button || g.dpad_left || g.dpad_up
                || g.dpad_right || g.dpad_down || !(Math.abs(g.left_stick_x)<=dead
                && Math.abs(g.left_stick_y)<=dead && Math.abs(g.right_stick_x)<=dead
                && Math.abs(g.right_stick_y)<=dead && g.left_trigger<.1 && g.right_trigger<.1)) {
            released=-1; return;
        }
        if (!view && !trace) { released=id; return; }
        if (released!=id) return;
        released=-1;
        if (trace && journal!=null && !journal.drained()) {
            status="Wait for last log, release and retry X";
            return;
        }
        logError="";
        try {
            stream=LimelightManager.sdk(inspectionLimelight(),profile().limelight,mode);
            if (!running() || !stream.start()) {
                release();
                if (!"STOP_FAILED".equals(status)) status="USB / START FAILED";
                return;
            }
            owner=id;
            status="WAIT_USB";
            if (trace && running()) openLog();
        } catch (RuntimeException error) {
            release();
            if (!"STOP_FAILED".equals(status)) status="Check "+profile().limelight.name+" / "+error.getClass().getSimpleName();
        }
    }

    private void openLog() {
        try {
            File base=hardwareMap.appContext.getExternalFilesDir(null);
            if (base==null) { logError="NO STORAGE"; return; }
            journal=VisionJournal.record(new File(base,"temirobot/vision"),stream,now());
            recording=true;
        } catch (RuntimeException unavailable) {
            logError="OPEN FAILED";
        }
    }

    @Override final void report() {
        telemetry.addLine("GP1 release | A read | X read + log | B close");
        telemetry.addData("Expected slot",profile().limelight.slot(mode)+" "+mode);
        telemetry.addData("State",status);
        if (!logError.isEmpty()) telemetry.addData("LOG OFF",logError);
        else if (journal!=null) {
            String state=journal.failed()?"FAILED":journal.full()?"FULL":recording?"REC":
                    journal.drained()?"SAVED":"DRAINING";
            telemetry.addData(recording?"Log":"Last log",journal.run+" "+state+" lost "+journal.lost());
        }
        if (stream==null) return;
        long t=now();
        telemetry.addData("Actual slot / valid",stream.actualSlot()+" / "+stream.nativeValid(t));
        telemetry.addData("New 1s / avg Hz / age ms","%d / %.1f / %d",stream.lastSecond(t),stream.receiveHz(),stream.age(t));
        telemetry.addData("Fresh / repeats / rejects / lost","%d / %d / %d / %d",stream.freshFrames(),
                stream.repeats(),stream.drops(),stream.interruptions());
        if (stream.freshFrames()>0) {
            telemetry.addData("Age p50 / p95 / max gap ms","%d / %d / %d",
                    stream.ageMedianMs(),stream.ageP95Ms(),stream.worstGapMs(t));
            telemetry.addData("p95 cl+tl / parse ms","%d / %d",stream.pipelineP95Ms(),stream.parseP95Ms());
        }
        if (mode==Mode.COLORS) colors(t); else tags(t);
    }

    private void colors(long t) {
        telemetry.addLine("Dpad up P / left R / right B / down ALL");
        ColorDetections c=stream.display(t);
        if (c==null) return;
        telemetry.addData("Filter",filter==Element.UNKNOWN ? "ALL" : filter.name());
        telemetry.addData("Frame / total",c.sequence+" / "+c.total);
        if (!c.compact) telemetry.addData("P / R / B","%d / %d / %d",c.count(Element.POLLEN),
                c.count(Element.RED_NECTAR),c.count(Element.BLUE_NECTAR));
        if (c.total>c.visible()) telemetry.addLine("Only first "+c.visible()+" positions available");
        for (int i=0;i<c.visible();i++) {
            ColorDetections.Detection d=c.at(i);
            if (filter!=Element.UNKNOWN && filter!=d.type) continue;
            String key=(i+1)+" "+d.type;
            if (c.compact) telemetry.addData(key,"u %.3f v %.3f Q %.2f",d.u,d.v,d.confidence);
            else telemetry.addData(key,"%.0f,%.0f px d%.1f Q%.2f",d.xPx,d.yPx,d.diameterPx,d.confidence);
            if (d.ray!=null) telemetry.addData("Ray "+(i+1)+" deg est.","left %+.1f up %+.1f",
                    d.ray.leftDeg,d.ray.upDeg);
        }
    }

    private void tags(long t) {
        telemetry.addLine("36h11 | sticker center only | no FIELD pose");
        for (int i=0;i<4;i++) {
            Cluster c=stream.cluster(t,i);
            if (c==null) continue;
            telemetry.addData("IDs "+c.first+"-"+(c.first+3),"%s %d%% Q%.2f",c.state,c.percent,c.confidence);
            if (c.hasStickerCenter())
                telemetry.addData("R/D/F cm "+c.first,"%+.1f %+.1f %.1f  err %.1f",c.right,c.down,c.forward,c.residualCm);
        }
        for (int i=0;i<stream.members(t) && i<8;i++) {
            Member m=stream.member(t,i);
            if (m.hasImageCenter()) telemetry.addData("Tag "+m.id+" image px","%.1f %.1f | %.2f%%",
                    m.xPx,m.yPx,m.areaPercent);
            else telemetry.addData("Tag "+m.id+" crosshair px","%+.1f %+.1f | %.2f%%",
                    m.offsetXPx,m.offsetYPx,m.areaPercent);
        }
    }

    @Override final void release() {
        if (stream!=null) {
            stream.close();
            status=stream.note();
        }
        if (recording) {
            recording=false;
            journal.finish(now());
        }
        stream=null; owner=released=-1; filter=Element.UNKNOWN;
    }
}

package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.drive.WheelJournal;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey;
import org.firstinspires.ftc.teamcode.hardware.Pads;

/** Passive, no session, no motor setup. Record only the intervals chosen by the observer. */
@TeleOp(name="Temirobot WheelCheck",group="Diagnostics")
public final class WheelCheck extends DiagnosticMode {
    private final WheelSurvey survey=new WheelSurvey();
    private final WheelSurvey.Frame frame=new WheelSurvey.Frame();
    private final Pads.Reader reader=new Pads.Reader();
    private final Pad gp=new Pad();
    private WheelJournal log;
    private long began,next;
    @Override void afterStart(long start) { began=start; }
    @Override void handleInput() {
        long now=nowMs();
        if (now<next || survey.state()==WheelSurvey.State.CLOSED) return;
        if (log!=null && log.failed()) { survey.close("FILE_ERROR"); log.close(); return; }
        frame.startMs=now-began;
        wheelReading(frame);
        long at=nowMs();
        frame.endMs=at-began; next=at+WheelSurvey.SAMPLE_MS;
        if (!running()) return;
        reader.read(gamepad1,gp);
        WheelSurvey.Action action=survey.sample(frame,gp);
        if (action==WheelSurvey.Action.SAVE) {
            try {
                if (log==null) log=WheelJournal.record(hardwareMap.appContext.getExternalFilesDir(null));
                if (!log.save(survey)) { survey.close("FILE_ERROR");log.close(); }
            } catch (RuntimeException e) { survey.close("FILE_ERROR");release(); }
        } else if (action==WheelSurvey.Action.CLOSE) {
            survey.close("SESSION_END");
            release();
        }
    }
    @Override void report() {
        telemetry.addData("Encoders",survey.state()+" / "+survey.reason());
        String problem=wheelsBlock();
        if (!problem.isEmpty()) { telemetry.addData("Blocked",problem);return; }
        telemetry.addLine("Mentor bench only. Isolate motor power. GP1 release.");
        if (!isStarted()) {
            readings(Role.FL,Role.FR,Role.BL,Role.BR);
            telemetry.addLine("START > still > A begin. X freeze. Y save.");
            return;
        }
        if (log!=null) telemetry.addData("Wheels CSV",log.run+" / "+log.status()+" / "+survey.saved());
        if (survey.state()==WheelSurvey.State.CLOSED) {
            telemetry.addLine("Check file status, then STOP.");
            return;
        }
        telemetry.addLine("A begin | X freeze | Y save | B discard current");
        telemetry.addLine("DOWN finish file. Wait for SAVED, then STOP.");
        if (!survey.observed()) return;
        telemetry.addData("Still / interval",survey.stable()+" / "+survey.measuredMs()+" ms");
        telemetry.addData("Samples / max gap / read",survey.frames()+" / "+survey.maximumGap()+" / "+survey.maximumSpan()+" ms");
        telemetry.addLine("SDK live, direction | T4 delta | total absolute");
        for (Role r:Role.values()) if (r.wheel()) {
            int k=r.ordinal();
            telemetry.addData(r.name(),survey.raw(k)+(survey.direction(k)>0 ? " F" : " R")+" | "
                    +survey.delta(k)+" | "+survey.total(k));
        }
    }
    @Override void release() { if (log!=null) log.close(); }
}

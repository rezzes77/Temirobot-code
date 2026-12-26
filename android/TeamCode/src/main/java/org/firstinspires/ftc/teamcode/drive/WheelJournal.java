package org.firstinspires.ftc.teamcode.drive;

import java.io.File;
import org.firstinspires.ftc.teamcode.core.LineJournal;

/** One bounded file per explicit Y session. Never flush or wait on an OpMode thread. */
public final class WheelJournal implements AutoCloseable {
    public final String run;
    private final LineJournal log;
    private final String source;
    private int rows;
    private boolean failed;

    public WheelJournal(LineJournal.Destination target,String run,boolean example) {
        if (target==null || run==null || !run.matches(example?"SIM_WHEEL_[A-Z0-9_]{1,16}":"W[a-z0-9]{1,28}"))
            throw new IllegalArgumentException("wheel journal");
        this.run=run; source=example ? "SYNTHETIC" : "FIELD";
        log=new LineJournal(WheelSurvey.LIMIT,target,WheelSurvey.HEADER);
    }
    public static WheelJournal record(File parent) {
        if (parent==null) throw new IllegalArgumentException("storage");
        String name="W"+Long.toString(System.currentTimeMillis(),36)+"z"+
                Long.toString(System.nanoTime()&0xffffff,36);
        return new WheelJournal(LineJournal.newFile(new File(parent,"temirobot/wheels"),name+".csv"),name,false);
    }
    public boolean save(WheelSurvey survey) {
        if (failed() || log.finished() || rows>=WheelSurvey.LIMIT || survey.saved()!=rows ||
                survey.state()!=WheelSurvey.State.FROZEN) return false;
        if (!log.offer(survey.row(source,run))) { failed=true; return false; }
        rows++;
        survey.savedRow();
        return true;
    }
    public boolean failed() { return failed || log.failed(); }
    public boolean drained() { return log.drained(); }
    public boolean await(long ms) throws InterruptedException { return log.await(ms); }
    public String status() {
        return failed()?"WRITE_ERROR":log.drained()?"SAVED":log.finished()?"CLOSING":"QUEUED";
    }
    @Override public void close() {
        if (log.finished()) return;
        StringBuilder summary=new StringBuilder("1,").append(source).append(',').append(run)
            .append(failed() ? ",ERROR," : ",END,").append(rows);
        for (int i=5;i<34;i++) summary.append(',');
        log.finish(summary.toString());
    }
}

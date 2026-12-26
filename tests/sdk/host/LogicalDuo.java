package org.firstinspires.ftc.teamcode.opmode;

import java.util.function.LongConsumer;
import com.qualcomm.robotcore.eventloop.opmode.LifecycleFlags;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;

/** Host only. The same RobotMode as PracticeDuo. Drive its input clock without waiting for real USB. */
public final class LogicalDuo extends RobotMode {
    private final LongConsumer input;
    public long clock=100_000;
    public int releases;
    private long began;
    public LogicalDuo(LongConsumer input) { super(Mode.DUO); this.input=input; }
    @Override public long nowMs() { return clock; }
    @Override public Inputs read(long now) {
        if (began==0) began=now;
        input.accept(now-began);
        Inputs result=super.read(now);
        clock+=20;
        return result;
    }
    @Override public void release() {
        super.release();
        releases++;
        LifecycleFlags.stop(this);
    }
}

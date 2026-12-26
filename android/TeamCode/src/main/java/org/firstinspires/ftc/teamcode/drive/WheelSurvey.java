package org.firstinspires.ftc.teamcode.drive;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;

/** A measurement instrument only. Samples SDK counters without zeroing the Hub.
 * Positive means positive in the named drive profile, not verified chassis motion.
 */
public final class WheelSurvey {
    public static final int SAMPLE_MS=60, MAX_GAP_MS=350, MAX_SPAN_MS=120, STILL_MS=350;
    public static final int LIMIT=32;
    public enum State { WAIT, READY, RECORDING, FROZEN, SAVED, CLOSED }
    public static final class Frame {
        public final int[] ticks=new int[4],direction=new int[4];
        public final int[] mode=new int[4];
        public long startMs,endMs;
        public String issue="NO_DATA";
    }
    public static final String HEADER="version,source,run,event,seq,start_ms,stop_ms,readings,gap_ms,span_ms"
            +",fl_start,fr_start,bl_start,br_start,fl_end,fr_end,bl_end,br_end"
            +",fl_dir,fr_dir,bl_dir,br_dir,fl_sign,fr_sign,bl_sign,br_sign"
            +",fl_delta,fr_delta,bl_delta,br_delta,fl_total,fr_total,bl_total,br_total";
    private final int[] signs=new int[4],direction=new int[4],modes=new int[4];
    private final int[] first=new int[4],last=new int[4];
    private final long[] delta=new long[4],total=new long[4];
    private long lastAt=-1,stillAt=-1,start=-1,end=-1;
    private int frames,owner=-1,gap,span,saved;
    private boolean released,stable,observed;
    private String reason="RELEASE";
    private State state=State.WAIT;

    public WheelSurvey() {
        Profile named=Profile.namedDrive();
        for (Role r:Role.values()) if (r.wheel()) signs[r.ordinal()]=named.pins.get(r).sign;
    }
    public State state() { return state; }
    public String reason() { return reason; }
    public boolean stable() { return stable && observed; }
    public boolean observed() { return observed; }
    public int frames() { return frames; }
    public int saved() { return saved; }
    public int maximumGap() { return gap; }
    public int maximumSpan() { return span; }
    public long measuredMs() { return frames==0 ? -1 : end-start; }
    public int raw(int wheel) { return last[wheel]; }
    public int direction(int wheel) { return direction[wheel]; }
    public long delta(int wheel) { return delta[wheel]; }
    public long total(int wheel) { return total[wheel]; }
    public void cancel(String why) {
        if (state==State.CLOSED) return;
        state=State.WAIT; reason=why; owner=-1; released=observed=stable=false;
        lastAt=stillAt=start=end=-1; frames=gap=span=0;
        Arrays.fill(delta,0); Arrays.fill(total,0);
    }
    private void remember(Frame f) {
        System.arraycopy(f.ticks,0,last,0,4);
        System.arraycopy(f.direction,0,direction,0,4);
        System.arraycopy(f.mode,0,modes,0,4);
        observed=true;
        lastAt=f.endMs;
    }
    private void begin(int readSpan) {
        Arrays.fill(delta,0); Arrays.fill(total,0);
        System.arraycopy(last,0,first,0,4);
        start=end=lastAt;
        frames=1; gap=0; span=readSpan;
        state=State.RECORDING; reason="MEASURING";
    }
    private void freeze() {
        state=State.FROZEN;
        int moving=0;
        boolean reversal=false;
        for (int k=0;k<4;k++) {
            if (Math.abs(delta[k])>3) moving++;
            if (total[k]-Math.abs(delta[k])>Math.max(8,total[k]/20)) reversal=true;
        }
        reason=reversal ? "CHECK_REVERSAL" : moving==0 ? "NO_CHANGE" :
                moving<4 ? "PARTIAL" : "CHECK_REFERENCE";
    }
    /** Y requests a write only when an earlier X has frozen a complete interval.
     * DOWN ends file capture. No action is generated from a repeated or held key.
     */
    public enum Action { NONE, SAVE, CLOSE }
    public Action sample(Frame f,Pad pad) {
        if (state==State.CLOSED) return Action.NONE;
        if (pad==null || !pad.valid() || pad.id<0 || (owner!=-1 && pad.id!=owner) || pad.b) {
            cancel(pad!=null && pad.b ? "CANCELLED" : "CHECK_GP1");
            return Action.NONE;
        }
        if (f==null || f.issue==null || !f.issue.isEmpty()) {
            cancel(f==null || f.issue==null ? "NO_FRAME" : f.issue);
            return Action.NONE;
        }
        if (f.startMs<0 || f.endMs<f.startMs || f.startMs<=lastAt || f.endMs-f.startMs>MAX_SPAN_MS) {
            cancel("READ_TIME"); return Action.NONE;
        }
        long dt=lastAt<0 ? 0 : f.endMs-lastAt;
        if (dt>MAX_GAP_MS) { cancel("READ_GAP");return Action.NONE; }
        int spanMs=(int)(f.endMs-f.startMs);
        boolean moved=false;
        for (int k=0;k<4;k++) {
            if ((f.direction[k]!=1 && f.direction[k]!=-1) || f.mode[k]<1 || f.mode[k]>2 ||
                    (observed && (direction[k]!=f.direction[k] || modes[k]!=f.mode[k]))) {
                cancel("DIRECTION_OR_MODE"); return Action.NONE;
            }
            if (observed) {
                // Java's int subtraction unwraps one rollover. Reject impossible
                // per-interval jumps, including the ambiguous half-range.
                long step=(long)(f.ticks[k]-last[k]);
                if (Math.abs(step)>250*(dt+MAX_SPAN_MS)+32) { cancel("COUNTER_JUMP");return Action.NONE; }
                if (step!=0) moved=true;
                if (state==State.RECORDING) {
                    delta[k]+=step*direction[k]*signs[k];
                    total[k]+=Math.abs(step);
                }
            }
        }
        if (!observed || moved) stillAt=f.endMs;
        stable=f.endMs-stillAt>=STILL_MS;
        remember(f);
        if (state==State.RECORDING) {
            end=lastAt; frames++; gap=Math.max(gap,(int)dt); span=Math.max(span,spanMs);
            if (end-start>119500 || frames>4000) { cancel("INTERVAL_LIMIT"); return Action.NONE; }
        }
        if (pad.crewNeutral(.08)) {
            released=true;
            if (state==State.WAIT) { owner=pad.id; state=State.READY; reason="A_TO_BEGIN"; }
            return Action.NONE;
        }
        boolean edge=released;
        released=false;
        if (!edge || !pad.extraClear(.08) || Math.abs(pad.forward)>.08 || Math.abs(pad.strafe)>.08 ||
                pad.rb || pad.lb || pad.lt>=.1 || pad.rt>=.1 || pad.up || pad.left || pad.right ||
                (pad.a?1:0)+(pad.x?1:0)+(pad.y?1:0)+(pad.down?1:0)!=1) return Action.NONE;
        if (pad.a && (state==State.READY || state==State.SAVED)) {
            if (!stable) reason="WAIT_STILL";
            else if (saved>=LIMIT) reason="FILE_LIMIT";
            else begin(spanMs);
        } else if (pad.x && state==State.RECORDING) {
            if (!stable || measuredMs()<500) reason="WAIT_STILL";
            else freeze();
        } else if (pad.y && state==State.FROZEN) {
            return Action.SAVE;
        } else if (pad.down && (state==State.READY || state==State.SAVED) && saved>0) {
            return Action.CLOSE;
        }
        return Action.NONE;
    }

    public void savedRow() {
        if (state!=State.FROZEN || saved>=LIMIT) throw new IllegalStateException("not frozen");
        saved++; state=State.SAVED; reason="QUEUED";
    }
    public void close(String result) {
        state=State.CLOSED; reason=result;
    }
    /** Raw directions are the SDK getDirection() flags. The motor type orientation
     * is already reflected in the SDK reading and must not be inverted twice.
     */
    public String row(String source,String run) {
        if (state!=State.FROZEN || frames<2 || saved>=LIMIT) throw new IllegalStateException("not frozen");
        StringBuilder s=new StringBuilder(280);
        s.append("1,").append(source).append(',').append(run).append(",MEASURE,").append(saved+1)
                .append(',').append(start).append(',').append(end).append(',').append(frames)
                .append(',').append(gap).append(',').append(span);
        for (int v:first) s.append(',').append(v);
        // The frozen endpoint is derived by adding the exact signed delta to the
        // initial SDK count, not by rereading moving wheels after X.
        for (int k=0;k<4;k++) s.append(',').append((int)(first[k]+delta[k]*signs[k]*direction[k]));
        for (int v:direction) s.append(',').append(v);
        for (int v:signs) s.append(',').append(v);
        for (long v:delta) s.append(',').append(v);
        for (long v:total) s.append(',').append(v);
        return s.toString();
    }
}

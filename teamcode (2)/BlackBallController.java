package org.firstinspires.ftc.teamcode;

import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;
import static org.firstinspires.ftc.teamcode.BlackBallTracker.*;

public final class BlackBallController {
    enum State { WAIT, SEARCH, APPROACH, INTAKE, JAM_REVERSE, OPTIONAL_BATCH,
        BACK_OFF, TURN_AWAY, WAIT_CLEAR, PREP_AND_UNBLOCK, PUSH_AND_SHOOT, RECOVER, DONE, FAILSAFE }

    static final class Profile {
        final boolean beam, eject;
        final int capacity, spin, open, push, retract, close;
        Profile(boolean beam,boolean eject,int capacity,int spin,int open,int push,int retract,int close) {
            if (capacity<1 || capacity>2 || (capacity>1 && !beam))
                throw new IllegalArgumentException("Batch needs a capture sensor and verified slots");
            if (eject && (spin<=0 || open<=0 || push<=0 || retract<=0 || close<=0))
                throw new IllegalArgumentException("Mechanism timing not calibrated");
            this.beam=beam; this.eject=eject; this.capacity=capacity;
            this.spin=spin; this.open=open; this.push=push; this.retract=retract; this.close=close;
        }
        static Profile robot() {
            if (FEEDER!=Feeder.UNKNOWN && !canEject())
                throw new IllegalArgumentException("Ejection profile incomplete");
            return new Profile(!CAPTURE_INPUT.isEmpty(),canEject(),CAPACITY,SPIN_MS,OPEN_MS,
                    PUSH_MS,RETRACT_MS,CLOSE_MS);
        }
    }
    static final class Commands {
        double drive,turn,intake;
        boolean spin,gate,push;
        void clear() { drive=turn=intake=0; spin=gate=push=false; }
        boolean idle() { return drive==0 && turn==0 && intake==0 && !spin && !gate && !push; }
    }
    static final class Steering {
        double integral,previous,rate,turn;
        long last=-1;
        void reset() { integral=previous=rate=turn=0; last=-1; }
        double step(double x,long now,boolean fresh,double dt) {
            double e=X_SIGN*(x-CENTER_X);
            if (Math.abs(e)<=DEADBAND) {
                integral=previous=rate=0;
                last=-1;
            } else if (fresh) {
                double elapsed=last<0 ? 0 : (now-last)*.001;
                if (e*previous<0) integral=0;
                if (elapsed>0) rate=.7*rate+.3*(e-previous)/elapsed;
                if (Math.abs(TURN_P*e+TURN_I*integral+TURN_D*rate)<TURN_MAX)
                    integral=clip(integral+e*elapsed,I_MAX);
                previous=e; last=now;
            }
            double wanted=0;
            if (Math.abs(e)>DEADBAND) {
                double p=TURN_P*e+TURN_I*integral+TURN_D*rate;
                wanted=Math.copySign(Math.min(TURN_MAX,Math.max(TURN_MIN,Math.signum(e)*p)),e);
            }
            turn+=clip(wanted-turn,TURN_SLEW*dt);
            return turn;
        }
    }
    static double clip(double a,double limit) { return Math.max(-limit,Math.min(limit,a)); }
    static void wheels(double[] w,double forward,double clockwise) {
        double l=forward+clockwise, r=-(forward-clockwise);
        double scale=WHEEL_MAX/Math.max(WHEEL_MAX,Math.max(Math.abs(l),Math.abs(r)));
        w[0]=w[2]=l*scale; w[1]=w[3]=r*scale;
    }
    final Profile cfg;
    final Commands out=new Commands();
    final BlackBallTracker tracker=new BlackBallTracker();
    private final Steering steering=new Steering();
    State state=State.WAIT;
    String reason="release RT, wait for fresh frames";
    long since, start=-1, last=-1, sequence=-1;
    private long progressAt, jamAt=-1, brokenAt=-1, missingAt=-1, gateChanged=-1;
    private double best, sweep, side=1;
    private boolean released, clearReleased, sawClear;
    boolean estimated;
    int count, retries, escapes, goodFrames;
    private Ball neighbor;
    BlackBallController(Profile profile) { cfg=profile; }
    boolean terminal() { return state==State.DONE || state==State.FAILSAFE; }
    private void go(State next,long now,String why) {
        out.clear();
        steering.reset();
        state=next; since=now; reason=why;
        progressAt=now; best=-1; jamAt=brokenAt=missingAt=gateChanged=-1;
        if (next==State.SEARCH || next==State.OPTIONAL_BATCH || next==State.BACK_OFF) {
            tracker.reset();
            sweep=0;
        }
        if (next==State.WAIT_CLEAR) clearReleased=false;
    }
    void fail(long now,String why) { if (!terminal()) go(State.FAILSAFE,now,why); }
    private void finishCollection(long now) {
        go(cfg.eject ? State.WAIT_CLEAR : State.DONE,now,
           cfg.eject ? "stopped: authorize one cycle" : "collection ended; ejection disabled");
    }
    private void captured(long now,boolean assumed) {
        count++;
        estimated|=assumed;
        if (count<cfg.capacity && !assumed && neighbor!=null)
            go(State.OPTIONAL_BATCH,now,"verify neighboring ball");
        else finishCollection(now);
    }
    private void jam(long now) {
        if (count>0 || retries>=MAX_RETRIES) fail(now,"intake jam / timeout");
        else { retries++; go(State.JAM_REVERSE,now,"clear intake"); }
    }
    private void stuck(long now) {
        if (count>0 || escapes>=MAX_RETRIES) fail(now,"no progress");
        else { escapes++; go(State.BACK_OFF,now,"no approach progress"); }
    }

    void tick(long now,Frame frame,boolean held,boolean cancel,boolean authorize,
              boolean beamBlocked,boolean overCurrent) {
        out.clear();
        if (terminal()) return;
        if (start<0) start=now;
        long gap=last<0 ? 10 : now-last;
        last=now;
        if (cancel || gap<0 || gap>LOOP_MS || now-start>=TOTAL_MS) {
            fail(now,cancel ? "operator override" : "loop / run timeout"); return;
        }
        if (state!=State.WAIT && !held) { fail(now,"RT released"); return; }
        if (frame==null || frame.ageAt(now)<0 || frame.ageAt(now)>FRAME_MS) {
            if (state!=State.WAIT || now-start>=WARMUP_MS) fail(now,"no fresh camera");
            else { goodFrames=0; released=false; reason="waiting for camera"; }
            return;
        }
        boolean fresh=frame.sequence!=sequence;
        if (fresh) { sequence=frame.sequence; goodFrames++; }
        double dt=Math.min(gap,50)*.001;
        long age=now-since;
        if (state==State.WAIT) {
            if (!held) released=true;
            reason=!released ? "release RT first" : goodFrames<CONFIRM ? "acquiring" : "hold RT";
            if (released && held && goodFrames>=CONFIRM) {
                if (cfg.beam && beamBlocked) fail(now,"capture beam blocked at start");
                else go(State.SEARCH,now,"armed");
            }
            return;
        }
        if (fresh && (state==State.SEARCH || state==State.APPROACH ||
                state==State.INTAKE || state==State.OPTIONAL_BATCH)) tracker.update(frame,now);
        Ball b=tracker.target;
        if (tracker.visible && b!=null && Math.abs(b.x-CENTER_X)>DEADBAND)
            side=Math.signum((b.x-CENTER_X)*X_SIGN);
        switch (state) {
            case SEARCH:
                if (age>=SEARCH_MS) { fail(now,"search timeout"); break; }
                if (tracker.locked && tracker.visible) {
                    go(State.APPROACH,now,"stable target"); break;
                }
                long span=SWEEP_MS+PAUSE_MS;
                long shift=age+SWEEP_MS;
                double sign=((shift/(span+SWEEP_MS))%2==0 ? 1 : -1)*side;
                double desired=tracker.visible || shift%(span+SWEEP_MS)>=2*SWEEP_MS
                        ? 0 : SEARCH_TURN*sign;
                sweep+=clip(desired-sweep,TURN_SLEW*dt);
                out.turn=sweep;
                break;
            case APPROACH:
                if (age>APPROACH_MS) { stuck(now); break; }
                if (!tracker.visible || b==null || now-tracker.seen>HOLD_MS) {
                    steering.reset();
                    if (b==null || now-tracker.seen>HOLD_MS) {
                        if (count>0) finishCollection(now);
                        else go(State.SEARCH,now,"target lost");
                    }
                    break;
                }
                if (tracker.closeHits>=2 && tracker.locked) {
                    neighbor=tracker.neighbor;
                    sawClear=!beamBlocked;
                    go(State.INTAKE,now,"close and centered"); break;
                }
                double error=Math.abs(b.x-CENTER_X);
                out.turn=steering.step(b.x,now,fresh,dt);
                if (error<TURN_ONLY && Math.abs(out.turn)<.27) {
                    double runway=Math.max(0,Math.min(1,(NEAR_Y-b.y)*2.1));
                    double power=DRIVE_MIN+(DRIVE_MAX-DRIVE_MIN)*runway;
                    out.drive=power*Math.max(0,1-error/TURN_ONLY);
                }
                double progress=b.progress()-error*.65;
                if (progress>best+MIN_PROGRESS) { best=progress; progressAt=now; }
                else if (now-progressAt>STUCK_MS) stuck(now);
                break;
            case BACK_OFF:
                if (age>=RETREAT_MS) go(State.TURN_AWAY,now,"short escape turn");
                else out.drive=RETREAT;
                break;
            case TURN_AWAY:
                if (age>=ESCAPE_MS) go(State.SEARCH,now,"retry search");
                else out.turn=-side*Math.min(ESCAPE_TURN,TURN_SLEW*age*.001);
                break;
            case INTAKE:
                if (overCurrent && jamAt<0) jamAt=now;
                if (!overCurrent) jamAt=-1;
                if (age>=INTAKE_MS || (jamAt>=0 && now-jamAt>=JAM_MS)) { jam(now); break; }
                if (cfg.beam) {
                    if (!beamBlocked) { sawClear=true; brokenAt=-1; }
                    if (sawClear && beamBlocked && brokenAt<0) brokenAt=now;
                    if (brokenAt>=0 && now-brokenAt>=DEBOUNCE_MS) { captured(now,false); break; }
                } else if (fresh) {
                    if (tracker.visible) missingAt=-1;
                    else if (missingAt<0) missingAt=now;
                    if (age>=ROLL_MS && missingAt>=0 && now-missingAt>=LOST_MS) {
                        captured(now,true); break;
                    }
                }
                out.intake=PICKUP;
                if (age<ROLL_MS && tracker.visible && now-tracker.seen<=HOLD_MS && b!=null && b.near())
                    out.drive=CREEP;
                break;
            case JAM_REVERSE:
                if (age>=REVERSE_MS) go(State.SEARCH,now,"one intake retry");
                else out.intake=REVERSE;
                break;
            case OPTIONAL_BATCH:
                if (age>=BATCH_MS) finishCollection(now);
                else if (!beamBlocked && tracker.locked && tracker.visible && neighbor!=null &&
                        neighbor.matches(b)) go(State.APPROACH,now,"neighbor confirmed");
                break;
            case WAIT_CLEAR:
                if (age>=AUTHORIZE_MS) { fail(now,"no clearance"); break; }
                if (!authorize) clearReleased=true;
                if (clearReleased && authorize && fresh) go(State.PREP_AND_UNBLOCK,now,"authorized");
                break;
            case PREP_AND_UNBLOCK:
            case PUSH_AND_SHOOT:
            case RECOVER:
                if (!cfg.eject || !authorize || age>PHASE_LIMIT_MS || overCurrent) {
                    fail(now,"authorization / mechanism fault"); break;
                }
                if (state==State.PREP_AND_UNBLOCK) {
                    if (gateChanged<0 && age>=cfg.spin && fresh) gateChanged=now;
                    if (gateChanged>=0 && now-gateChanged>=cfg.open && fresh)
                        go(State.PUSH_AND_SHOOT,now,"gate dwell complete");
                } else if (state==State.PUSH_AND_SHOOT && age>=cfg.push)
                    go(State.RECOVER,now,"retract");
                else if (state==State.RECOVER) {
                    if (gateChanged<0 && age>=cfg.retract) gateChanged=now;
                    if (gateChanged>=0 && now-gateChanged>=cfg.close) {
                        count--;
                        go(count>0 ? State.WAIT_CLEAR : State.DONE,now,"cycle complete");
                    }
                }
                break;
            default: fail(now,"unexpected state");
        }
        out.spin=state==State.PREP_AND_UNBLOCK || state==State.PUSH_AND_SHOOT;
        out.gate=(state==State.PREP_AND_UNBLOCK && gateChanged>=0)
                || state==State.PUSH_AND_SHOOT || (state==State.RECOVER && gateChanged<0);
        out.push=state==State.PUSH_AND_SHOOT;
    }
}

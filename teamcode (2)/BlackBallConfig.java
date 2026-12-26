package org.firstinspires.ftc.teamcode;

public final class BlackBallConfig {
    private BlackBallConfig() {}
    static final String CAMERA="limelight", PIPELINE_NAME="BlackBlue7301";
    static final int PIPELINE=0, POLL_HZ=60, PROTOCOL=7301;
    static final int FRAME_MS=220, LOOP_MS=200, WARMUP_MS=3500;
    static final String FL="frontLeft", FR="frontRight", FR_ALT="AmirRight",
            BL="backLeft", BR="backRight", INTAKE="intake", GATE="servo",
            LEFT="shooterLeft", RIGHT="shooterRight";
    static final double GATE_HOME=.75, GATE_OPEN=.26;
    static final String CAPTURE_INPUT="";
    static final boolean ACTIVE_LOW=true;
    static final int DEBOUNCE_MS=55;
    static final double JAM_AMPS=0;
    static final int JAM_MS=180;
    static final int CAPACITY=1;
    static final double CENTER_X=0, X_SIGN=1;
    static final int CONFIRM=3, HOLD_MS=165;
    static final double MATCH_X=.25, MATCH_Y=.21, MATCH_RATIO=1.85, ALPHA=.62;
    static final double WEIGHT_SIZE=2.2, WEIGHT_LOW=.45, TURN_COST=.38, TRACK_BONUS=.25;
    static final double NEIGHBOR_X=.45, NEIGHBOR_Y=.22;
    static final double NEAR_Y=.71, NEAR_D=.125, NEAR_X=.14;
    static final double TURN_P=.70, TURN_I=.018, TURN_D=.018, I_MAX=.4;
    static final double DEADBAND=.045, TURN_MIN=.15, TURN_MAX=.33, TURN_SLEW=2.4;
    static final double DRIVE_MIN=.20, DRIVE_MAX=.44, TURN_ONLY=.34, WHEEL_MAX=.54;
    static final double SEARCH_TURN=.23, CREEP=.14, PICKUP=.72, REVERSE=-.46;
    static final double MIN_PROGRESS=.043, RETREAT=-.19, ESCAPE_TURN=.21;
    static final int SWEEP_MS=580, PAUSE_MS=140, SEARCH_MS=6000, APPROACH_MS=5200;
    static final int STUCK_MS=1050, RETREAT_MS=240, ESCAPE_MS=300;
    static final int INTAKE_MS=1150, ROLL_MS=520, LOST_MS=160, REVERSE_MS=230;
    static final int BATCH_MS=650, MAX_RETRIES=1, TOTAL_MS=27000;
    enum Feeder { UNKNOWN, INTAKE_ROLLERS, SEPARATE_SERVO }
    static final Feeder FEEDER=Feeder.UNKNOWN;
    static final String PUSHER="";
    static final double PUSH_HOME=Double.NaN, PUSH_OUT=Double.NaN;
    static final double SHOT_LEFT=-1, SHOT_RIGHT=-1, FEED_POWER=1;
    static final int SPIN_MS=0, OPEN_MS=0, PUSH_MS=0, RETRACT_MS=0, CLOSE_MS=0;
    static final int AUTHORIZE_MS=4500, PHASE_LIMIT_MS=5500;
    static boolean validServo(double x) { return x>=0 && x<=1; }
    static boolean validPower(double x) { return Math.abs(x)>0 && Math.abs(x)<=1; }
    static boolean canEject() {
        boolean separate=FEEDER==Feeder.SEPARATE_SERVO && !PUSHER.isEmpty()
                && !PUSHER.equals(GATE) && validServo(PUSH_HOME) && validServo(PUSH_OUT)
                && Math.abs(PUSH_OUT-PUSH_HOME)>.01;
        return (separate || (FEEDER==Feeder.INTAKE_ROLLERS && validPower(FEED_POWER)))
                && validServo(GATE_HOME) && validServo(GATE_OPEN) && Math.abs(GATE_HOME-GATE_OPEN)>.01
                && validPower(SHOT_LEFT) && validPower(SHOT_RIGHT)
                && SPIN_MS>0 && OPEN_MS>0 && PUSH_MS>0 && RETRACT_MS>0 && CLOSE_MS>0
                && (long)SPIN_MS+OPEN_MS<PHASE_LIMIT_MS && PUSH_MS<PHASE_LIMIT_MS
                && (long)RETRACT_MS+CLOSE_MS<PHASE_LIMIT_MS;
    }
}

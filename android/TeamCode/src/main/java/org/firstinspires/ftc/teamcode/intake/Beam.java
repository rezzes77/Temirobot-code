package org.firstinspires.ftc.teamcode.intake;

/** Debounce a nullable, polarity-corrected digital input on sensor time. */
public final class Beam {
    private Boolean candidate, stable;
    private long since = -1, last = -1;
    public boolean rose, fell;
    private boolean settled;

    public void sample(Boolean active, long stamp, int dwellMs, int maxGapMs) {
        rose = fell = false;
        if (active == null || stamp < 0 || stamp < last || stamp - last > maxGapMs) {
            stable = candidate = null;
            settled = false;
            last = -1;
        }
        if (active == null || stamp < 0) return;
        if (stamp == last && active.equals(candidate)) return;
        last = stamp;
        if (!active.equals(candidate)) {
            settled = false;
            candidate = active;
            since = stamp;
        }
        if (stamp - since >= dwellMs) {
            settled = true;
            rose = Boolean.FALSE.equals(stable) && active;
            fell = Boolean.TRUE.equals(stable) && !active;
            stable = candidate;
        }
    }

    /** A change inhibits permission immediately, even before debounce completes. */
    public boolean is(boolean value) {
        return settled && Boolean.valueOf(value).equals(stable);
    }
}

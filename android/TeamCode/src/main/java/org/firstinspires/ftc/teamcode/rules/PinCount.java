package org.firstinspires.ftc.teamcode.rules;

/** Review a G421 incident from observations, never from commanded motor power.
 * Pass time spent in each continuous condition. Split steps at changes and at the first PIN. */
public final class PinCount {
    private int count, away, displaced;
    private boolean counting;
    public static final double RELEASE_CM = 60.96; // 2 ft
    public static final int LIMIT_MS = 3000;

    public int elapsed() { return count; }
    public boolean active() { return counting; }

    public void advance(int ms, boolean preventingMovement, double separationCm,
                        double largestDisplacementCm, boolean nowPinned) {
        if (ms < 0 || ms > MatchTimer.END_MS || !Double.isFinite(separationCm)
            || !Double.isFinite(largestDisplacementCm) || separationCm < 0 || largestDisplacementCm < 0)
            throw new IllegalArgumentException("pin observation");
        if (nowPinned) { reset(); return; }
        if (!counting && !preventingMovement) return;
        counting = true;
        away = separationCm >= RELEASE_CM ? away + ms : 0;
        displaced = largestDisplacementCm >= RELEASE_CM ? displaced + ms : 0;
        if (away > LIMIT_MS || displaced > LIMIT_MS) { reset(); return; }
        if (away == 0 && displaced == 0) count = Math.min(MatchTimer.END_MS, count + ms);
    }

    public boolean beyondLimit() { return count > LIMIT_MS; }

    public void reset() { counting = false; count = away = displaced = 0; }
}

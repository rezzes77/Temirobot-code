package org.firstinspires.ftc.teamcode.rules;

import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;

/** Qualification RP/RS, and the independent playoff decision (T601/T705). */
public final class Ranking {
    public enum Level { STANDARD, REGIONAL, FIRST_CHAMPIONSHIP, PREMIER }
    public enum Outcome { RED_WIN, BLUE_WIN, ADDITIONAL_MATCH }
    public enum Dq { NONE, RED_FIRST, BLUE_FIRST, SIMULTANEOUS }

    public static final class Thresholds {
        public final int swarm, first, second;
        public Thresholds(int swarm, int first, int second) {
            if (swarm <= 0 || first <= 0 || second < first) throw new IllegalArgumentException("thresholds");
            this.swarm = swarm;
            this.first = first;
            this.second = second;
        }
    }
    public static final Thresholds STANDARD = new Thresholds(16, 4, 7);

    public static Thresholds thresholds(Level level) {
        if (level == Level.STANDARD || level == Level.REGIONAL) return STANDARD;
        throw new IllegalArgumentException("enter confirmed event RP thresholds");
    }
    private Ranking() { }

    /** Bonus can be projected before the end. */
    public static int bonus(int mobility, int tips, Thresholds t) {
        if (mobility < 0 || tips < 0 || t == null) throw new IllegalArgumentException("achievements");
        return (mobility >= t.swarm ? 1 : 0) + (tips >= t.first ? 1 : 0) + (tips >= t.second ? 1 : 0);
    }

    public static int qualification(Score ours, Score other, Thresholds t) {
        if (!ours.complete || !other.complete) throw new IllegalStateException("provisional scores");
        return bonus(ours.mobility, ours.tips, t) + (ours.total > other.total ? 3 : ours.total == other.total ? 1 : 0);
    }

    /** For a single DQ use the side that was disqualified, even if the other score is zero. */
    public static Outcome playoff(int red, int blue, Dq dq) {
        if (red < 0 || blue < 0 || dq == null) throw new IllegalArgumentException("playoff");
        switch (dq) {
            case RED_FIRST: return Outcome.BLUE_WIN;
            case BLUE_FIRST: return Outcome.RED_WIN;
            case SIMULTANEOUS: return Outcome.ADDITIONAL_MATCH;
            default: return red == blue ? Outcome.ADDITIONAL_MATCH : red > blue ? Outcome.RED_WIN : Outcome.BLUE_WIN;
        }
    }

    /** Team record. Exclude surrogate entirely. DQ adds a zero only to this team. */
    public static final class Record {
        private long matches, rp, points, tips, auto;
        public void add(Score ours, Score theirs, Thresholds t, boolean surrogate, boolean dq) {
            if (surrogate) return;
            int earned = qualification(ours, theirs, t);
            matches++;
            if (dq) return;
            rp += earned;
            points += ours.withoutFouls;
            tips += ours.tips;
            auto += ours.auto;
        }
        public long played() { return matches; }
        public double rs() { return matches == 0 ? Double.NaN : (double)rp / matches; }

        /** Positive if this team ranks higher. Exact ties go to FIRST's random draw. */
        public int compare(Record other) {
            if (matches == 0 || other.matches == 0) throw new IllegalStateException("no qualifying match");
            int cmp = Long.compare(rp * other.matches, other.rp * matches);
            if (cmp == 0) cmp = Long.compare(points * other.matches, other.points * matches);
            if (cmp == 0) cmp = Long.compare(tips * other.matches, other.tips * matches);
            if (cmp == 0) cmp = Long.compare(auto * other.matches, other.auto * matches);
            return cmp;
        }
    }
}

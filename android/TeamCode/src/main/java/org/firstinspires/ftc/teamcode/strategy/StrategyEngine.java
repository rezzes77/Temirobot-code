package org.firstinspires.ftc.teamcode.strategy;

import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Ranking;

/** Advice and simulation only. There is no conversion to powers, velocities or servo positions. */
public final class StrategyEngine {
    public enum Intent { WAIT, PARK, GET_POLLEN, GET_NECTAR, FLOWER, HIVE }
    public enum Kind { QUALIFICATION, PLAYOFF }
    private StrategyEngine() {}

    /** Strict inequality leaves a boundary tick before the reserve. */
    public static boolean fits(long remainingMs,int nextMs,int parkMs,int stopMs) {
        return nextMs>0 && parkMs>0 && stopMs>0 && remainingMs>(long)nextMs+parkMs+stopMs;
    }

    public static int mobilityNeeded(int points,Kind kind,Ranking.Thresholds thresholds) {
        if (points<0 || kind==null || thresholds==null) throw new IllegalArgumentException("mobility");
        return kind==Kind.PLAYOFF ? 0 : Math.max(0,thresholds.swarm-points);
    }
    public static int nextTipRp(int tips,Kind kind,Ranking.Thresholds thresholds) {
        if (tips<0 || kind==null || thresholds==null) throw new IllegalArgumentException("TIP");
        if (kind==Kind.PLAYOFF || tips>=thresholds.second) return 0;
        return (tips<thresholds.first?thresholds.first:thresholds.second)-tips;
    }

    public static final class Situation {
        public Alliance side=Alliance.UNKNOWN;
        public Kind kind=Kind.QUALIFICATION;
        public Ranking.Thresholds thresholds=Ranking.STANDARD;
        public int mobility,tips,controlled,pollen,ownNectar,parkEstimateMs,cycleEstimateMs,lead;
        public boolean knownLoad,freeLane,canPark,canFindPollen,canGetOwnNectar,canFillFlower,hiveView;
        public boolean partnerAtHive,parked;
    }
    /** No inference of possession from vision. A simulated driver acts on visible objects only. */
    public static Intent choose(long elapsedMs,Situation s) {
        if (s==null || !MatchTimer.allowsMotion(elapsedMs,false) || !BioBuzz.known(s.side)
                || s.thresholds==null || s.kind==null || !s.freeLane || s.parked
                || s.parkEstimateMs<=0 || s.cycleEstimateMs<=0 || s.tips<0 || s.mobility<0) return Intent.WAIT;
        if (!s.knownLoad || s.controlled<0 || s.controlled>BioBuzz.CAPACITY || s.pollen<0
                || s.ownNectar<0 || s.pollen>s.controlled || s.ownNectar>s.controlled
                || s.pollen+s.ownNectar!=s.controlled) return Intent.WAIT;
        long remaining=MatchTimer.remaining(elapsedMs);
        int need=mobilityNeeded(s.mobility,s.kind,s.thresholds);
        boolean secures=need>0 && need<=BioBuzz.PARK;
        // A declared estimate includes travel; add time for settling and one observation.
        if (s.canPark && !fits(remaining,s.cycleEstimateMs,s.parkEstimateMs,secures?1900:850))
            return Intent.PARK;
        if (remaining<900) return Intent.WAIT;
        boolean last=MatchTimer.lastMinute(elapsedMs);
        boolean nearBonus=nextTipRp(s.tips,s.kind,s.thresholds)==1;
        boolean playForTip=nearBonus || (s.kind==Kind.PLAYOFF && s.lead<=-BioBuzz.PARK);
        if (last && s.ownNectar>0 && s.canFillFlower) return Intent.FLOWER;
        if (s.pollen>0 && s.hiveView && !s.partnerAtHive
                && (s.pollen>=2 || !s.canFindPollen || playForTip || s.controlled>=BioBuzz.CAPACITY))
            return Intent.HIVE;
        if (s.controlled<BioBuzz.CAPACITY) {
            if (last && s.ownNectar==0 && s.canGetOwnNectar && s.canFillFlower && !playForTip)
                return Intent.GET_NECTAR;
            if (s.canFindPollen) return Intent.GET_POLLEN;
        }
        if (s.pollen>0 && s.hiveView && !s.partnerAtHive) return Intent.HIVE;
        return Intent.WAIT;
    }
}

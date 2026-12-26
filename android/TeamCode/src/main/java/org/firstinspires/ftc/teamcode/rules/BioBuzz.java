package org.firstinspires.ftc.teamcode.rules;

import org.firstinspires.ftc.teamcode.config.Profile.Alliance;

/** Pure season rules for plans and practice reviews. A risk flag is not a referee decision. */
public final class BioBuzz {
    public static final String EDITION = "BIOBUZZ TU15";
    public static final int CAPACITY = 4, PRELOAD = 4, POLLEN = 40, NECTAR_PER_SIDE = 8;
    public static final int FLOWERS = 4, FLOWER_START = 4, GARDEN_START = 4;
    public static final int CELL_START = 3, RESERVE = NECTAR_PER_SIDE - CELL_START;
    public static final int MAX_ACCESS_DENIED = 8;
    public static final int LEAVE = 3, PARK = 5, TIP = 20, CELL = 2;
    public static final int BOTTOM = 5, OWNED = 2, GARDEN = 1;
    public static final int MINOR = 5, MAJOR = 20;
    public enum Element {
        UNKNOWN, POLLEN, RED_NECTAR, BLUE_NECTAR;
        public Alliance owner() {
            return this == RED_NECTAR ? Alliance.RED :
                this == BLUE_NECTAR ? Alliance.BLUE : Alliance.UNKNOWN;
        }
        public boolean nectar() { return this == RED_NECTAR || this == BLUE_NECTAR; }
    }
    public enum Move { ENTER_TOP, REMOVE_BOTTOM, OTHER }
    public enum Control { OK, UNCERTAIN, FULL, OPPONENT_NECTAR, FALLING, AUTO_PRIORITY }

    private BioBuzz() { }

    public static boolean known(Alliance a) { return a == Alliance.RED || a == Alliance.BLUE; }

    public static Alliance opposite(Alliance a) {
        if (!known(a)) throw new IllegalArgumentException("alliance");
        return a == Alliance.RED ? Alliance.BLUE : Alliance.RED;
    }

    /** A..F as seen from the audience. */
    public static Alliance side(char column) {
        if (column < 'A' || column > 'F') return Alliance.UNKNOWN;
        return column <= 'C' ? Alliance.RED : Alliance.BLUE;
    }

    public static boolean start(Alliance team, Alliance placedOn, int onboard, int onTileTouching,
                                boolean inside, boolean wall, boolean attached, boolean inLoading,
                                boolean touchesFlower, boolean inScoringVolume, boolean stationary) {
        return known(team) && placedOn == team && onboard >= 0 && onboard <= PRELOAD
            && onTileTouching == PRELOAD - onboard && inside && wall && !attached && !inLoading
            && !touchesFlower && !inScoringVolume && stationary;
    }

    /** Before beginning control of one more element. A camera detection is not possession. */
    public static Control next(Alliance team, Element e, int controlled, boolean unresolved,
                               boolean fromTipUntouched, boolean auto, Alliance where) {
        if (!known(team) || e == null || e == Element.UNKNOWN || controlled < 0 || unresolved
                || (auto && !known(where))) return Control.UNCERTAIN;
        if (controlled >= CAPACITY) return Control.FULL;
        if (e.nectar() && e.owner() != team) return Control.OPPONENT_NECTAR;
        if (fromTipUntouched) return Control.FALLING;
        if (auto && where != team) return Control.AUTO_PRIORITY;
        return Control.OK;
    }

    public static boolean interferes(boolean auto, boolean onTheirSide, boolean control,
                                     boolean robotContact, boolean otherDisruption) {
        return auto && (otherDisruption || (onTheirSide && (control || robotContact)));
    }

    /** G411 input excludes ordinary scoring and possession as assessed by the referee. */
    public static boolean accessOk(int denied) {
        return denied >= 0 && denied <= MAX_ACCESS_DENIED;
    }

    public static boolean legalHiveAction(boolean manipulating, boolean launchIntoUpward) {
        return !manipulating || launchIntoUpward;
    }

    /** G417 is independent of the two physical criteria in §10.5.1. */
    public static boolean completedTip(boolean changedStableCell, boolean damperContact) {
        return changedStableCell && damperContact;
    }

    public static boolean flowerInteraction(Element element, Move move, long elapsed) {
        if (element == null || element == Element.UNKNOWN ||
                !(MatchTimer.allowsMotion(elapsed, true) || MatchTimer.allowsMotion(elapsed, false))) return false;
        if (move == Move.REMOVE_BOTTOM) return element == Element.POLLEN;
        return move == Move.ENTER_TOP && (!element.nectar() || MatchTimer.lastMinute(elapsed));
    }

    public static boolean humanEntry(Alliance team, Element e, int tips, int enteredFromReserve,
                                     boolean reentryOfEjected, long elapsed, boolean unassisted,
                                     boolean releasedBeforeTile, boolean ownLoadingTileFirst) {
        if (!known(team) || e == null || e.owner() != team || tips < 0 || enteredFromReserve < 0
                || enteredFromReserve > RESERVE || elapsed < 0 || elapsed >= MatchTimer.END_MS
                || !unassisted || !releasedBeforeTile || !ownLoadingTileFirst) return false;
        return reentryOfEjected || (enteredFromReserve < RESERVE &&
            (enteredFromReserve < tips || MatchTimer.lastMinute(elapsed)));
    }
}

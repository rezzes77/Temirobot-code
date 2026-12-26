package org.firstinspires.ftc.teamcode.rules;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;

/**
 * Two alliances. Robot achievements and final volumes are replaceable snapshots.
 * Completed tips and referee calls are events. Call tip once per physical reversal.
 * Do not add preloads or unobserved contents to a final volume automatically.
 */
public final class Scoreboard {
    private static final int TOTAL = BioBuzz.POLLEN + 2*BioBuzz.NECTAR_PER_SIDE;
    private static final class State {
        final boolean[] left = new boolean[2], autoPark = new boolean[2], driverPark = new boolean[2];
        int autoTips, driverTips, cell, garden, minors, majors;
    }
    private final EnumMap<Alliance,State> states = new EnumMap<>(Alliance.class);
    private final List<Element[]> flowers = new ArrayList<>();
    private long lastTip = -1;
    private boolean settled;

    public Scoreboard() {
        states.put(Alliance.RED, new State());
        states.put(Alliance.BLUE, new State());
        for (int i=0; i<BioBuzz.FLOWERS; i++) flowers.add(new Element[0]);
    }

    private State state(Alliance team) {
        if (!BioBuzz.known(team)) throw new IllegalArgumentException("alliance");
        return states.get(team);
    }
    private void mutable() {
        if (settled) throw new IllegalStateException("final assessment");
    }
    private static void robot(int index) {
        if (index != 0 && index != 1) throw new IllegalArgumentException("robot");
    }

    public void endAuto(Alliance team, int index, boolean moved, boolean anyWall, Alliance zone) {
        mutable();
        robot(index);
        State s = state(team);
        s.left[index] = moved && !anyWall;
        s.autoPark[index] = moved && zone == team;
    }

    public void endTeleOp(Alliance team, int index, boolean moved, Alliance zone) {
        mutable();
        robot(index);
        state(team).driverPark[index] = moved && zone == team;
    }

    public boolean tip(Alliance hive, long completedAtMs, boolean changed, boolean damper) {
        mutable();
        State s = state(hive);
        if (completedAtMs < 0 || completedAtMs < lastTip) throw new IllegalArgumentException("tip time");
        if (!BioBuzz.completedTip(changed, damper)) return false;
        lastTip = completedAtMs;
        if (completedAtMs < MatchTimer.DRIVER_START) s.autoTips++;
        else s.driverTips++;
        return true;
    }

    /** Only items at least partly in the scoring volume. First entry is the lowest. */
    public void flower(int index, Element... bottomToTop) {
        mutable();
        if (index < 0 || index >= BioBuzz.FLOWERS || bottomToTop == null || bottomToTop.length > TOTAL)
            throw new IllegalArgumentException("flower");
        for (Element e : bottomToTop) {
            if (e == null || e == Element.UNKNOWN) throw new IllegalArgumentException("flower contents");
        }
        flowers.set(index, bottomToTop.clone());
    }

    public void field(Alliance team, int upwardCell, int inGarden) {
        mutable();
        if (upwardCell < 0 || inGarden < 0 || upwardCell > TOTAL || inGarden > TOTAL-upwardCell)
            throw new IllegalArgumentException("field contents");
        State s = state(team);
        s.cell = upwardCell;
        s.garden = inGarden;
    }

    /** Referee totals committed by this side. They benefit the other side. */
    public void penalties(Alliance offender, int minor, int major) {
        mutable();
        if (minor < 0 || major < 0 || minor > 1_000_000 || major > 1_000_000)
            throw new IllegalArgumentException("fouls");
        State s = state(offender);
        s.minors = minor;
        s.majors = major;
    }

    /** After post-buzzer settling. Reject physically impossible double-counting. */
    public void finish() {
        if (settled) return;
        int n = 0, red = 0, blue = 0, pollen = 0;
        for (State s : states.values()) n += s.cell + s.garden;
        for (Element[] stack : flowers) {
            n += stack.length;
            for (Element e : stack) {
                if (e == Element.RED_NECTAR) red++;
                else if (e == Element.BLUE_NECTAR) blue++;
                else pollen++;
            }
        }
        if (n > TOTAL || Math.max(red, blue) > BioBuzz.NECTAR_PER_SIDE || pollen > BioBuzz.POLLEN)
            throw new IllegalStateException("excess game pieces");
        settled = true;
    }

    public Score score(Alliance team) {
        int bonus = 0, owned = 0;
        for (Element[] stack : flowers) {
            Alliance low = Alliance.UNKNOWN, high = Alliance.UNKNOWN;
            for (Element e : stack) {
                if (!e.nectar()) continue;
                if (!BioBuzz.known(low)) low = e.owner();
                high = e.owner();
            }
            if (low == team) bonus += BioBuzz.BOTTOM;
            if (high == team) owned += BioBuzz.OWNED * stack.length;
        }
        return new Score(state(team), state(BioBuzz.opposite(team)), bonus, owned, settled);
    }

    private static int count(boolean[] v) { return (v[0] ? 1 : 0) + (v[1] ? 1 : 0); }

    public static final class Score {
        public final int leave, autoPark, telePark, autoTips, teleTips, tips, cell, bottom, owned, garden;
        public final int auto, tele, mobility, withoutFouls, credit, total;
        public final boolean complete;
        private Score(State s, State opponent, int bonus, int ownedPoints, boolean finalScore) {
            leave = BioBuzz.LEAVE * count(s.left);
            autoPark = BioBuzz.PARK * count(s.autoPark);
            telePark = BioBuzz.PARK * count(s.driverPark);
            autoTips = s.autoTips;
            teleTips = s.driverTips;
            tips = autoTips + teleTips;
            cell = BioBuzz.CELL * s.cell;
            bottom = bonus;
            owned = ownedPoints;
            garden = BioBuzz.GARDEN * s.garden;
            auto = leave + autoPark + BioBuzz.TIP * autoTips;
            tele = telePark + BioBuzz.TIP * teleTips + cell + bottom + owned + garden;
            mobility = leave + autoPark + telePark;
            credit = opponent.minors * BioBuzz.MINOR + opponent.majors * BioBuzz.MAJOR;
            withoutFouls = auto + tele;
            total = withoutFouls + credit;
            complete = finalScore;
        }
    }
}

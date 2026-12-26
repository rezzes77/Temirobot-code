package org.firstinspires.ftc.teamcode.intake;

/**
 * Total control = onboard + controlled outside + one possible incoming ball.
 * Contact on the tiles is NOT automatically onboard. Construct anew per OpMode.
 */
public final class Inventory {
    private final int limit;
    private int aboard, outside;
    private boolean uncertain, reserved, departing;
    private int collected, released;
    private String source;

    public Inventory(int capacity, int initialOnboard, int controlledOutside) {
        limit = capacity > 0 ? Math.min(capacity, 4) : 0;
        if (limit == 0 || initialOnboard < 0 || initialOnboard > limit
                || controlledOutside < 0 || controlledOutside > limit - initialOnboard) {
            unknown("UNKNOWN_LOAD");
        } else {
            aboard = initialOnboard;
            outside = controlledOutside;
            source = "START_CHECK";
        }
    }

    public boolean hasRoom() {
        return !uncertain && !reserved && !departing && high() < limit;
    }

    public void reserve() {
        if (!hasRoom()) throw new IllegalStateException("No intake slot");
        reserved = true;
        source = "ENTRY_RESERVED";
    }

    public void entered() {
        if (!reserved || uncertain || departing) throw new IllegalStateException("Unexpected entry");
        reserved = false;
        aboard++;
        collected++;
        source = "ENTRY_PULSE";
    }

    /** Explicit TELEOP observation. Does not establish a total or prove a pickup. */
    public void visibleBall() {
        if (aboard == 0) {
            aboard = 1;
            if (!reserved) uncertain = true;
            reserved = false;
        }
        source = "OPERATOR_BALL";
    }

    public void beginRelease() {
        if (reserved || departing || aboard == 0) throw new IllegalStateException("No confirmed ball");
        departing = true;
        source = "EXIT_PENDING";
    }

    public void exited() {
        if (!departing) throw new IllegalStateException("Unexpected exit");
        departing = false;
        aboard--;
        released++;
        source = "EXIT_PULSE";
    }

    /** Operator has checked ALL controlled positions, including the mouth. */
    public void confirmEmpty() {
        aboard = outside = 0;
        uncertain = false; // verified empty does not increase a zero capacity
        departing = reserved = false;
        source = "OPERATOR_EMPTY";
    }

    public void confirmOne() {
        if (limit == 0) throw new IllegalStateException("No measured slot");
        aboard = 1;
        outside = 0;
        uncertain = departing = reserved = false;
        source = "OPERATOR_AND_GATE";
    }

    public void unknown(String cause) {
        uncertain = true;
        aboard = outside = 0;
        source = cause;
        // Keep any unresolved reservation until explicit reconciliation.
    }

    public boolean exact() { return !uncertain && !reserved && !departing; }
    public boolean reserved() { return reserved; }
    public boolean aboard() { return aboard > 0 && !departing; }
    public int low() { return Math.max(0, aboard + outside - (departing ? 1 : 0)); }
    public int high() {
        return uncertain ? 4 : aboard + outside + (reserved ? 1 : 0);
    }
    public int collected() { return collected; }
    public int released() { return released; }
    public String source() { return source; }
}

package org.firstinspires.ftc.teamcode.intake;

import org.firstinspires.ftc.teamcode.rules.BioBuzz;

/**
 * Total control = onboard + controlled outside + one possible incoming ball.
 * Contact on the tiles is NOT automatically onboard. Construct anew per OpMode.
 */
public final class Inventory {
    private final int limit;
    private int aboard, outside;
    private boolean uncertain, reserved, departing;
    private int collected, released, attempts, feedAttempts;
    private String source;

    public Inventory(int capacity, int initialOnboard, int controlledOutside) {
        limit = capacity > 0 ? Math.min(capacity,BioBuzz.CAPACITY) : 0;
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
        attempts++;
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
        if (departing || limit==0) throw new IllegalStateException("Ambiguous manual observation");
        if (aboard == 0) {
            // A new sighting cannot be added to a full, externally controlled count.
            if (outside>=limit) outside=0;
            aboard = 1;
            uncertain = true;
            reserved = false;
        }
        source = "OPERATOR_BALL";
    }

    public void beginRelease() {
        if (reserved || departing || aboard == 0) throw new IllegalStateException("No confirmed ball");
        feedAttempts++;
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

    /** Reported CONTROL total only. No inference about the gate, on-board pieces or scored points. */
    public void operatorTotal(int total) {
        if (limit==0 || total<0 || total>limit) throw new IllegalArgumentException("control total");
        aboard=0;
        outside=total;
        uncertain=departing=reserved=false;
        source="OPERATOR_TOTAL";
    }

    /** A manually commanded stroke has no sensor proof of an exit. */
    public void manualFeedAttempt() {
        if (!exact() || high()<=0) throw new IllegalStateException("check load");
        feedAttempts++;
        unknown("CHECK_AFTER_GATE");
    }

    public void unknown(String cause) {
        uncertain = true;
        aboard = outside = 0;
        departing = false;
        source = cause;
        // Keep any unresolved reservation until explicit reconciliation.
    }

    public boolean exact() { return !uncertain && !reserved && !departing; }
    public boolean reserved() { return reserved; }
    public boolean aboard() { return aboard > 0 && !departing; }
    public int low() { return Math.max(0, aboard + outside - (departing ? 1 : 0)); }
    public int high() {
        return uncertain ? BioBuzz.CAPACITY : aboard + outside + (reserved ? 1 : 0);
    }
    public int attempts() { return attempts; }
    public int feedAttempts() { return feedAttempts; }
    public int collected() { return collected; }
    public int released() { return released; }
    public String source() { return source; }
}

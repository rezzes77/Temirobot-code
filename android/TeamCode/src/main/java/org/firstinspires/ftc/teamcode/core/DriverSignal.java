package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/** DS updates slower than control ticks. Persist results, never retain a READY grant. */
public final class DriverSignal {
    private String event="";
    private long until=-1;
    public String update(long now, Command c, Mechanisms.Output actual, boolean spinHeld) {
        if (c.halt || actual.fault || actual.busy || !spinHeld && event.equals("RECOVERED")) {
            until=-1;
            event="";
        }
        if (!c.halt && !actual.fault) {
            if ("RECOVERED".equals(actual.state)) { event="RECOVERED"; until=Long.MAX_VALUE; }
            else if ("NO_STROKE_TIME".equals(c.reason) || "EARLY_FIRE".equals(c.reason)
                    || "PRESS_AGAIN".equals(c.reason) || "CHECK_REST".equals(c.reason)
                    || "SPIN_FIRST".equals(c.reason) || "CHECK_EMPTY_FIRST".equals(c.reason)
                    || "UNSAFE_PICKUP".equals(c.reason)) {
                event=c.reason;
                until=now+1200;
            }
        }
        return now<until ? event : "";
    }
}

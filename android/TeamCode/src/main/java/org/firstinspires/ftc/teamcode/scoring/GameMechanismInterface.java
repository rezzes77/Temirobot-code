package org.firstinspires.ftc.teamcode.scoring;

import org.firstinspires.ftc.teamcode.config.Profile.Role;

/** Shared physical/simulation contract. The only output is a proposal for OutputGuard.
 * Call once per robot iteration with a new, same-clock input. No SDK dependencies.
 */
public interface GameMechanismInterface {
    Mechanisms.Output step(long nowMs,Mechanisms.Input sample);

    /** TRUE occupied, FALSE clear, null unavailable. Never treat null as clear. */
    interface PresenceSensor {
        Boolean readPresence(Role position);
    }

    static void sample(Mechanisms.Config cfg,PresenceSensor source,Mechanisms.Input out) {
        // Reject a partially read set. Hardware exceptions still go to the session safety boundary.
        out.entry=out.atGate=out.exit=out.home=null;
        if (source==null) return;
        Boolean entry=cfg.entrySensor ? source.readPresence(Role.ENTRY) : null;
        Boolean gate=cfg.ballSensor ? source.readPresence(Role.BALL) : null;
        Boolean exit=cfg.exitSensor ? source.readPresence(Role.EXIT) : null;
        Boolean home=cfg.homeSensor ? source.readPresence(Role.HOME) : null;
        out.entry=entry; out.atGate=gate; out.exit=exit; out.home=home;
    }
}

package org.firstinspires.ftc.teamcode.vision;

/** Check the producer's capture time AND frame identity. Never refresh a frame on read. */
final class FrameClock {
    enum State { NEW, REPEATED, RESET, INVALID }
    private long epoch = -1, sequence = -1, capture = -1, lastPoll = -1;
    private boolean accepted;

    State update(long now, long stream, long seq, long at, int ttlMs) {
        boolean rewind = lastPoll > now;
        lastPoll = Math.max(lastPoll, now);
        if (rewind || stream < epoch || stream < 0 || seq < 1 || at <= 0 || at > now
                || ttlMs <= 0 || ttlMs > 250 || now - at >= ttlMs) return invalidate();
        if (stream == epoch && seq == sequence && at == capture) {
            return accepted ? State.REPEATED : State.INVALID;
        }
        if ((stream == epoch && seq <= sequence) || at <= capture) return invalidate();
        boolean reset = stream != epoch || seq != sequence + 1 || at - capture >= ttlMs || !accepted;
        epoch = stream;
        sequence = seq;
        capture = at;
        accepted = true;
        return reset ? State.RESET : State.NEW;
    }

    State invalidate() {
        accepted = false;
        return State.INVALID;
    }
}

package org.firstinspires.ftc.teamcode.vision;

/** Relates camera boot time to monotonic local observations by age, never by subtraction of epochs.
 * One consumer per camera. An old cached frame cannot prime a new stream by itself. */
public final class FrameGate {
    public enum State { OFFLINE, WRONG_PIPELINE, MALFORMED, STALE, REORDERED, WARMING, DUPLICATE, FROZEN, FRESH }
    public final int slot, maxAgeMs;
    private double sourceStamp;
    private int lastSequence;
    private long firstSeen=-1, lastNow=-1, originalCapture=-1;
    private boolean ready, streaming;
    public long captureMs=-1, lastGoodMs=-1;
    public int accepted, dropped, repeats, interruptions;

    public FrameGate(int slot,int maxAgeMs) {
        if (slot<0 || slot>9 || maxAgeMs<35 || maxAgeMs>500) throw new IllegalArgumentException("frame gate");
        this.slot=slot; this.maxAgeMs=maxAgeMs;
    }

    /** Flush public evidence and require a pair of new frames after a broken stream. */
    public State reject(State reason) {
        if (streaming) interruptions++;
        dropped++;
        firstSeen=-1; lastSequence=0; sourceStamp=0;
        originalCapture=-1; captureMs=-1; lastGoodMs=-1; ready=false; streaming=false;
        return reason;
    }

    public State check(long now,int actual,double cameraStamp,int seq,long receiptAgeMs,
                       double captureLatencyMs,double trackingLatencyMs,double parseLatencyMs) {
        return checkAge(now,actual,cameraStamp,seq,
                estimateAgeMs(receiptAgeMs,captureLatencyMs,trackingLatencyMs,parseLatencyMs));
    }

    /** The same rounded age must govern both admission and the displayed timestamp. */
    public static long estimateAgeMs(long receiptAgeMs,double captureLatencyMs,double trackingLatencyMs,
                                     double parseLatencyMs) {
        if (receiptAgeMs<0 || !(captureLatencyMs>=0 && trackingLatencyMs>=0 && parseLatencyMs>=0)
                || !Double.isFinite(captureLatencyMs+trackingLatencyMs+parseLatencyMs)) return -1;
        // FTC 12 stamps receipt before parseResults. Staleness already covers parsing.
        return (long)Math.ceil(Math.max(receiptAgeMs,parseLatencyMs)+captureLatencyMs+trackingLatencyMs);
    }

    /** Called with the validated payload and the age used to timestamp its observations. */
    public State checkAge(long now,int actual,double cameraStamp,int seq,long age) {
        captureMs=-1;
        if (now<0 || now<lastNow) return reject(State.REORDERED);
        lastNow=now;
        if (slot!=actual) return reject(State.WRONG_PIPELINE);
        if (!(cameraStamp>0 && Double.isFinite(cameraStamp)) || seq<0 || seq>ColorDetections.MAX_SEQUENCE
                || age<0)
            return reject(State.MALFORMED);
        if (age>=maxAgeMs || age>now) return reject(State.STALE);
        long captured=now-age;
        if (firstSeen>=0) {
            if (cameraStamp<sourceStamp || ((seq==0)!=(lastSequence==0))) return reject(State.REORDERED);
            if (sourceStamp==cameraStamp || (seq!=0 && seq==lastSequence)) {
                repeats++;
                if (now-originalCapture>=maxAgeMs) {
                    if (streaming) interruptions++;
                    streaming=false; ready=false; lastGoodMs=-1; dropped++;
                    return State.FROZEN;
                }
                // Never extend a lease, nor turn a repeated packet into a new observation.
                return State.DUPLICATE;
            }
            if (seq!=0 && (seq-lastSequence+ColorDetections.MAX_SEQUENCE)%ColorDetections.MAX_SEQUENCE
                    >=ColorDetections.MAX_SEQUENCE/2) return reject(State.REORDERED);
            if (captured<=originalCapture) return reject(State.REORDERED);
            if (now-originalCapture>=maxAgeMs) {
                if (streaming) interruptions++;
                streaming=false; ready=false; lastGoodMs=-1;
            }
        }
        lastSequence=seq; sourceStamp=cameraStamp; firstSeen=now; originalCapture=captured;
        if (!ready) { ready=true; return State.WARMING; }
        captureMs=captured;
        lastGoodMs=now;
        accepted++; streaming=true;
        return State.FRESH;
    }
}

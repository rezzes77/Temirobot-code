package org.firstinspires.ftc.teamcode.vision;

/** Read-only SnapScript 7301 stream. No range, aiming or motion commands. */
public final class LimelightBalls {
    public static final int SLOT=9;
    private static final int MAX_AGE_MS=220, MODULUS=1000000;
    public enum State { WRONG_SLOT, STALE, BAD_PACKET, INVALID_TARGET, WAIT_NEXT, REPEATED,
        FROZEN, OUT_OF_ORDER, CLEAR, DETECTED }

    private int sequence, count;
    private double timestamp, firstAge;
    private long firstSeen;
    private final double[] values=new double[6];

    public int count() { return count; }
    public int sequence() { return sequence; }
    public double x(int i) { return value(i,0); }
    public double y(int i) { return value(i,1); }
    public double diameter(int i) { return value(i,2); }

    private double value(int i,int k) {
        if (i<0 || i>=count) throw new IndexOutOfBoundsException();
        return values[i*3+k];
    }

    public State read(long nowMs, int slot, double stamp, long staleMs, double captureMs,
                      double processMs, boolean valid, double[] data) {
        count=0;
        if (slot!=SLOT) return State.WRONG_SLOT;
        double age=staleMs+captureMs+processMs;
        if (staleMs<0 || !(captureMs>=0 && processMs>=0 && age<=MAX_AGE_MS)) return State.STALE;
        // FTC 12 LLResult.getPythonOutput() zero-pads the eight script values to 32.
        if (!(stamp>0 && Double.isFinite(stamp)) || data==null || (data.length!=8 && data.length!=32)
                || data[0]!=7301 || !(data[1]>=1 && data[1]<=MODULUS && data[1]==(int)data[1]))
            return State.BAD_PACKET;
        for (int i=8;i<data.length;i++) if (data[i]!=0) return State.BAD_PACKET;
        int n=0;
        for (int i=0;i<2;i++) {
            int j=2+3*i;
            double x=data[j], y=data[j+1], d=data[j+2];
            if (x==0 && y==0 && d==0) continue;
            if (n!=i || !(Math.abs(x)<=1 && y>0 && y<=1 && d>0 && d<=.5))
                return State.BAD_PACKET;
            n++;
        }
        if (n>0 && !valid) return State.INVALID_TARGET;
        int seq=(int)data[1];
        boolean first=sequence==0;
        if (!first) {
            if (nowMs<firstSeen || stamp<timestamp) return State.OUT_OF_ORDER;
            if (stamp==timestamp || seq==sequence)
                return nowMs-firstSeen+firstAge>MAX_AGE_MS ? State.FROZEN : State.REPEATED;
            if ((seq-sequence+MODULUS)%MODULUS>=MODULUS/2) return State.OUT_OF_ORDER;
        }
        sequence=seq;
        timestamp=stamp;
        firstSeen=nowMs;
        firstAge=age;
        // A cached SDK result may survive stop/start. Wait for both clocks to advance.
        if (first) return State.WAIT_NEXT;
        count=n;
        System.arraycopy(data,2,values,0,n*3);
        return n==0 ? State.CLEAR : State.DETECTED;
    }
}

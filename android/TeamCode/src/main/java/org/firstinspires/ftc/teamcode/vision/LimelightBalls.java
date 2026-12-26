package org.firstinspires.ftc.teamcode.vision;

/** Read-only SnapScript 7301/7401 stream. Angles are camera rays, not robot poses. */
public final class LimelightBalls {
    public static final int SLOT=9;
    private static final int MAX_AGE_MS=220, MODULUS=1000000, MAX_BALLS=8;
    public enum State { WRONG_SLOT, STALE, BAD_PACKET, INVALID_TARGET, WAIT_NEXT, REPEATED,
        FROZEN, OUT_OF_ORDER, CLEAR, DETECTED }

    private final int expectedSlot;
    private int sequence, lastSeenSequence, count, diagnosticCount, protocol, width, height;
    private boolean calibrated, primed;
    private double timestamp, firstAge;
    private long firstSeen;
    private final double[] values=new double[MAX_BALLS*3];
    private final double[] yaw=new double[MAX_BALLS], pitch=new double[MAX_BALLS];

    public LimelightBalls() { this(SLOT); }
    public LimelightBalls(int expectedSlot) {
        if (expectedSlot!=0 && expectedSlot!=SLOT) throw new IllegalArgumentException("Expected slot 0 or 9");
        this.expectedSlot=expectedSlot;
    }

    public int count() { return count; }
    public int sequence() { return sequence; }
    public int protocol() { return protocol; }
    public int width() { return width; }
    public int height() { return height; }
    public boolean hasAngles() { return calibrated && diagnosticCount>0; }
    public double x(int i) { return values[checked(i,count)*3]; }
    public double y(int i) { return values[checked(i,count)*3+1]; }
    public double diameter(int i) { return values[checked(i,count)*3+2]; }
    public double yaw(int i) { return yaw[checked(i,count)]; }
    public double pitch(int i) { return pitch[checked(i,count)]; }

    // Diagnostics alone can inspect fresh SnapScript data if the native target flag is false.
    public int diagnosticCount() { return diagnosticCount; }
    public double diagnosticX(int i) { return values[checked(i,diagnosticCount)*3]; }
    public double diagnosticY(int i) { return values[checked(i,diagnosticCount)*3+1]; }
    public double diagnosticDiameter(int i) { return values[checked(i,diagnosticCount)*3+2]; }
    public double diagnosticYaw(int i) { return yaw[checked(i,diagnosticCount)]; }
    public double diagnosticPitch(int i) { return pitch[checked(i,diagnosticCount)]; }

    private static int checked(int i,int size) {
        if (i<0 || i>=size) throw new IndexOutOfBoundsException();
        return i;
    }

    private static boolean integer(double v,int lo,int hi) {
        return v>=lo && v<=hi && v==(int)v;
    }

    // LL3A /cal-default, 1280 x 960. Transform pixel centers before inverting
    // OpenCV Brown-Conrady distortion. Positive horizontal is left, vertical up.
    private void angles(int i,double x,double y,int w,int h) {
        double xd=(((1+x)*w/2+.5)*1280/w-.5-637.226)/1221.445;
        double yd=((y*h+.5)*960/h-.5-502.549)/1223.398;
        double a=xd, b=yd;
        final double k1=.17716814022120847, k2=-.4573406421907695, k3=.17825941966394934;
        final double p1=.002752733239126054, p2=.00036002841308005;
        for (int j=0;j<5;j++) {
            double r2=a*a+b*b;
            double radial=1+r2*(k1+r2*(k2+r2*k3));
            double dx=2*p1*a*b+p2*(r2+2*a*a);
            double dy=p1*(r2+2*b*b)+2*p2*a*b;
            a=(xd-dx)/radial;
            b=(yd-dy)/radial;
        }
        yaw[i]=-Math.toDegrees(Math.atan(a));
        pitch[i]=-Math.toDegrees(Math.atan(b));
    }

    /** Validate the entire frame before publishing any sample or advancing either clock. */
    private int decode(double[] data) {
        if (data==null || (data.length!=8 && data.length!=32) || !integer(data[1],1,MODULUS)) return -1;
        for (double v:data) if (!Double.isFinite(v)) return -1;
        boolean legacy=data[0]==7301;
        int offset=legacy ? 2 : 8;
        int w=0, h=0;
        if (legacy) {
            // FTC 12 pads the eight legacy script values to 32.
            for (int i=8;i<data.length;i++) if (data[i]!=0) return -1;
        } else {
            if (data[0]!=7401 || data.length!=32 || !integer(data[2],0,MAX_BALLS)
                    || !integer(data[3],80,4096) || !integer(data[4],60,4096)) return -1;
            w=(int)data[3];
            h=(int)data[4];
            if (data[5]!=(w*3==h*4 ? 1 : 0)) return -1;
        }
        boolean lens=!legacy && data[5]==1;
        int n=0;
        for (int i=0;i<(legacy ? 2 : MAX_BALLS);i++) {
            int j=offset+3*i;
            double x=data[j], y=data[j+1], d=data[j+2];
            if (x==0 && y==0 && d==0) continue;
            if (n!=i || !(Math.abs(x)<=1 && y>0 && y<=1 && d>0 && d<=.5)) return -1;
            if (lens) angles(i,x,y,w,h);
            else yaw[i]=pitch[i]=Double.NaN;
            n++;
        }
        if (!legacy) {
            if (data[2]!=n) return -1;
            if (n==0 || !lens) {
                if (data[6]!=0 || data[7]!=0) return -1;
            } else if (Math.abs(data[6]-yaw[0])>.05 || Math.abs(data[7]-pitch[0])>.05) return -1;
        }
        System.arraycopy(data,offset,values,0,n*3);
        return n;
    }

    public State read(long nowMs, int slot, double stamp, long staleMs, double captureMs,
                      double processMs, boolean valid, double[] data) {
        count=diagnosticCount=protocol=width=height=0;
        calibrated=false;
        if (slot!=expectedSlot) return State.WRONG_SLOT;
        double age=staleMs+captureMs+processMs;
        if (staleMs<0 || !(captureMs>=0 && processMs>=0 && age<=MAX_AGE_MS)) return State.STALE;
        if (!(stamp>0 && Double.isFinite(stamp))) return State.BAD_PACKET;
        int n=decode(data);
        if (n<0) return State.BAD_PACKET;
        int seq=(int)data[1];
        boolean first=lastSeenSequence==0;
        boolean invalid=n>0 && !valid;
        if (!first) {
            if (nowMs<firstSeen || stamp<timestamp) return State.OUT_OF_ORDER;
            if (stamp==timestamp || seq==lastSeenSequence) {
                if (nowMs-firstSeen+firstAge>MAX_AGE_MS) return State.FROZEN;
                if (!primed && !invalid) return State.WAIT_NEXT;
                return State.REPEATED;
            }
            if ((seq-lastSeenSequence+MODULUS)%MODULUS>=MODULUS/2) return State.OUT_OF_ORDER;
        }
        lastSeenSequence=seq;
        timestamp=stamp;
        firstSeen=nowMs;
        firstAge=age;
        // A cached SDK result can survive stop/start. Neither stream may
        // expose its first frame. A v=0 detection cannot prime valid targets.
        if (invalid && first) return State.INVALID_TARGET;
        sequence=seq;
        if (!invalid && !primed) {
            primed=true;
            return State.WAIT_NEXT;
        }
        protocol=(int)data[0];
        if (protocol==7401) {
            width=(int)data[3];
            height=(int)data[4];
            calibrated=data[5]==1;
        }
        diagnosticCount=n;
        if (invalid) return State.INVALID_TARGET;
        count=n;
        return n==0 ? State.CLEAR : State.DETECTED;
    }
}

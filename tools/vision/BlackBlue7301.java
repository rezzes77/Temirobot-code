package org.firstinspires.ftc.teamcode;

import java.io.BufferedReader;
import java.io.FileReader;
import static org.firstinspires.ftc.teamcode.BlackBallTracker.Frame;

/** Lab only. Validate the team's unchanged SnapScript via its real Java decoder.
 * No network, connection to a Limelight, SDK imports, actuators or OpMode registration. */
public final class BlackBlue7301 {
    private long lastRead = -1, lastSeq = -1;
    private double lastStamp = -1;

    // Timestamp belongs to the coprocessor, nowMs to this computer. Compare only within each clock.
    Frame receive(long nowMs, double stamp, double staleMs, double captureMs, double processingMs,
                  int pipeline, boolean valid, double[] packet) {
        if (nowMs < 0 || nowMs < lastRead || !Double.isFinite(stamp) || stamp < 0 || stamp <= lastStamp
                || !(staleMs >= 0 && captureMs >= 0 && processingMs >= 0)) return null;
        if (packet == null || packet.length != 8) return null;
        for (double value : packet) if (!Double.isFinite(value)) return null;
        Frame frame = Frame.decode(nowMs, staleMs + captureMs + processingMs, pipeline, valid, packet);
        if (frame == null || valid != (frame.balls.length > 0)) return null;
        if (frame.sequence <= lastSeq && !(lastSeq == 1_000_000 && frame.sequence == 1)) return null;
        lastRead = nowMs;
        lastSeq = frame.sequence;
        lastStamp = stamp;
        return frame;
    }

    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    private static double[] ball(int seq) { return new double[]{7301, seq, .1, .7, .15, 0, 0, 0}; }
    private Frame test(long now, double ts, double[] p) {
        return receive(now, ts, 20, 5, 10, 0, true, p);
    }

    public static void main(String[] args) throws Exception {
        BlackBlue7301 stream = new BlackBlue7301();
        check(stream.test(1,-.1,ball(1))==null, "negative timestamp");
        check(stream.test(1,Double.NaN,ball(1))==null, "unknown timestamp");
        check(stream.test(1,Double.POSITIVE_INFINITY,ball(1))==null, "infinite timestamp");
        check(stream.test(1,1,null)==null, "null packet");
        check(stream.test(1,1,new double[7])==null, "short packet");
        check(stream.test(1,1,new double[9])==null, "long packet");
        for (int i=0;i<8;i++) {
            for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                double[] bad = ball(1);
                bad[i] = value;
                check(stream.test(1,1,bad)==null, "non-finite");
            }
        }
        double[] wrong = ball(1);
        wrong[0] = 7302;
        check(stream.test(1,1,wrong)==null, "wrong protocol");
        check(stream.receive(1,1,18,5,2,1,true,ball(1))==null, "wrong pipeline");
        check(stream.receive(1,1,18,-1,2,0,true,ball(1))==null, "negative latency");
        check(stream.receive(1,1,210,5,10,0,true,ball(1))==null, "combined latency");
        check(stream.receive(1,1,3,5,10,0,false,ball(1))==null, "no target flag");
        check(stream.test(2,2,ball(2))!=null, "first");
        check(stream.test(3,3,ball(2))==null, "same frame newer time");
        check(stream.test(3,2,ball(3))==null, "new frame same time");
        check(stream.test(1,4,ball(4))==null, "rewind");
        check(stream.test(4,4,ball(1))==null, "sequence reset");
        check(stream.test(4,4,ball(1_000_000))!=null && stream.test(5,5,ball(1))!=null, "wrap");
        for (int i=1;i<=7;i++) {
            double[] bad = ball(8);
            bad[i] = 1.5;
            check(stream.test(6,6,bad)==null, "out of range");
        }
        int n=0;
        stream = new BlackBlue7301();
        try (BufferedReader lines = new BufferedReader(new FileReader(args[0]))) {
            for (String line; (line=lines.readLine()) != null;) {
                String[] parts = line.split(",", -1);
                check(parts.length == 9, "expected count and eight values");
                int count = Integer.parseInt(parts[0]);
                double[] raw = new double[8];
                for(int j=0;j<8;j++) raw[j] = Double.parseDouble(parts[j+1]);
                ++n;
                Frame f = stream.receive(20L*n, n, 1, 2, 3, 0, count>0, raw);
                check(f!=null && f.balls.length==count && f.ageAt(20L*n+1)==7, "Python frame " + n);
            }
        }
        check(n == 109, "complete Python fixture");
        System.out.println("BlackBlue7301 PASS " + n + " Python packets " + checks + " assertions");
    }
}

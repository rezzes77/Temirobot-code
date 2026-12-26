package org.firstinspires.ftc.teamcode.core;

/** Constant space, ms histogram for loop intervals. Only the last bin saturates. */
public final class Timing {
    private final long[] bins=new long[1001];
    private long count, peak, gaps, at=-1, dt;
    public void tick(long now,int limit) {
        if (at>=0) {
            dt=Math.max(0,now-at);
            if (dt>limit) gaps++;
            count++; bins[(int)Math.min(1000,dt)]++;
            peak=Math.max(peak,dt);
        }
        at=now;
    }
    public long interval() { return dt; }
    public long peak() { return peak; }
    public long gaps() { return gaps; }
    public long percentile(int p) {
        long n=0;
        for (int j=0;j<bins.length;j++) {
            n+=bins[j];
            if (n*100>=count*p) return j;
        }
        return peak;
    }
    public String summary() {
        return "ms 50/95/99 "+percentile(50)+"/"+percentile(95)+"/"+percentile(99)+" max "+peak+" gaps "+gaps;
    }
}

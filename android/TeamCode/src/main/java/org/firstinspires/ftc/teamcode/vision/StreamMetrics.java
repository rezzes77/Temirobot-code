package org.firstinspires.ftc.teamcode.vision;

/** Arrival timing for admitted Limelight frames only. No per-frame allocation.
 * The reader is rate limited to one sample per 20 ms or slower, max age 500 ms.
 * Histograms include no warm-up frames, duplicates or invalid data.
 */
public final class StreamMetrics {
    private static final int MAX_AGE=500;
    private final int[] ages=new int[MAX_AGE+1];
    private final int[] pipeline=new int[MAX_AGE+1];
    private final int[] parsing=new int[MAX_AGE+1];
    private final long[] arrivals=new long[50];
    private long first=-1,last=-1,maximumGap;
    private int count;

    public boolean accept(long now,long age,double pipelineMs,double parseMs) {
        if (now<0 || (last>=0 && now-last<20) || age<0 || age>MAX_AGE || age>now
                || !(pipelineMs>=0 && pipelineMs<=age && parseMs>=0 && parseMs<=age)) return false;
        if (last>=0) maximumGap=Math.max(maximumGap,now-last);
        else first=now;
        arrivals[count%arrivals.length]=now;
        ages[(int)age]++;
        pipeline[(int)Math.ceil(pipelineMs)]++;
        parsing[(int)Math.ceil(parseMs)]++;
        last=now;
        count++;
        return true;
    }
    public int frames() { return count; }
    public double meanHz() {
        return count<2 ? 0 : (count-1)*1000.0/(last-first);
    }
    /** Count in (now-1000, now]. Does not extrapolate during startup or freeze on outage. */
    public int lastSecond(long now) {
        if (last<0 || now<last) return 0;
        int n=0;
        for (int j=0;j<Math.min(count,arrivals.length);j++) if (now-arrivals[j]<1000) n++;
        return n;
    }
    /** Time without a new observation, including the current interruption, excluding startup. */
    public long worstGapMs(long now) { return last<0 || now<last ? -1 : Math.max(now-last,maximumGap); }
    private int percentile(int[] bins,int p) {
        if (count==0 || p<=0 || p>100) return -1;
        long rank=((long)count*p+99)/100;
        for (int i=0;i<bins.length;i++) if ((rank-=bins[i])<=0) return i;
        return -1;
    }
    public int ageMs(int p) { return percentile(ages,p); }
    public int pipelineMs(int p) { return percentile(pipeline,p); }
    public int parseMs(int p) { return percentile(parsing,p); }
}

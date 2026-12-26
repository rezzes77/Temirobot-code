package org.firstinspires.ftc.teamcode.core;

/**
 * Running measurements for one OpMode. No devices, control inputs, I/O or Android dependencies.
 * Period = start to start. Work = read/controller/guard (including SDK calls), before logging and DS.
 * The internal distributions include every tick, unlike the examples selected by Recorder.
 */
public final class Diagnostics {
    public static final String COLUMNS=",loops,p50_ms,p95_ms,p99_ms,worst_ms,gaps,p95_work_us,worst_work_us,"
            +"cpu_pct,heap_kib,heap_limit_kib,new_frames,repeats,rejects,interruptions";
    private static final String EMPTY=",,,,,,,,,,,,,,,";
    private final Timing periods;
    // Bins of 1 us to 1 ms, 100 us thereafter. The final bin saturates at 101 ms.
    private final int[] work=new int[2001];
    private long calls,peakUs,at=-1,cpuAt=-1;
    private int frames=-1,repeats,rejects,lost;
    private String pending,summary="Waiting for first tick";
    public Diagnostics(Timing periods) {
        if (periods==null) throw new IllegalArgumentException("periods");
        this.periods=periods;
    }
    public void complete(long nanos) {
        long us=nanos<=0?0:1+(nanos-1)/1000;
        peakUs=Math.max(peakUs,us);
        int bin=us<=1000?(int)us:(int)Math.min(work.length-1,1000+(us-901)/100);
        work[bin]++; calls++;
    }
    public long p95WorkUs() {
        long rank=(calls*95+99)/100;
        for(int i=0;i<work.length;i++) {
            rank-=work[i];
            if (rank<=0) return Math.min(peakUs,i<=1000?i:1000+(i-1000)*100L);
        }
        return peakUs;
    }
    /** Monotonic counters, relative to START. Never count an INIT frame as a fresh match result. */
    public void camera(int fresh,int duplicates,int drops,int interruptions) {
        if (fresh<0 || duplicates<0 || drops<0 || interruptions<0) return;
        frames=fresh; repeats=duplicates; rejects=drops; lost=interruptions;
    }
    public boolean due(long now) { return at<0 || now-at>=1000; }
    public void sample(long now,long cpuMs,long total,long free,long budget) {
        long p50=periods.percentile(50),p95=periods.percentile(95),p99=periods.percentile(99);
        long session=p95WorkUs();
        String cpu="";
        if (at>=0 && now-at>=500 && cpuAt>=0 && cpuMs>=cpuAt)
            cpu=Long.toString(Math.round(100.0*(cpuMs-cpuAt)/(now-at)));
        at=now; cpuAt=cpuMs;
        boolean heap=free>=0 && total>=free && budget>=total && budget>=1024;
        long kib=(total-free)/1024;
        StringBuilder b=new StringBuilder(124);
        b.append(',').append(calls).append(',').append(p50).append(',').append(p95)
            .append(',').append(p99).append(',').append(periods.peak()).append(',').append(periods.gaps())
            .append(',').append(session).append(',').append(peakUs).append(',').append(cpu);
        if (heap) b.append(',').append(kib).append(',').append(budget/1024);
        else b.append(",,");
        if (frames>=0) b.append(',').append(frames).append(',').append(repeats)
            .append(',').append(rejects).append(',').append(lost);
        else b.append(",,,,");
        pending=b.toString();
        summary="p95/max "+p95+"/"+periods.peak()+"ms, work95 "+session+"us, CPU "
            +(cpu.isEmpty()?"?":cpu+"%")+", heap "+(heap?kib/1024+"MiB":"?");
    }
    boolean pending() { return pending!=null; }
    String consume() {
        if (pending==null) return EMPTY;
        String result=pending;
        pending=null;
        return result;
    }
    public String summary() { return summary; }
}

package org.firstinspires.ftc.teamcode.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import org.firstinspires.ftc.teamcode.config.Profile.Role;

/** A failed or slow disk can lose telemetry but must never hold up STOP. */
public final class Recorder implements AutoCloseable {
    public static final String HEADER="run,profile,phase,ms,state,reason,low,high,collected,released,"
        +"left_tps,right_tps,voltage,frame_age_ms,cycle_ms,"
        +"pickup_requests,feed_requests,inventory,cam,seen,target,u,v,q,left_deg,tags,cluster,"
        +"cmd_fl,cmd_fr,cmd_bl,cmd_br,cmd_intake,gate_cmd,roller_left,roller_right,roller_unit,"
        +"armed,zero_failures,dropped";
    public interface Destination { Writer open() throws IOException; }
    private final ArrayBlockingQueue<String> pending;
    private final Diagnostics stats;
    private final Thread worker;
    private volatile boolean finished,failed;
    private volatile String terminal;
    public int dropped;
    private String lastState="",lastMechanism="",lastWhy="",lastCamera="",lastInventory="";
    private int lastCollected=-1,lastReleased=-1,lastAttempts=-1,lastFeeds=-1;
    private boolean lastQuiet=true,lastArmed;
    private long at=-1;

    public Recorder(int limit, Destination target) {
        this(limit,target,null);
    }
    public Recorder(int limit, Destination target,Diagnostics stats) {
        this.stats=stats;
        pending=new ArrayBlockingQueue<>(limit);
        worker=new Thread(() -> write(target),"Temirobot-log");
        worker.setDaemon(true);
        worker.start();
    }
    public static Recorder start(File folder, String run) {
        return start(folder,run,null);
    }
    public static Recorder start(File folder, String run,Diagnostics stats) {
        return new Recorder(256,()-> {
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("log directory");
            File file=new File(folder,run+".csv");
            if (!file.createNewFile()) throw new IOException("run exists");
            return new OutputStreamWriter(new FileOutputStream(file),StandardCharsets.UTF_8);
        },stats);
    }
    private void write(Destination target) {
        try (BufferedWriter w=new BufferedWriter(target.open())) {
            w.write(HEADER);
            if (stats!=null) w.write(Diagnostics.COLUMNS);
            w.newLine();
            int remaining=20;
            while (!finished || !pending.isEmpty()) {
                String line=pending.poll(50,TimeUnit.MILLISECONDS);
                if (line!=null) {
                    w.write(line); w.newLine();
                    if (--remaining==0) { w.flush(); remaining=20; }
                }
            }
            if (terminal!=null) { w.write(terminal); w.newLine(); }
        } catch (Exception error) { failed=true; }
    }
    public void offer(String line) {
        if (finished || failed || !pending.offer(line)) dropped++;
    }
    public boolean failed() { return failed; }
    private static String clean(String s) {
        if (s==null || s.isEmpty()) return "";
        String value=s.replace(',','_').replace('\n','_').replace('\r','_').replace('"','_');
        return "=+-@".indexOf(value.charAt(0))>=0 ? "_"+value : value;
    }
    private static String measured(double d) { return Double.isFinite(d) ? Double.toString(d) : ""; }
    public void record(String run, String profile, String phase, long ms, long dt, Inputs i, Command c,
                       Mechanisms.Output status, String error) {
        row(run,profile,phase,ms,dt,i,c,status,error,false,0);
    }

    /** A terminal observation describes the requested zero vector after guard.stop.
     * Actual failures to write zero have a separate count. Never wait for disk I/O on STOP. */
    public void finish(String run,String profile,String phase,long ms,Mechanisms.Output status,
                       String reason,int zeroFailures) {
        if (finished) return;
        Command end=new Command(ms).stop(reason);
        try { row(run,profile,phase,Math.max(0,ms),0,new Inputs(),end,status,reason,true,zeroFailures); }
        finally { close(); }
    }

    private void row(String run,String profile,String phase,long ms,long dt,Inputs i,Command c,
                     Mechanisms.Output m,String error,boolean end,int zeroFailures) {
        String why=error.isEmpty() ? c.reason : error;
        String camera=end ? "CLOSED" : i.cameraAvailable ? i.vision.status : i.cameraNote;
        if (camera==null) camera="UNKNOWN";
        boolean quiet=c.quiet();
        // Compare actual fields before building a single string. The high-rate path allocates no CSV row.
        if (!end && at>=0 && (ms<=at || (ms-at<100 && !c.halt && (stats==null || !stats.pending()) && lastState.equals(c.state)
                && lastWhy.equals(why) && lastMechanism.equals(m.state) && lastInventory.equals(m.source)
                && lastCollected==m.collected && lastReleased==m.released && lastAttempts==m.attempts
                && lastFeeds==m.feedAttempts && lastQuiet==quiet && lastArmed==c.authorized
                && lastCamera.equals(camera)))) return;
        at=ms; lastState=c.state; lastMechanism=m.state; lastWhy=why; lastInventory=m.source;
        lastCollected=m.collected; lastReleased=m.released; lastAttempts=m.attempts; lastFeeds=m.feedAttempts;
        lastCamera=camera; lastQuiet=quiet; lastArmed=c.authorized;
        String state=end ? "CLOSED" : (c.halt ? "HALT_" : "")+c.state+"_"+m.state;
        boolean observed=!"UNKNOWN".equals(m.source);
        long age=i.cameraAgeMs>=0 ? i.cameraAgeMs : c.issuedMs-i.vision.timeMs;
        ColorDetections f=i.colors;
        ColorDetections.Detection target=f!=null && f.visible()>0 ? f.at(0) : null;
        double left=target!=null && target.ray!=null ? target.ray.leftDeg : i.vision.bearingDeg;
        StringBuilder csv=new StringBuilder(280);
        csv.append(clean(run)).append(',').append(clean(profile)).append(',').append(phase).append(',')
            .append(ms).append(',').append(clean(state)).append(',').append(clean(why)).append(',');
        if (observed) csv.append(m.low).append(',').append(m.high);
        else csv.append(',');
        csv.append(',');
        // Older producers have no availability bits. A positive count already records a pulse.
        if (m.entryObserved || m.collected>0) csv.append(m.collected);
        csv.append(',');
        if (m.exitObserved || m.released>0) csv.append(m.released);
        csv.append(',');
        csv.append(measured(i.sensors.leftTps)).append(',').append(measured(i.sensors.rightTps)).append(',')
            .append(measured(i.voltage)).append(',');
        if ((i.cameraAgeMs>=0 || i.vision.timeMs>0) && age>=0) csv.append(age);
        csv.append(',').append(dt).append(',').append(m.attempts).append(',').append(m.feedAttempts).append(',')
            .append(clean(m.source)).append(',').append(clean(camera)).append(',');
        if (f!=null) csv.append(f.total);
        csv.append(',');
        if (target!=null) csv.append(target.type).append(',').append(target.u).append(',').append(target.v)
                .append(',').append(target.confidence);
        else csv.append(",,,");
        csv.append(',').append(measured(left)).append(',');
        if (i.cameraAgeMs>=0 && f==null) csv.append(i.tagCount);
        csv.append(',');
        if (i.sticker!=null) csv.append(i.sticker.first);
        for (double wheel:c.wheels) csv.append(',').append(measured(wheel));
        csv.append(',').append(measured(c.mech.intake)).append(',');
        if (c.mech.gate!=null) csv.append(measured(c.mech.gate));
        csv.append(',').append(measured(c.demand(Role.LEFT))).append(',').append(measured(c.demand(Role.RIGHT)));
        csv.append(',').append(c.spinning() ? "power" : c.mech.leftTps!=0 ? "tps" : "off");
        csv.append(',').append(c.authorized?1:0).append(',').append(zeroFailures).append(',').append(dropped);
        if (stats!=null) csv.append(stats.consume());
        if (end) terminal=csv.toString();
        else offer(csv.toString());
    }
    @Override public void close() { finished=true; }
    /** Tests may wait for the writer AFTER outputs were stopped. */
    public boolean await(long ms) throws InterruptedException { worker.join(ms); return !worker.isAlive(); }
}

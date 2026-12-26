package org.firstinspires.ftc.teamcode.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/** A failed or slow disk can lose telemetry but must never hold up STOP. */
public final class Recorder implements AutoCloseable {
    public static final String HEADER="run,profile,phase,ms,state,reason,low,high,collected,released,"
        +"left_tps,right_tps,voltage,frame_age_ms,cycle_ms";
    public interface Destination { Writer open() throws IOException; }
    private final ArrayBlockingQueue<String> pending;
    private final Thread worker;
    private volatile boolean finished,failed;
    public int dropped;
    private String previous="";
    private long at=-1;

    public Recorder(int limit, Destination target) {
        pending=new ArrayBlockingQueue<>(limit);
        worker=new Thread(() -> write(target),"Temirobot-log");
        worker.setDaemon(true);
        worker.start();
    }
    public static Recorder start(File folder, String run) {
        return new Recorder(256,()-> {
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("log directory");
            File file=new File(folder,run+".csv");
            if (!file.createNewFile()) throw new IOException("run exists");
            return new OutputStreamWriter(new FileOutputStream(file),StandardCharsets.UTF_8);
        });
    }
    private void write(Destination target) {
        try (BufferedWriter w=new BufferedWriter(target.open())) {
            w.write(HEADER); w.newLine();
            int remaining=20;
            while (!finished || !pending.isEmpty()) {
                String line=pending.poll(50,TimeUnit.MILLISECONDS);
                if (line!=null) {
                    w.write(line); w.newLine();
                    if (--remaining==0) { w.flush(); remaining=20; }
                }
            }
        } catch (Exception error) { failed=true; }
    }
    public void offer(String line) {
        if (finished || failed || !pending.offer(line)) dropped++;
    }
    public boolean failed() { return failed; }
    private static String clean(String s) { return s==null ? "" : s.replace(',','_').replace('\n','_').replace('\r','_'); }
    private static String measured(double d) { return Double.isFinite(d) ? Double.toString(d) : ""; }
    public void record(String run, String profile, String phase, long ms, long dt, Inputs i, Command c,
                       Mechanisms.Output status, String error) {
        String why=error.isEmpty() ? c.reason : error;
        String state=c.state+"_"+status.state;
        String key=state+"_"+why+"_"+status.collected+"_"+status.released;
        if (at>=0 && (ms<=at || (ms-at<100 && key.equals(previous)))) return;
        previous=key; at=ms;
        long age=i.cameraAgeMs>=0 ? i.cameraAgeMs : c.issuedMs-i.vision.timeMs;
        offer(clean(run)+","+clean(profile)+","+phase+","+ms+","+clean(state)+","+clean(why)+","
            +status.low+","+status.high+","+status.collected+","+status.released+","
            +measured(i.sensors.leftTps)+","+measured(i.sensors.rightTps)+","+measured(i.voltage)+","
            +((i.cameraAgeMs>=0 || i.vision.timeMs>0) && age>=0 ? Long.toString(age) : "")+","+dt);
    }
    @Override public void close() { finished=true; }
    /** Tests may wait for the writer AFTER outputs were stopped. */
    public boolean await(long ms) throws InterruptedException { worker.join(ms); return !worker.isAlive(); }
}

package org.firstinspires.ftc.teamcode.core;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** One producer. Disk work and flushing stay off the control thread, even on STOP. */
public final class LineJournal implements AutoCloseable {
    public interface Destination { Writer open() throws IOException; }
    private final ArrayBlockingQueue<String> pending;
    private final Thread worker;
    private volatile boolean finished, failed;
    private String terminal;

    public LineJournal(int limit,Destination target,String header) {
        if (target==null || header==null) throw new IllegalArgumentException("journal target");
        pending=new ArrayBlockingQueue<>(limit);
        worker=new Thread(()->write(target,header),"Temirobot-log");
        worker.setDaemon(true);
        worker.start();
    }

    public static Destination newFile(File folder,String name) {
        if (folder==null || name==null || !name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}"))
            throw new IllegalArgumentException("local journal name");
        return ()->{
            if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) throw new IOException("log directory");
            File file=new File(folder,name);
            if (!file.createNewFile()) throw new IOException("run exists");
            return new OutputStreamWriter(new FileOutputStream(file),StandardCharsets.UTF_8);
        };
    }

    private void write(Destination target,String header) {
        try (BufferedWriter w=new BufferedWriter(target.open())) {
            w.write(header);
            w.newLine();
            int remaining=20;
            while (!finished || !pending.isEmpty()) {
                String line=pending.poll(50,TimeUnit.MILLISECONDS);
                if (line!=null) {
                    w.write(line);
                    w.newLine();
                    if (--remaining==0) { w.flush(); remaining=20; }
                }
            }
            if (terminal!=null) { w.write(terminal); w.newLine(); }
        } catch (Exception error) { failed=true; }
    }

    public boolean offer(String line) { return !finished && !failed && pending.offer(line); }
    public boolean failed() { return failed; }
    public boolean finished() { return finished; }
    public boolean drained() { return finished && !worker.isAlive(); }
    /** A final line is reserved outside the bounded queue. Publishing finished releases it to the writer. */
    public void finish(String line) {
        if (finished) return;
        terminal=line;
        finished=true;
    }
    @Override public void close() { finish(null); }
    /** Desktop verification only. Never join from an OpMode. */
    public boolean await(long ms) throws InterruptedException {
        if (ms<=0) throw new IllegalArgumentException("use a bounded wait");
        worker.join(ms);
        return !worker.isAlive();
    }
}

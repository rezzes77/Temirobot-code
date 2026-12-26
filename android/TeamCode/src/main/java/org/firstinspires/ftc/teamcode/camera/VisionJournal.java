package org.firstinspires.ftc.teamcode.camera;

import java.io.File;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.core.LineJournal;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Cluster;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization.Member;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;

/**
 * Optional passive camera trace. ASCII JSON lines, one record per accepted result.
 * No pixels, USB identifiers, gamepad IDs, raw SDK strings or poses of a robot.
 * Disk writes use a bounded queue. A footer is reserved even when the queue fills.
 */
public final class VisionJournal implements AutoCloseable {
    static final int LIMIT=4*1024*1024;
    private static final int RESERVE=1024;
    private final LimelightManager device;
    private final LineJournal lines;
    private final long start;
    private final int limit;
    private long last=-1;
    private int bytes,lost,frames;
    private boolean full,broken;
    private String note="";
    public final String run;

    public static VisionJournal record(File folder,LimelightManager stream,long now) {
        String id="V"+Long.toString(System.currentTimeMillis(),36);
        return new VisionJournal(LineJournal.newFile(folder,id+".jsonl"),stream,now,id,false,64,LIMIT);
    }

    VisionJournal(LineJournal.Destination destination,LimelightManager source,long now,String id,
                  boolean example,int queue,int maxBytes) {
        if (source==null || source.freshFrames()!=0 || now<0 || id==null ||
                !id.matches(example?"SIM_[A-Z0-9_]{1,36}":"V[a-z0-9]{1,24}") ||
                queue<1 || maxBytes<2048 || maxBytes>LIMIT) throw new IllegalArgumentException("vision trace");
        device=source;
        start=now;
        run=id;
        limit=maxBytes;
        String header="{\"version\":1,\"run\":\""+run+"\",\"source\":\""+(example?"SYNTHETIC":"FIELD")
                +"\",\"mode\":\""+device.mode+"\",\"slot\":"+device.expectedSlot()
                +",\"ttl\":"+device.maxAgeMs()+",\"hz\":"+device.pollHz()+"}";
        lines=new LineJournal(queue,destination,header);
        bytes=header.length()+2;
    }

    // Only the built-in status alphabet can appear as a string in the file.
    private static String status(String value) {
        if (value==null || value.isEmpty() || value.length()>64) return "UNKNOWN";
        for (int i=0;i<value.length();i++) {
            char ch=value.charAt(i);
            if (ch!='_' && !(ch>='0' && ch<='9') && !(ch>='A' && ch<='Z') &&
                    !(ch>='a' && ch<='z')) return "UNKNOWN";
        }
        return value;
    }

    private static void number(StringBuilder row,double value) {
        row.append(',');
        if (!Double.isFinite(value)) { row.append("null"); return; }
        // 1e-7 of a 4096 px frame is <0.001 px. Suppress noisy floating point tails.
        double rounded=Math.rint(value*1e7)/1e7;
        row.append(rounded==0 && value!=0 ? value : rounded);
    }

    private static void colors(StringBuilder row,ColorDetections frame) {
        row.append(",\"colors\":[").append(frame.sequence).append(',').append(frame.width)
            .append(',').append(frame.height).append(',').append(frame.flags).append(',').append(frame.total)
            .append(',').append(frame.count(Element.POLLEN)).append(',').append(frame.count(Element.RED_NECTAR))
            .append(',').append(frame.count(Element.BLUE_NECTAR)).append("],\"targets\":[");
        for (int i=0;i<frame.visible();i++) {
            if (i>0) row.append(',');
            ColorDetections.Detection d=frame.at(i);
            row.append("[\"").append(d.type).append('"');
            number(row,d.u); number(row,d.v); number(row,d.diameterFraction); number(row,d.confidence);
            number(row,d.ray==null?Double.NaN:d.ray.leftDeg);
            number(row,d.ray==null?Double.NaN:d.ray.upDeg);
            row.append(']');
        }
        row.append(']');
    }

    private void tags(StringBuilder row,long now) {
        row.append(",\"tags\":[");
        for (int i=0;i<device.members(now);i++) {
            if (i>0) row.append(',');
            Member m=device.member(now,i);
            row.append('[').append(m.id);
            number(row,m.xPx); number(row,m.yPx); number(row,m.offsetXPx); number(row,m.offsetYPx);
            number(row,m.areaPercent); number(row,m.right); number(row,m.down); number(row,m.forward);
            row.append(']');
        }
        row.append("],\"clusters\":[");
        boolean comma=false;
        for (int i=0;i<4;i++) {
            Cluster c=device.cluster(now,i);
            if (c==null) continue;
            if (comma) row.append(',');
            comma=true;
            row.append('[').append(c.first).append(',').append(c.mask).append(",\"").append(c.state).append('"');
            number(row,c.right); number(row,c.down); number(row,c.forward);
            number(row,c.rollDeg); number(row,c.residualCm); number(row,c.confidence);
            row.append(']');
        }
        row.append(']');
    }

    private String row(long now,boolean fresh,boolean end) {
        StringBuilder b=new StringBuilder(fresh?500:180);
        b.append("{\"ms\":").append(now-start).append(",\"type\":\"").append(end?"END":fresh?"FRAME":"STATE")
            .append("\",\"status\":\"").append(status(device.note())).append("\",\"actual\":").append(device.actualSlot())
            .append(",\"stats\":[").append(device.freshFrames()).append(',').append(device.repeats())
            .append(',').append(device.drops()).append(',').append(device.interruptions())
            .append(',').append(device.worstGapMs(now)).append(',').append(device.ageMedianMs())
            .append(',').append(device.ageP95Ms()).append(',').append(device.pipelineP95Ms())
            .append(',').append(device.parseP95Ms()).append("],\"lost\":").append(lost);
        if (fresh) {
            b.append(",\"valid\":").append(device.nativeValid(now)).append(",\"evidence\":").append(device.freshEvidence(now))
                .append(",\"time\":[").append(device.age(now));
            b.append(',').append(device.captureLatency(now)).append(',').append(device.processingLatency(now))
                .append(',').append(device.parseLatency(now)).append(']');
            if (device.mode==Mode.COLORS) colors(b,device.display(now));
            else tags(b,now);
        }
        if (end) b.append(",\"full\":").append(full).append(",\"error\":").append(broken);
        return b.append('}').toString();
    }

    /** Call immediately after poll with the same monotonic timestamp. No retry of old evidence. */
    public void sample(long now) {
        if (lines.finished() || failed()) return;
        if (now<start || now<last) { broken=true; return; }
        boolean fresh=device.freshAt(now) && device.freshFrames()>frames;
        if (!fresh && note.equals(device.note()) && now-last<1000) return;
        note=device.note();
        last=now;
        frames=device.freshFrames();
        if (full) { lost++; return; }
        try {
            String value=row(now,fresh,false);
            if (bytes+value.length()+2>limit-RESERVE) { lost++; full=true; return; }
            if (lines.offer(value)) bytes+=value.length()+2;
            else lost++;
        } catch (RuntimeException ignored) { broken=true; }
    }
    /** Close camera first. The final record carries aggregate counters, never cached observations. */
    public void finish(long now) {
        if (lines.finished()) return;
        if (now<last || now<start) { broken=true; now=Math.max(last,start); }
        try { lines.finish(row(now,false,true)); }
        catch (RuntimeException ignored) { broken=true; lines.close(); }
    }
    public int lost() { return lost; }
    public boolean full() { return full; }
    public boolean failed() { return broken || lines.failed(); }
    public boolean drained() { return lines.drained(); }
    @Override public void close() { lines.close(); }
    boolean await(long ms) throws InterruptedException { return lines.await(ms); }
}

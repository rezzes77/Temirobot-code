package com.qualcomm.hardware.limelightvision;

import com.qualcomm.robotcore.hardware.HardwareDevice;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Desktop OpMode lifecycle only. TeamCode is compiled against the original FTC AAR.
 * This stand-in has no USB or network operations. LLResult is the real SDK class.
 */
public final class Limelight3A implements HardwareDevice {
    public static final String HOST_MARKER="TEMIROBOT_MOCK_CAMERA_OUTSIDE_APK";
    private final boolean tags,failStop;
    private boolean running;
    private LLResult cached;
    public boolean offline,frozen,wrongSlot;
    public int starts,stops,reads;
    public Limelight3A(boolean tags,boolean failStop) {
        this.tags=tags; this.failStop=failStop;
    }
    public void start() {
        if (running) throw new AssertionError("duplicate open");
        starts++; running=true;
    }
    public void setPollRateHz(int hz) { if (hz!=30) throw new AssertionError("unexpected rate"); }
    public boolean isRunning() { return running; }
    public boolean isConnected() { return running && !offline; }
    public void stop() {
        if (!running) throw new AssertionError("duplicate close");
        running=false; stops++;
        if (failStop) throw new IllegalStateException("simulated stop failure");
    }
    public LLResult getLatestResult() {
        if (!isConnected()) throw new AssertionError("read without connection");
        if (frozen && cached!=null) return cached;
        try {
            int n=++reads;
            JSONObject row=new JSONObject().put("pID",wrongSlot?0:tags?2:1).put("ts",10000L+n*33L)
                    .put("v",1).put("pipelineType",tags?"Fiducial":"Python").put("cl",5).put("tl",12);
            if (tags) {
                JSONArray a=new JSONArray();
                for (int i=0;i<2;i++) a.put(new JSONObject().put("fID",30+i).put("fam","36h11")
                        .put("txp",8).put("typ",7).put("ta",1.32)
                        .put("t6t_cs",new JSONArray(new double[]{-.1651+i*.09525,.03,1.08,0,0,0})));
                row.put("Fiducial",a);
            } else {
                double[] p=new double[32];
                p[0]=7602; p[1]=n; p[2]=1; p[3]=1; p[4]=.45; p[5]=.61; p[6]=.07; p[7]=.86;
                p[8]=320; p[9]=240; p[10]=1; p[13]=1; p[31]=-n;
                row.put("PythonOut",new JSONArray(p));
            }
            cached=LLResult.parse(row);
            return cached;
        } catch (Exception ex) { throw new AssertionError(ex); }
    }
    public Manufacturer getManufacturer() { return Manufacturer.Unknown; }
    public String getDeviceName() { return HOST_MARKER; }
    public String getConnectionInfo() { return "SIM"; }
    public int getVersion() { return 1; }
    public void resetDeviceConfigurationForOpMode() { throw new AssertionError("no reset"); }
    public void close() { throw new AssertionError("no device close"); }
}

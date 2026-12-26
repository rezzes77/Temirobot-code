package org.firstinspires.ftc.teamcode.camera;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.json.JSONArray;
import org.json.JSONObject;

/** Synthetic paired stand measurements. No settings are read from or written to the robot. */
final class MountExample {
    private MountExample() {}
    // Camera coordinates (right, down, forward) in cm. The target is moved between stations.
    private static final int[][] FIT={{-23,6,103},{27,-18,114},{-45,-23,154},{44,8,166},
        {-12,-37,198},{61,-33,214},{-76,12,238},{21,8,261},{-33,-54,248},{12,15,135}};
    private static final int[][] TEST={{17,-10,109},{-31,-29,142},{0,16,176},{66,-46,233},{-55,-2,268}};
    private static final double[] SPACING={-16.51,-6.985,6.985,16.51};
    private static final CameraGeometry.Mount EXAMPLE=new CameraGeometry.Mount(9.5,-3.25,31.5,4,3,-1.5);

    private static void file(String[] args,String name,String text) throws Exception {
        byte[] data=text.getBytes(StandardCharsets.US_ASCII);
        if (args.length==1) Files.write(Paths.get(args[0]).resolve(name),data,StandardOpenOption.CREATE_NEW);
        else if (!Arrays.equals(Files.readAllBytes(Paths.get("data/demo",name)),data))
            throw new AssertionError("stand example changed "+name);
    }

    static void verify(String[] args) throws Exception {
        StringBuilder csv=new StringBuilder("run,source,split,station,from_ms,until_ms,target,forward_cm,left_cm,up_cm\n");
        capture(args,"tune",FIT,csv);
        capture(args,"test",TEST,csv);
        file(args,"mount.csv",csv.toString());
        System.out.println("MountExample PASS 2 synthetic SDK runs, 10 / 5 stationary locations");
    }

    private static void capture(String[] args,String split,int[][] points,StringBuilder csv) throws Exception {
        boolean test=points==TEST;
        String id="SIM_MOUNT_"+(test?"TEST":"TUNE");
        StringWriter text=new StringWriter();
        VisionJournalTest.Trace log=new VisionJournalTest.Trace(Mode.APRILTAG,()->text,256,VisionJournal.LIMIT,text,id);
        int at=0;
        for (int i=0;i<points.length;i++) {
            int[] p=points[i];
            CameraGeometry.BodyPoint body=EXAMPLE.fromCamera(p[0],p[1],p[2]);
            int first=30+4*(i%4);
            csv.append(String.format(Locale.ROOT,"%s,SYNTHETIC,%s,%s%02d,%d,%d,C%d,%.3f,%.3f,%.3f\n",
                id,split,test?"B":"A",i+1,at+101,at+880,first,body.forwardCm,body.leftCm,body.upCm));
            // Two empty observations while the target changes. Camera noise includes a
            // repeatable depth bias, small jitter per frame and imperfection per tag.
            for (int t=0;t<17;t++) {
                at+=50;
                JSONArray tags=new JSONArray();
                for (int j=0;t>=2 && j<4;j++) {
                    double x=p[0]+SPACING[j]+.11*((5*i+3)%7-3)+.03*((3*t+1)%5-2)+.02*(j%2);
                    double y=p[1]+.07*((i+2)%5-2)+.04*(t%7-3)+.03*(j%3);
                    double z=p[2]+.28*((3*i+2)%5-2)+.06*((2*t+3)%7-3)+.05*(j%2);
                    tags.put(new JSONObject().put("fID",first+j).put("fam","36h11")
                        .put("txp",Math.rint(x*305/z)).put("typ",Math.rint(-y*305/z)).put("ta",.3)
                        .put("t6t_cs",new JSONArray(new double[]{x/100,y/100,z/100,0,0,0})));
                }
                JSONObject packet=new JSONObject().put("pID",log.stream.expectedSlot()).put("ts",1_000_000L+at)
                    .put("cl",4.5).put("tl",23.5).put("v",tags.length()==0?0:1)
                    .put("pipelineType","Fiducial").put("Fiducial",tags);
                log.now+=50;
                log.accept(packet,3+t%7);
            }
        }
        log.stop();
        if (log.journal.lost()!=0 || log.journal.full()) throw new AssertionError("sample dropped");
        file(args,"mount-"+split+".jsonl",log.rows());
    }
}

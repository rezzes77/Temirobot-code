package tests;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;

/** Batched, host-only check of the lens/body axes used by the calibration report. */
public final class MountOracle {
    private MountOracle() {}
    public static void main(String[] args) throws Exception {
        int n=0;
        try (BufferedReader reader=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.US_ASCII))) {
            String line;
            while ((line=reader.readLine())!=null) {
                String[] fields=line.split(" ");
                if (fields.length!=12) throw new IllegalArgumentException("12 values expected");
                double[] v=new double[12];
                for (int i=0;i<v.length;i++) v[i]=Double.parseDouble(fields[i]);
                CameraGeometry.Mount mount=new CameraGeometry.Mount(v[0],v[1],v[2],v[3],v[4],v[5]);
                CameraGeometry.BodyPoint p=mount.fromCamera(v[6],v[7],v[8]);
                if (p==null || !(Math.abs(p.forwardCm-v[9])<1e-6 && Math.abs(p.leftCm-v[10])<1e-6
                        && Math.abs(p.upCm-v[11])<1e-6)) throw new AssertionError("line "+(n+1));
                n++;
            }
        }
        if (n==0) throw new AssertionError("missing samples");
        System.out.println("MountOracle PASS Java projects "+n+" points from the fitted angles");
    }
}

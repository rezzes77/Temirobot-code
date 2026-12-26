package tests;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.Lens;
import org.firstinspires.ftc.teamcode.vision.CameraGeometry.Ray;

/** Invert full-frame resizes using the actual Java lens. Compare with OpenCV, never grant movement. */
public final class LensOracle {
    private LensOracle() {}
    public static void main(String[] args) throws Exception {
        double maxRay=0,maxDeg=0;
        int points=0,groups=0,w=0,h=0;
        Lens lens=null;
        try (BufferedReader reader=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.US_ASCII))) {
            String line;
            while ((line=reader.readLine())!=null) {
                String[] tokens=line.split(" ");
                if (tokens[0].equals("L")) {
                    if (tokens.length!=4 && tokens.length!=14) throw new IllegalArgumentException("lens");
                    w=Integer.parseInt(tokens[1]);
                    h=Integer.parseInt(tokens[2]);
                    if (tokens.length==4) {
                        if (!tokens[3].equals("reference")) throw new IllegalArgumentException("reference");
                        lens=CameraGeometry.LL3A_REFERENCE;
                    } else {
                        double[] m=new double[11];
                        for (int i=0;i<m.length;i++) m[i]=Double.parseDouble(tokens[3+i]);
                        lens=new Lens((int)m[0],(int)m[1],m[2],m[3],m[4],m[5],m[6],m[7],m[8],m[9],m[10]);
                    }
                    if (lens.ray(0,0,w,h-1)!=null || lens.ray(w,0,w,h)!=null)
                        throw new AssertionError("invalid aspect ratio or coordinate");
                    groups++;
                    continue;
                }
                if (tokens.length!=6 || lens==null) throw new IllegalArgumentException("point");
                double[] v=new double[6];
                for (int i=0;i<v.length;i++) v[i]=Double.parseDouble(tokens[i]);
                Ray r=lens.ray(v[0],v[1],w,h);
                if (r==null) throw new AssertionError("unexpected invalid ray "+points);
                maxRay=Math.max(maxRay,Math.hypot(r.right-v[2],r.down-v[3]));
                maxDeg=Math.max(maxDeg,Math.hypot(r.leftDeg-v[4],r.upDeg-v[5]));
                if (!(maxRay<2e-6 && maxDeg<.00012)) throw new AssertionError("ray error at "+points);
                points++;
            }
        }
        if (groups!=12 || points!=groups*65*49) throw new AssertionError("incomplete grid");
        System.out.printf(Locale.US,"LensOracle PASS points=%d groups=%d max_ray=%.5g max_deg=%.5g%n",
                          points,groups,maxRay,maxDeg);
    }
}

package com.qualcomm.hardware.limelightvision;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.firstinspires.ftc.teamcode.vision.LimelightBalls;
import org.firstinspires.ftc.teamcode.vision.LimelightBalls.State;
import org.json.JSONObject;

/** Desktop only. The FTC parser has package visibility. Use actual SnapScript packets. */
public final class LLPacketTest {
    public static void main(String[] args) throws Exception {
        LimelightBalls balls=new LimelightBalls();
        int rows=0, hits=0;
        try (BufferedReader input=Files.newBufferedReader(Paths.get(args[0]))) {
            String line;
            while ((line=input.readLine())!=null) {
                JSONObject json=new JSONObject(line);
                int expected=json.getInt("expected");
                LLResult r=LLResult.parse(json);
                double[] data=r.getPythonOutput();
                State state=balls.read(20L*rows,r.getPipelineIndex(),r.getTimestamp(),0,
                        r.getCaptureLatency(),r.getTargetingLatency(),r.isValid(),data);
                State want=rows==0 ? State.WAIT_NEXT : expected==0 ? State.CLEAR : State.DETECTED;
                if (data.length!=32 || state!=want || balls.count()!=(rows==0 ? 0 : expected))
                    throw new AssertionError("Packet "+rows+" "+state+" wanted "+want);
                for (int i=0;i<balls.count();i++) {
                    int j=2+3*i;
                    if (balls.x(i)!=data[j] || balls.y(i)!=data[j+1] || balls.diameter(i)!=data[j+2])
                        throw new AssertionError("Coordinates "+rows);
                }
                hits+=balls.count();
                rows++;
            }
        }
        if (rows<100 || hits<50) throw new AssertionError("Too few frames");
        System.out.println("LLPacketTest PASS Python -> FTC SDK -> BallCheck frames="+rows+" balls="+hits);
    }
}

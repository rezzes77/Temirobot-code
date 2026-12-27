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
        LimelightBalls preview=new LimelightBalls(0);
        LimelightBalls quarantine=new LimelightBalls(0);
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
                if (data.length!=32 || data[0]!=7401 || state!=want || balls.count()!=(rows==0 ? 0 : expected))
                    throw new AssertionError("Packet "+rows+" "+state+" wanted "+want);
                for (int i=0;i<balls.count();i++) {
                    int j=8+3*i;
                    if (balls.x(i)!=data[j] || balls.y(i)!=data[j+1] || balls.diameter(i)!=data[j+2])
                        throw new AssertionError("Coordinates "+rows);
                    if (balls.hasAngles() && (!Double.isFinite(balls.yaw(i)) || !Double.isFinite(balls.pitch(i))))
                        throw new AssertionError("Angles "+rows);
                    if (i==0 && balls.hasAngles() && (Math.abs(data[6]-balls.yaw(0))>.001
                            || Math.abs(data[7]-balls.pitch(0))>.001))
                        throw new AssertionError("Disagreement with OpenCV "+rows);
                }
                // Slot 0 currently returns v=0 even with non-empty PythonOut.
                // Confirm that preview is separated from accepted observations.
                json.put("v",0);
                json.put("pID",0);
                LLResult raw=LLResult.parse(json);
                State status=preview.read(20L*rows,raw.getPipelineIndex(),raw.getTimestamp(),0,
                        raw.getCaptureLatency(),raw.getTargetingLatency(),raw.isValid(),raw.getPythonOutput());
                if (preview.count()!=0 || (expected>0 && rows>0 &&
                        (status!=State.INVALID_TARGET || preview.diagnosticCount()!=expected)))
                    throw new AssertionError("Preview "+rows+" "+status);
                if (expected==8 && preview.diagnosticDiameter(7)!=data[31])
                    throw new AssertionError("Last ball truncated by SDK");
                // Feed the offline lab identifier through the *real* SDK parser.
                // Neither a wrong slot nor copying that identifier into slot 0 is eligible.
                quarantine.read(20L*rows,0,raw.getTimestamp(),0,0,0,true,data);
                json.getJSONArray("PythonOut").put(0,7496);
                json.put("v",1);
                LLResult lab=LLResult.parse(json);
                if (lab.getPythonOutput()[0]!=7496 || !lab.isValid() ||
                        quarantine.read(20L*rows,0,lab.getTimestamp(),0,0,0,true,lab.getPythonOutput())!=State.BAD_PACKET ||
                        quarantine.count()!=0 || quarantine.diagnosticCount()!=0 ||
                        quarantine.read(20L*rows,3,lab.getTimestamp(),0,0,0,true,lab.getPythonOutput())!=State.WRONG_SLOT ||
                        quarantine.count()!=0 || quarantine.diagnosticCount()!=0)
                    throw new AssertionError("Experimental stream must stay off the robot, row "+rows);
                hits+=balls.count();
                rows++;
            }
        }
        if (rows<100 || hits<50 || balls.count()!=8) throw new AssertionError("Incomplete stream");
        System.out.println("LLPacketTest PASS Python -> FTC SDK -> BallCheck frames="+rows+" balls="+hits+
                " lab7496 rejected="+(2*rows));
    }
}

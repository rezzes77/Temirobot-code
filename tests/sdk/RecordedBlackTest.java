package com.qualcomm.hardware.limelightvision;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.firstinspires.ftc.teamcode.vision.LimelightBalls;
import org.firstinspires.ftc.teamcode.vision.LimelightBalls.State;
import org.json.JSONObject;

/** Synthesized BB9.5 scenes or a separately supplied local regression set. No USB contact. */
public final class RecordedBlackTest {
    private static int checks;
    private static void check(boolean ok,String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }

    private static State read(LimelightBalls decoder,LLResult frame,long extraAge) {
        return decoder.read(Math.round(frame.getTimestamp()),frame.getPipelineIndex(),frame.getTimestamp(),
                extraAge,frame.getCaptureLatency(),frame.getTargetingLatency(),frame.isValid(),frame.getPythonOutput());
    }

    public static void main(String[] args) throws Exception {
        Path oracle=Paths.get(args[0]);
        int total=0,previews=0,points=0;
        boolean archive=args.length==2;
        Path folder=archive?Paths.get(args[1]):Paths.get("data","demo");
        int[] expected=archive?new int[]{89,103,95}:new int[]{26,68,4};
        try (BufferedWriter out=Files.newBufferedWriter(oracle,StandardCharsets.US_ASCII)) {
            out.write("series,idx,status,preview,accepted,xRight,yDown,dWidth,yawLeft,pitchUp\n");
            for (int session=1;session<=3;session++) {
                Path source=folder.resolve("bb95-"+session+".jsonl");
                List<String> lines=Files.readAllLines(source,StandardCharsets.UTF_8);
                JSONObject header=new JSONObject(lines.get(0)),last=new JSONObject(lines.get(lines.size()-1));
                check(lines.size()==37 && header.getInt("slot")==0 &&
                        (archive?"archive":"synthetic").equals(header.getString("source")),"source");
                check("CLOSED".equals(last.getString("end")) && last.getInt("samples")==35,"summary");
                LimelightBalls preview=new LimelightBalls(0),valid=new LimelightBalls(0),wrong=new LimelightBalls(9);
                int local=0;
                for (int j=1;j<=35;j++) {
                    JSONObject obj=new JSONObject(lines.get(j));
                    LLResult frame=LLResult.parse(obj);
                    check(obj.getInt("idx")==j && frame.getPipelineIndex()==0 && !frame.isValid(),"source v0");
                    double[] packet=frame.getPythonOutput();
                    check(packet.length==32 && packet[0]==7401 && packet[3]==(archive?960:640)
                            && packet[4]==(archive?720:480),"packet");
                    State state=read(preview,frame,0);
                    int n=preview.diagnosticCount();
                    check(state==(packet[2]>0?State.INVALID_TARGET:j==1?State.WAIT_NEXT:State.CLEAR)
                            && preview.count()==0,"promotion");
                    check(n==(j==1?0:(int)packet[2]) && (n==0 || preview.hasAngles()),"warmup");
                    total++;
                    if (n>0) previews++;
                    local+=n;
                    out.write(session+","+j+","+state+","+n+","+preview.count());
                    for (int i=0;i<n;i++) {
                        check(preview.diagnosticX(i)==packet[8+3*i] && preview.diagnosticY(i)==packet[9+3*i]
                                && preview.diagnosticDiameter(i)==packet[10+3*i],"coordinates");
                        out.write(","+preview.diagnosticX(i)+","+preview.diagnosticY(i)+","+preview.diagnosticDiameter(i)
                                +","+preview.diagnosticYaw(i)+","+preview.diagnosticPitch(i));
                    }
                    out.newLine();
                    // These are deliberately perturbed copies, separate from the recorded trace.
                    check(read(preview,frame,0)==State.REPEATED && preview.diagnosticCount()==0,"duplicate");
                    check(read(preview,frame,221)==State.STALE && preview.diagnosticCount()==0,"stale");
                    check(read(wrong,frame,0)==State.WRONG_SLOT && wrong.count()==0,"wrong slot");
                    obj.put("v",1);
                    State altered=read(valid,LLResult.parse(obj),0);
                    check(altered==(j==1?State.WAIT_NEXT:n==0?State.CLEAR:State.DETECTED)
                            && valid.count()==n,"altered v=1");
                    obj.getJSONArray("PythonOut").put(6,packet[6]+1.0);
                    check(read(valid,LLResult.parse(obj),0)==State.BAD_PACKET && valid.count()==0,"altered angle");
                }
                check(local==expected[session-1],"count series "+session);
                points+=local;
            }
        }
        check(total==105 && previews==(archive?102:64) && points==(archive?287:98),"combined");
        System.out.println("BB9.5 SDK PASS "+(archive?"local":"synthetic")+" records="+total+" preview_frames="+previews+
                " observations="+points+" accepted=0 checks="+checks);
    }
}

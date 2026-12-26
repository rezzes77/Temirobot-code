"""Run the original logic outside Android. No edits to the legacy sources."""
from pathlib import Path
import subprocess as sp
import tempfile
import sys

root = Path(__file__).resolve().parents[1]
old = root / 'teamcode (2)'


def run(*args):
    sp.run(args, check=True, cwd=old)


def section(source, start, end):
    return source[source.index(start):source.index(end, source.index(start))]


def main(out):
    # Preserve the entire pure nested controller. Drop only the outer SDK OpMode.
    b = (old/'BasketTagAssist.java').read_text()
    (out/'BasketTagAssist.java').write_text(
        'package org.firstinspires.ftc.teamcode;\nimport java.util.Locale;\n'
        'public class BasketTagAssist {\n' +
        section(b, '    private static final int TAG_ID', '    private final DcMotor[] drive')+'}\n')
    # Execute the two unsafe historical paths with a 10 ms clock. No matcher or Hub.
    m = (old/'MyAmirAuto.java').read_text()
    c = (old/'BallCollector.java').read_text()
    harness = """
import java.util.*;
import org.firstinspires.ftc.teamcode.vision.*;
class Before {
    static long now;
    static int fired, rollers, reported=-1;
    static class Device {
        final String name;
        double power;
        Device(String name){this.name=name;}
        void setPower(double v) {
            power=v;
            if(v!=0 && (name.equals("intake")||name.startsWith("shooter"))) {
                System.out.println(now+" ms "+name+" "+v);
                rollers++;
            }
        }
        void setPosition(double v) {
            if(v==0.3){System.out.println(now+" ms active gate "+v); fired++;}
        }
    }
    Device frontLeft=new Device("FL"), frontRight=new Device("FR"),
           backLeft=new Device("BL"), backRight=new Device("BR"), servo=new Device("gate");
    static class UI {
        void addData(String k, Object v){if(k.equals("Collected"))reported=(int)v;}
        void addLine(String k){}
        void update(){}
    }
    UI telemetry=new UI();
    void idle(){now+=10;}
    boolean opModeIsActive(){return now<30000;}
    static class RotatedRect { RotatedRect center; double x,y; }
    RotatedRect findClosestBall(){return null;}
    void showVision(String s,int n,RotatedRect r){}
    void test(){
    """ + section(m, '        intake = hardwareMap.get', '        servo = hardwareMap.get').replace(
        'hardwareMap.get(DcMotor.class, ', 'new Device(').replace('        ', '        Device ') + """
    this.intake=intake;this.shooterLeft=shooterLeft;this.shooterRight=shooterRight;
    """ + section(m,'        long matchStart', '    private RotatedRect findClosestBall').replace(
        'visionPortal.close();','') + section(m,'    private void setDrive','    private void showVision') + """
    Device intake,shooterLeft,shooterRight;
    """ + section(m,'    private static final int CAM_WIDTH','    private DcMotor frontLeft') + """
    static class Camera {
        TrackedBall ball=new TrackedBall(7,BallColor.YELLOW,160,120,20,false,1,1,20,0,0,0,0,0,1,false);
        int getFrameCount(){return 1;}
        List<TrackedBall> getBalls(){return Collections.singletonList(ball);}
        TrackedBall getBestTarget(){return ball;}
    }
    static class Range {static double clip(double n,double a,double b){return Math.max(a,Math.min(b,n));}}
    static class Missing {
        static final String INTAKE_MOTOR="intake";
        Device left=new Device("l"),right=new Device("r"),leftBack=left,rightBack=right,intake=null;
        Camera balls=new Camera();
    """ + section(c,'    static final double INTAKE_POWER','    private final DcMotor') + section(
        c,'    private Step step','    public BallCollector(') + c[c.index('    public void collectStep()'):] + """
    public static void main(String[] args) {
        new Before().test();
        System.out.println("empty camera, Collected="+reported);
        if(reported!=0 || fired==0 || rollers==0)throw new AssertionError("empty camera");
        now=0; Missing no=new Missing(); double bad=0;
        for(;now<3000;now+=10) {
            no.collectStep();
            if(now>Missing.STALE_MS)bad=Math.max(bad,no.left.power);
        }
        System.out.println("stale + missing intake peak="+bad+" counted="+no.getCollected());
        if(bad<=0 || no.getCollected()!=1)throw new AssertionError("stale");
        System.out.println("REPRODUCED two unsafe legacy behaviours (simulation only)");
    }
}
"""
    (out/'Before.java').write_text(harness.replace('System.currentTimeMillis()', 'nowClock()')
        .replace('class Before {', 'class Before { static long nowClock(){return now;}'))
    run(sys.executable, '-B', 'tests/test_black_balls.py', out/'black.csv')
    run('javac','-encoding','UTF-8','--release','8','-Xlint:-options','-d',out,
        'vision/BallColor.java','vision/BallDetectionConfig.java','vision/TrackedBall.java',
        'BallChaseController.java','BlackBallConfig.java','BlackBallTracker.java','BlackBallController.java',
        out/'BasketTagAssist.java',out/'Before.java', *sorted((old/'tests').glob('*.java')))
    for name in ['BallChaseControllerTest','BasketTagAssistTest','BlackBallTest']:
        run('java','-ea','-cp',out,'org.firstinspires.ftc.teamcode.'+name,
            *([out/'black.csv'] if name=='BlackBallTest' else []))
    run('java','-ea','-cp',out,'Before')


if __name__ == '__main__':
    with tempfile.TemporaryDirectory(prefix='legacy ') as work:
        main(Path(work))

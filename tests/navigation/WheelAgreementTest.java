package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.WheelAgreement;
import org.firstinspires.ftc.teamcode.navigation.WheelAgreement.Result;

public final class WheelAgreementTest {
    private static int checks;
    private static void ok(boolean v) { if (!v) throw new AssertionError("step "+checks); checks++; }
    public static void main(String[] args) {
        WheelAgreement a=new WheelAgreement(29,77,150,.031,.15,150);
        ok(a.accept(100,0,0,0)==Result.TIME);
        a.reset(0,0);
        ok(a.accept(100,8.1,8.1,0)==Result.SPEED);
        ok(a.failed() && a.accept(200,1,1,0)==Result.SPEED);
        a.reset(0,0);
        ok(a.accept(100,-2,2,0)==Result.OK);
        ok(a.accept(200,-2,2,0)==Result.ROTATION);
        a.reset(0,0);
        ok(a.accept(100,0,0,1)==Result.OK);
        ok(a.accept(200,0,0,0)==Result.OK);
        ok(a.accept(300,0,0,Double.NaN)==Result.NO_YAW);
        ok(a.accept(400,0,0,0)==Result.NO_YAW);
        ok(a.accept(500,0,0,0)==Result.OK);
        ok(a.accept(600,Double.NaN,0,0)==Result.INVALID);
        a.reset(0,0);
        ok(a.accept(151,0,0,0)==Result.TIME);
        a.reset(0,0);
        // Reports of 4 cm for each side, no turn. Actual travel of 2 cm would be indistinguishable.
        for (int t=100;t<=3000;t+=100) ok(a.accept(t,4,4,0)==Result.OK);
        Random r=new Random(75013);
        double yaw=3.13;
        a.reset(0,yaw);
        for (int i=1;i<=100000;i++) {
            double ds=12*r.nextDouble()-6, turn=.6*r.nextDouble()-.3;
            yaw=Pose2.wrap(yaw+turn);
            ok(a.accept(i*100L,ds-turn*14.5,ds+turn*14.5,Pose2.wrap(yaw+.006*r.nextDouble()))==Result.OK);
        }
        System.out.println("WheelAgreementTest PASS checks="+checks+" seed=75013");
    }
}

package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.DigitalChannel;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.hardware.Servo;
import com.qualcomm.robotcore.util.RobotLog;
import org.firstinspires.ftc.robotcore.external.navigation.CurrentUnit;
import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;
import static org.firstinspires.ftc.teamcode.BlackBallController.*;

final class BlackBallHardware {
    private final DcMotor[] motors=new DcMotor[7];
    private final double[] w=new double[4];
    private Servo gate,pusher;
    private DigitalChannel beam;
    private boolean configured, liveFeed;
    private static boolean same(DcMotor a,DcMotor b) {
        return a==b || (a!=null && b!=null && a.getController()==b.getController()
                && a.getPortNumber()==b.getPortNumber());
    }
    void init(HardwareMap hw,Profile profile) {
        liveFeed=profile.eject;
        if (liveFeed && !canEject()) throw new IllegalArgumentException("Incomplete feed profile");
        DcMotor fr=hw.tryGet(DcMotor.class,FR), alt=hw.tryGet(DcMotor.class,FR_ALT);
        if (fr!=null && alt!=null && !same(fr,alt)) throw new IllegalArgumentException("Ambiguous FR");
        motors[0]=hw.get(DcMotor.class,FL);
        motors[1]=fr!=null ? fr : hw.get(DcMotor.class,FR_ALT);
        motors[2]=hw.get(DcMotor.class,BL);
        motors[3]=hw.get(DcMotor.class,BR);
        motors[4]=hw.get(DcMotor.class,INTAKE);
        if (JAM_AMPS>0 && !(motors[4] instanceof DcMotorEx))
            throw new IllegalArgumentException("No intake current support");
        if (profile.beam) {
            beam=hw.get(DigitalChannel.class,CAPTURE_INPUT);
            beam.setMode(DigitalChannel.Mode.INPUT);
        }
        if (liveFeed) {
            motors[5]=hw.get(DcMotor.class,LEFT);
            motors[6]=hw.get(DcMotor.class,RIGHT);
            if (FEEDER==Feeder.SEPARATE_SERVO) pusher=hw.get(Servo.class,PUSHER);
        }
        gate=hw.get(Servo.class,GATE);
        if (pusher!=null && (gate==pusher || (gate.getController()==pusher.getController() &&
                gate.getPortNumber()==pusher.getPortNumber())))
            throw new IllegalArgumentException("Gate and pusher share a port");
        for (int i=0;i<motors.length;i++) {
            if (motors[i]==null) continue;
            for (int j=0;j<i;j++) if (same(motors[i],motors[j]))
                throw new IllegalArgumentException("Duplicate motor port at indices "+j+","+i);
        }
        configured=true;
        for (int i=0;i<motors.length;i++) {
            DcMotor m=motors[i];
            if (m==null) continue;
            m.setPower(0);
            m.setDirection(i==0 || i==3 || i==6 ?
                    DcMotorSimple.Direction.REVERSE : DcMotorSimple.Direction.FORWARD);
            m.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
            m.setZeroPowerBehavior(i>=5 ? DcMotor.ZeroPowerBehavior.FLOAT : DcMotor.ZeroPowerBehavior.BRAKE);
        }
        if (pusher!=null) pusher.setPosition(PUSH_HOME);
        gate.setPosition(GATE_HOME);
    }
    boolean blocked() { return beam!=null && (beam.getState()!=ACTIVE_LOW); }
    boolean overload() {
        if (JAM_AMPS<=0) return false;
        double amps=((DcMotorEx)motors[4]).getCurrent(CurrentUnit.AMPS);
        if (!(amps>=0 && amps<Double.POSITIVE_INFINITY))
            throw new IllegalStateException("Invalid intake current");
        return amps>=JAM_AMPS;
    }
    void apply(Commands c) {
        if (!configured || (!liveFeed && (c.spin || c.gate || c.push))
                || (c.push && (!c.gate || !c.spin))
                || ((c.gate || c.spin) && (c.drive!=0 || c.turn!=0)))
            throw new IllegalStateException("Output interlock");
        wheels(w,c.drive,c.turn);
        for (int i=0;i<4;i++) motors[i].setPower(w[i]);
        if (!c.push) {
            motors[4].setPower(c.intake);
            if (pusher!=null) pusher.setPosition(PUSH_HOME);
        }
        if (liveFeed) {
            motors[5].setPower(c.spin ? SHOT_LEFT : 0);
            motors[6].setPower(c.spin ? SHOT_RIGHT : 0);
        }
        gate.setPosition(c.gate ? GATE_OPEN : GATE_HOME);
        if (c.push) {
            if (pusher!=null) pusher.setPosition(PUSH_OUT);
            else if (FEEDER==Feeder.INTAKE_ROLLERS) motors[4].setPower(FEED_POWER);
            else throw new IllegalStateException("No feeder");
        }
    }
    void stop() {
        for (DcMotor m:motors) if (m!=null) {
            try { m.setPower(0); }
            catch (RuntimeException ex) { RobotLog.ee("BlackBall","motor stop: "+ex); }
        }
        if (!configured) return;
        try { if (pusher!=null) pusher.setPosition(PUSH_HOME); }
        catch (RuntimeException ex) { RobotLog.ee("BlackBall","pusher stop: "+ex); }
        try { gate.setPosition(GATE_HOME); }
        catch (RuntimeException ex) { RobotLog.ee("BlackBall","gate stop: "+ex); }
    }
}

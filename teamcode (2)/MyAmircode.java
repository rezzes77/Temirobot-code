package org.firstinspires.myamircode.teamcode;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.Servo;

@TeleOp(name = "MyAmircode", group = "Amir")
public class MyAmircode extends LinearOpMode {

    private static final double SHOOTER_POWER = -0.85;
    private static final double SHOOTER_RIGHT_SCALE = 0.85;

    private static final double INTAKE_POWER = -1.0;
    private static final double OUTTAKE_POWER = 1.0;

    private static final double SERVO_HOME = 0.85;
    private static final double SERVO_ACTIVE = 0.3;

    @Override
    public void runOpMode() {

        DcMotor frontLeft  = hardwareMap.get(DcMotor.class, "frontLeft");
        DcMotor frontRight = hardwareMap.tryGet(DcMotor.class, "AmirRight");
        if (frontRight == null) {
            frontRight = hardwareMap.get(DcMotor.class, "frontRight");
        }
        DcMotor backLeft   = hardwareMap.get(DcMotor.class, "backLeft");
        DcMotor backRight  = hardwareMap.get(DcMotor.class, "backRight");

        DcMotor spinner = hardwareMap.get(DcMotor.class, "spinner");

        DcMotor intake = hardwareMap.get(DcMotor.class, "intake");

        DcMotor shooterLeft  = hardwareMap.get(DcMotor.class, "shooterLeft");
        DcMotor shooterRight = hardwareMap.get(DcMotor.class, "shooterRight");

        Servo servo = hardwareMap.get(Servo.class, "servo");

        frontLeft.setDirection(DcMotorSimple.Direction.REVERSE);
        backLeft.setDirection(DcMotorSimple.Direction.FORWARD);
        frontRight.setDirection(DcMotorSimple.Direction.FORWARD);
        backRight.setDirection(DcMotorSimple.Direction.REVERSE);

        shooterLeft.setDirection(DcMotorSimple.Direction.FORWARD);
        shooterRight.setDirection(DcMotorSimple.Direction.REVERSE);

        intake.setDirection(DcMotorSimple.Direction.FORWARD);

        frontLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        frontRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        backLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        backRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        spinner.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        intake.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);

        shooterLeft.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);
        shooterRight.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);

        servo.setPosition(SERVO_HOME);

        telemetry.addLine("АМИР КРАШ КРУТОЙ");
        telemetry.addLine("РАХАТ КРУТОЙ");
        telemetry.addLine("АЗАЛЯ КРУТОЙ");
        telemetry.addLine("САЛТАНАТ КРУТОЙ");
        telemetry.addLine("Готов к старту");
        telemetry.update();

        waitForStart();

        while (opModeIsActive()) {

            double drive = gamepad1.left_stick_x;
            double turn  =  -gamepad1.left_stick_y;

            double leftPower  = drive + turn;
            double rightPower = drive - turn;

            double max = Math.max(Math.abs(leftPower), Math.abs(rightPower));
            if (max > 1.0) {
                leftPower  /= max;
                rightPower /= max;
            }

            frontLeft.setPower(leftPower);
            backLeft.setPower(leftPower);
            frontRight.setPower(rightPower);
            backRight.setPower(rightPower);

            double spinnerPower = -gamepad1.right_stick_y;
            spinner.setPower(spinnerPower);

            String intakeState;
            if (gamepad1.right_bumper) {
                intake.setPower(INTAKE_POWER);
                intakeState = "СБОР";
            } else if (gamepad1.left_bumper) {
                intake.setPower(OUTTAKE_POWER);
                intakeState = "ВЫПЛЁВЫВАНИЕ";
            } else {
                intake.setPower(0);
                intakeState = "СТОП";
            }

            if (gamepad1.triangle) {
                shooterLeft.setPower(SHOOTER_POWER);
                shooterRight.setPower(SHOOTER_POWER * SHOOTER_RIGHT_SCALE);
            } else {
                shooterLeft.setPower(0);
                shooterRight.setPower(0);
            }

            if (gamepad1.square) {
                servo.setPosition(SERVO_ACTIVE);
            } else {
                servo.setPosition(SERVO_HOME);
            }

            telemetry.addLine("АМИР КРАШ КРУТОЙ");
            telemetry.addLine("РАХАТ КРУТОЙ");
            telemetry.addLine("АЗАЛЯ КРУТОЙ");
            telemetry.addLine("САЛТАНАТ КРУТОЙ");
            telemetry.addData("Левая сторона", "%.2f", leftPower);
            telemetry.addData("Правая сторона", "%.2f", rightPower);
            telemetry.addData("Крутилка", "%.2f", spinnerPower);
            telemetry.addData("Интейк", intakeState);
            telemetry.addData("Шутер", gamepad1.triangle ? "ВКЛ" : "ВЫКЛ");
            telemetry.addData("Серво", gamepad1.square ? "АКТИВНО" : "ДОМА");
            telemetry.update();
        }
    }
}
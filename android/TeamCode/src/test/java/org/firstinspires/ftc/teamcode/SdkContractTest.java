package org.firstinspires.ftc.teamcode;

import com.qualcomm.robotcore.eventloop.opmode.*;
import com.qualcomm.robotcore.hardware.Gamepad;
import java.lang.reflect.Modifier;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.hardware.Pads;
import org.firstinspires.ftc.teamcode.opmode.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SdkContractTest {
    @Test public void manualRegistrationAndLiveInputs() throws Exception {
        assertTrue(LinearOpMode.class.isAssignableFrom(PracticeManual.class));
        assertTrue(Modifier.isPublic(PracticeManual.class.getConstructor().getModifiers()));
        assertFalse(PracticeManual.class.isAnnotationPresent(Disabled.class));
        TeleOp registration=PracticeManual.class.getAnnotation(TeleOp.class);
        assertEquals("Practice",registration.group());
        assertEquals("Temirobot Manual",registration.name());
        Gamepad g=new Gamepad();
        g.setGamepadId(6);
        Command c=new Command(0);
        c.manual=Command.Manual.ARM;
        assertFalse(Pads.permitManual(g,c,.08));
        g.cross=true;
        assertTrue(Pads.permitManual(g,c,.08));
        g.dpad_right=true;
        assertFalse(Pads.permitManual(g,c,.08));
        g.dpad_right=false; g.left_trigger=.5f;
        assertFalse(Pads.permitManual(g,c,.08));
        g.left_trigger=0;
        g.cross=false;
        c.manual=Command.Manual.HOME;
        assertFalse(Pads.permitManual(g,c,.08));
        g.dpad_up=true;
        assertTrue(Pads.permitManual(g,c,.08));
        g.dpad_up=false;
        c.manual=Command.Manual.NONE;
        c.mech.intake=Profile.MANUAL_IN;
        g.right_bumper=true;
        assertTrue(Pads.permitManual(g,c,.08));
        g.left_bumper=true;
        assertFalse(Pads.permitManual(g,c,.08));
        g.right_bumper=false;
        assertFalse(Pads.permitManual(g,c,.08));
        c.mech.intake=Profile.MANUAL_OUT;
        assertTrue(Pads.permitManual(g,c,.08));
        c.mech.intake=0; g.left_bumper=false;
        c.manual=Command.Manual.SPIN;
        g.triangle=true;
        assertTrue(Pads.permitManual(g,c,.08));
        c.manual=Command.Manual.OPEN;
        assertFalse(Pads.permitManual(g,c,.08));
        g.square=true;
        assertTrue(Pads.permitManual(g,c,.08));
        g.triangle=false;
        assertFalse(Pads.permitManual(g,c,.08));
        g.y=true; g.left_stick_y=-.4f;
        assertFalse(Pads.permitManual(g,c,.08));
        g.left_stick_y=0; g.circle=true;
        assertFalse(Pads.permitManual(g,c,.08));
    }
    @Test public void annotationsAndConstructors() throws Exception {
        for (Class<?> mode:new Class<?>[]{Driver.class, MatchAuto.class, Inspect.class, DryRun.class, PortCheck.class,
                IntakeCheck.class, FeederCheck.class, ShooterCheck.class, VisionCheck.class, AutoCheck.class}) {
            assertTrue(LinearOpMode.class.isAssignableFrom(mode));
            assertTrue(Modifier.isPublic(mode.getConstructor().getModifiers()));
            assertEquals(mode==PortCheck.class, mode.isAnnotationPresent(Disabled.class));
            TeleOp tele=mode.getAnnotation(TeleOp.class);
            Autonomous auto=mode.getAnnotation(Autonomous.class);
            assertEquals(mode==MatchAuto.class,auto!=null);
            assertEquals(mode!=MatchAuto.class,tele!=null);
            assertEquals(mode==MatchAuto.class || mode==Driver.class ? "Match":"Diagnostics",
                    auto==null?tele.group():auto.group());
            assertEquals("Temirobot "+(auto!=null?"Auto":mode.getSimpleName()),auto==null?tele.name():auto.name());
        }
    }

    @Test public void practiceDriveRegistrationAndLiveHold() throws Exception {
        assertTrue(LinearOpMode.class.isAssignableFrom(PracticeDrive.class));
        assertTrue(Modifier.isPublic(PracticeDrive.class.getConstructor().getModifiers()));
        assertFalse(PracticeDrive.class.isAnnotationPresent(Disabled.class));
        TeleOp mode=PracticeDrive.class.getAnnotation(TeleOp.class);
        assertEquals("Temirobot Drive",mode.name());
        assertEquals("Practice",mode.group());
        Gamepad g=new Gamepad();
        g.setGamepadId(7);
        assertFalse(Pads.permitDrive(g));
        g.right_bumper=true;
        assertTrue(Pads.permitDrive(g));
        g.circle=true;
        assertFalse(Pads.permitDrive(g));
        g.circle=false;g.start=true;
        assertFalse(Pads.permitDrive(g));
        g.start=false;g.setGamepadId(Gamepad.ID_UNASSOCIATED);
        assertFalse(Pads.permitDrive(g));
    }

    @Test public void liveMatchInterlocks() {
        Gamepad g=new Gamepad();
        g.setGamepadId(1);
        Command c=new Command(0);
        c.mech.intake=.3;
        g.right_bumper=true;
        assertFalse(Pads.permitMatch(g,c,.08));
        g.dpad_right=true;
        assertTrue(Pads.permitMatch(g,c,.08));
        g.right_bumper=false;
        assertFalse(Pads.permitMatch(g,c,.08));
        c.mech.intake=-.3;
        g.left_bumper=true;
        assertTrue(Pads.permitMatch(g,c,.08));
        g.left_bumper=false;
        assertFalse(Pads.permitMatch(g,c,.08));
        c.mech.intake=0;
        c.mech.leftTps=900; c.mech.rightTps=800;
        assertFalse(Pads.permitMatch(g,c,.08));
        g.triangle=true;
        assertTrue(Pads.permitMatch(g,c,.08));
        c.mech.intake=.2; c.mech.feeding=true;
        assertTrue(Pads.permitMatch(g,c,.08));
        g.circle=true;
        assertFalse(Pads.permitMatch(g,c,.08));
    }
    @Test public void liveVetoWhileWritingFeed() {
        Gamepad g=new Gamepad();
        g.setGamepadId(7);
        g.y=true;
        assertTrue(Pads.permitFeed(g,false,.08));
        assertFalse(Pads.permitFeed(g,true,.08));
        g.dpad_left=true;
        assertTrue(Pads.permitFeed(g,true,.08));
        g.b=true;
        assertFalse(Pads.permitFeed(g,true,.08));
        g.b=g.y=false;
        assertFalse(Pads.permitFeed(g,true,.08));
        g.y=true;g.left_stick_y=.3f;
        assertFalse(Pads.permitFeed(g,true,.08));
        g.left_stick_y=0;g.dpad_down=true;
        assertFalse(Pads.permitFeed(g,true,.08));
    }
    @Test public void realReportAndPlayStationAliases() {
        Gamepad g=new Gamepad();
        g.setGamepadId(7);
        g.a=g.x=g.y=g.b=true;
        g.left_stick_x=.25f; g.left_stick_y=-1;g.right_stick_x=-.5f;
        g.left_trigger=.7f;g.right_trigger=.85f;
        g.left_bumper=g.right_bumper=g.dpad_down=g.dpad_left=g.dpad_right=g.dpad_up=true;
        Gamepad report=new Gamepad();
        report.copy(g);
        assertTrue(report.cross && report.square && report.triangle && report.circle);
        Inputs.Pad result=new Inputs.Pad();
        Pads.read(report,result);
        assertTrue(result.valid() && result.rb && result.lb && result.x && result.y && result.a && result.b);
        assertTrue(result.up && result.down && result.left && result.right);
        assertEquals(1,result.forward,0);
        assertEquals(-.25,result.strafe,0);
        assertEquals(.5,result.turn,0);
        assertEquals(.7,result.lt,.001);assertEquals(.85,result.rt,.001);
        g.start=true; Pads.read(g,result); assertFalse(result.valid());
        g.start=false;g.setGamepadId(Gamepad.ID_UNASSOCIATED);Pads.read(g,result);assertFalse(result.valid());
    }
}

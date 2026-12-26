package tests;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.scoring.ShotTable;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.teamcode.vision.BallObservation.Kind;

import static tests.Rig.*;

/** From a list of observations, through the real selectors and controller, to every fake port.
 * 25 Hz vision, 50 Hz control. Separate from pixel tests and Android SDK type tests. */
public final class VisionFlowTest {
    enum Fault { NONE, LOST, AMBIGUOUS, ROLL, FROZEN, REPLAY, WRONG_SIDE, YAW, RED, BLUE }

    private static Profile setup(Alliance alliance) {
        Profile p = robot();
        p.alliance = alliance;
        p.mechanisms.tested = new ShotTable.Row[]{new ShotTable.Row("SIM-vision",119,121,1000,900)};
        return p;
    }

    private static TagPose tag(int id, double right, double roll) {
        return new TagPose(true,id,25,right,120,28,roll,0,0);
    }

    private static VisionSample hiveFrame(CellSelector cells, int now, Alliance side, Fault fault, double right) {
        int at = now / 40 * 40;
        if (at == 0) return VisionSample.none();
        if (fault == Fault.FROZEN) at = 600;
        int seq = at/40 - (fault == Fault.REPLAY ? 1 : 0);
        boolean red = side == Alliance.RED;
        TagPose up = tag(red ? 34 : 38, right, fault == Fault.ROLL ? 89 : -19.7);
        TagPose down = tag(red ? 30 : 42, 0, fault == Fault.AMBIGUOUS ? 0 : 159.3);
        TagPose foe = tag(red ? 42 : 30, 0, 0);
        List<TagPose> poses = fault == Fault.LOST ? Collections.emptyList()
                : fault == Fault.WRONG_SIDE ? Arrays.asList(down,foe) : Arrays.asList(down,foe,up);
        return cells.observe(now,1,seq,at,fault == Fault.YAW ? 25 : 0,poses);
    }

    private static void score(Alliance side, Fault fault) {
        Profile p = setup(side);
        Rig rig = new Rig(p,Mode.TELEOP,Plan.HOLD);
        CellSelector cells = new CellSelector(p.camera,side.name());
        int stroke = -1;
        for (int t=0; t<=1800; t+=20) {
            Inputs i = input(t);
            i.driver.up = t==360;
            i.sensors.atGate = stroke<0;
            if (t>=420) {
                i.driver.y = true;
                i.sensors.leftTicks=t;
                i.sensors.rightTicks=(int)Math.round(t*.9);
                i.sensors.leftTps=1000;
                i.sensors.rightTps=900;
            }
            if (stroke>=0 && t-stroke<=80) {
                i.sensors.home=false;
                i.sensors.exit=true;
            }
            i.driver.x = t>=760;
            boolean badFrame = fault==Fault.FROZEN ? t>=640 && t<800 : t>=760 && t<800;
            i.vision = hiveFrame(cells,t,side,badFrame?fault:Fault.NONE,.5);
            Command cmd = rig.step(t,i);
            if (t==740) ok(cmd.mech.ready && rig.opens==0,"precondition READY "+fault);
            if (cmd.mech.feeding && stroke<0) stroke=t;
            if (cmd.afterFeed) cells.invalidate();
            if (t>=760 && fault!=Fault.NONE) ok(rig.opens==0,"queued or invalid shot "+fault);
        }
        int expected = fault==Fault.NONE ? 1 : 0;
        ok(rig.opens==expected && rig.control.lastStatus().released==expected,"one confirmed exit "+fault);
    }

    private static BallObservation project(CameraConfig c, double forward) {
        double y = c.cy + c.fy * (c.heightCm - 3.55) / forward;
        return new BallObservation(Kind.POLLEN,c.cx,y,c.fx*3.55/forward,.95,false);
    }

    private static void pickup(Fault fault, boolean before) {
        Profile p = setup(Alliance.RED);
        Rig rig = new Rig(p,Mode.TELEOP,Plan.HOLD);
        BallChaseController chase = new BallChaseController(p.camera);
        BallObservation yellow = project(p.camera,52);
        int loss = before ? 520 : 640;
        for(int t=0;t<=1000;t+=20) {
            Inputs i=input(t);
            i.driver.down=t==340;
            i.driver.right=t>=400;
            i.driver.rb=t>=560;
            if(t>=400) {
                int at=t/40*40;
                List<BallObservation> frame=Collections.singletonList(yellow);
                if (at==loss) {
                    if (fault==Fault.LOST) frame=Collections.emptyList();
                    else frame=Arrays.asList(yellow,BallObservation.hazard(
                            fault==Fault.RED ? Kind.RED_NECTAR : Kind.BLUE_NECTAR));
                }
                i.vision=chase.observe(t,2,(at-400)/40+1,at,frame);
            }
            Command cmd=rig.step(t,i);
            if (!before && t==600) ok(cmd.mech.intake>0,"precondition intake");
            if (t>=loss) ok(cmd.mech.intake==0 && rig.off(),"mixed or absent ball "+fault);
            ok(cmd.mech.collected==0 && rig.opens==0,"no sensor transition");
        }
    }

    private static void assist() {
        Profile p = setup(Alliance.RED);
        Rig rig = new Rig(p,Mode.TELEOP,Plan.HOLD);
        CellSelector cells = new CellSelector(p.camera,"RED");
        for (int t=0;t<=440;t+=20) {
            Inputs i=input(t);
            i.vision=hiveFrame(cells,t,p.alliance,t>=400?Fault.LOST:Fault.NONE,-20);
            i.driver.a=t>=160 && t!=320;
            if(t==240)i.driver.turn=-.5;
            if(t==440)i.driver.forward=.6;
            Command cmd=rig.step(t,i);
            if(t==200 || t==380) ok(cmd.tracking && cmd.wheels[0]<0 && cmd.wheels[1]>0,"turn left");
            if(t==240) ok(!cmd.tracking && cmd.wheels[0]>0,"manual supersedes assist");
            if(t==300 || t==400) ok(!cmd.tracking && rig.off(),"no residual turn");
            if(t==440) ok(!cmd.tracking && cmd.wheels[0]>0 && cmd.wheels[1]>0,"manual still available");
            ok(rig.opens==0,"assist is not a trigger");
        }
    }

    public static void main(String[] args) {
        int runs=0;
        for (Alliance side : new Alliance[]{Alliance.RED,Alliance.BLUE}) {
            for (Fault f : new Fault[]{Fault.NONE,Fault.LOST,Fault.AMBIGUOUS,Fault.ROLL,Fault.FROZEN,
                    Fault.REPLAY,Fault.WRONG_SIDE,Fault.YAW}) {
                score(side,f);
                runs++;
            }
        }
        for (Fault f : new Fault[]{Fault.LOST,Fault.RED,Fault.BLUE}) {
            pickup(f,true);
            pickup(f,false);
            runs+=2;
        }
        assist();
        System.out.println("VisionFlowTest PASS scenarios="+(runs+1)+" checks="+checks);
    }
}

package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.navigation.BoundedPid;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.navigation.WheelAgreement;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Motion;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Point;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Course;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Frame;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Limits;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Stage;
import tests.sim.Journal.Event;
import tests.sim.Robot.State;
import tests.sim.Scenario.Fault;
import static tests.sim.Arena.*;

/** No access to actuators. Integrates the production planner with a synthetic wheel/IMU model. */
final class AutoPilot {
    static final Limits LIMITS=new Limits(8600,1900,700,2400,2700,150,8,.21);
    private final Field field;
    private final Robot bot;
    private final VirtualCamera camera;
    private final Scenario s;
    final Course course;
    final AutonomousManager planner;
    final PoseEstimator estimate;
    private final WheelAgreement agreement=new WheelAgreement(Robot.TRACK,77,150,.031,.15,150);
    private final WaypointFollower follower;
    private final Random sensor;
    private final Point view;
    private final double wheelBias,turnBias,imuBias;
    private final double scale;
    private final Frame sample=new Frame();
    private int ack,ackAt=-1;
    private boolean veto;
    private Point gate,interior;
    double maxError,endError,errorSquares;
    int measurements,endedAt=-1,attempts;
    AutoPilot(Field field,VirtualCamera camera) {
        this.field=field; this.camera=camera; s=field.s; bot=field.robots[s.main];
        course=s.course();
        planner=new AutonomousManager(s.profile,course,LIMITS);
        estimate=new PoseEstimator(new PoseEstimator.Model(Robot.TRACK,150,.48,150,-1));
        sensor=s.stream(51);
        wheelBias=.981+.039*sensor.nextDouble(); turnBias=(sensor.nextDouble()-.5)*.018;
        scale=s.fault==Fault.SCALE ? 1.7+1.1*s.stream(63).nextDouble():1;
        imuBias=(sensor.nextDouble()-.5)*.05;
        double yaw=imu(0);
        estimate.reset(0,pose(s.side,ROBOT_R,200,0),yaw);
        agreement.reset(0,yaw);
        if (s.variant==Scenario.Variant.DRIVE_ONLY) estimate.invalidate("NO_ENCODERS");
        follower=new WaypointFollower(new BoundedPid(3,0,.04,0,bot.speed,.05),
            new BoundedPid(5,0,.08,0,3,.06),128);
        view=point(s.side,HIVE_X,MID,3);
    }
    private double imu(int t) {
        if (s.fault(Fault.IMU,t)) return Double.NaN;
        return Pose2.wrap(bot.pose.heading+imuBias+.00000035*t+sensor.nextGaussian()*.0023);
    }
    void measured(int t) {
        if (planner.terminal() || !estimate.valid()) return;
        if (s.fault(Fault.ENCODER,t)) { estimate.invalidate("ENCODER"); return; }
        double left=bot.left*(wheelBias-turnBias)*scale+sensor.nextGaussian()*.008;
        double right=bot.right*(wheelBias+turnBias)*scale+sensor.nextGaussian()*.008;
        double yaw=imu(t);
        agreement.accept(t,left,right,yaw);
        if (agreement.failed()) { estimate.invalidate(agreement.result().name()); return; }
        estimate.predict(t,left,right,yaw);
        if (!estimate.valid()) return;
        endError=estimate.pose().to(bot.pose.x,bot.pose.y);
        maxError=Math.max(maxError,endError);
        errorSquares+=endError*endError; measurements++;
    }
    private void observe(int t) {
        sample.pose=estimate.pose(); sample.poseAt=estimate.timestamp();
        sample.sigmaCm=estimate.sigmaCm(); sample.sigmaYaw=estimate.sigmaYawRad();
        sample.encoders=!s.fault(Fault.ENCODER,t) && s.variant!=Scenario.Variant.DRIVE_ONLY;
        sample.odometryFault=agreement.failed();
        sample.imu=estimate.status()==PoseEstimator.Status.FUSED;
        sample.clear=!bot.blocked && !s.fault(Fault.BLOCKED,t);
        sample.cancel=s.fault(Fault.CANCEL,t);
        sample.stationary=bot.stationary();
        sample.atTarget=sample.pose!=null && Math.abs(sample.pose.bearing(view.x,view.y))<=.10;
        sample.tagStable=camera.stable();
        sample.tagAt=camera.at();
        sample.tag=camera.cluster==null ? -1 : camera.cluster.first;
        sample.confidence=camera.cluster==null ? 0 : camera.cluster.confidence;
        sample.pollen=bot.load.exact()?bot.pollen:-1;
        sample.veto=false;
        if (ackAt>=0 && ackAt<=t) {
            ackAt=-1;
            if (s.fault(Fault.ACK,t)) {
                bot.load.unknown("ACK_LOST");
                field.log.record(t,Event.LOST_ACK,bot.id,planner.offers());
            } else {
                ack=planner.offers();
                sample.veto=veto;
                field.log.record(t,veto?Event.VETO:Event.ACK,bot.id,ack);
            }
        }
        sample.ack=ack;
    }
    private void offer(int t) {
        Hive h=field.hives[bot.side];
        field.log.record(t,Event.OFFER,bot.id,planner.offers());
        check(ackAt<0 && camera.stable() && !bot.blocked && bot.stationary(),"duplicate virtual action");
        // A safety veto based on ground truth in the simulator. This is not an extra sensor on the robot.
        veto=h.moving() || sample.tag!=h.group();
        if (veto) { ackAt=t+MS; return; }
        field.transfer(bot,t,true);
        attempts++;
        ackAt=t+1000;
    }
    void decide(int t) {
        Stage prior=planner.stage();
        if (planner.terminal()) { check(bot.quiet(),"resumed AUTO"); return; }
        observe(t);
        int index=planner.index();
        Stage current=planner.step(t,sample);
        if (prior!=current || index!=planner.index()) {
            field.log.record(t,Event.AUTO,bot.id,current.ordinal());
            if (current==Stage.PARK && planner.detour()!=null)
                field.log.record(t,Event.DETOUR,bot.id,planner.detour().ordinal());
            if (current==Stage.ROUTE) field.log.record(t,Event.GOAL,bot.id,planner.index());
        }
        if (planner.terminal()) {
            endedAt=t;
            boolean done=current==Stage.DONE;
            bot.stop(done?State.PARKED:State.STOP);
            field.log.record(t,done?Event.AUTO_DONE:Event.AUTO_STOP,bot.id,planner.reason().ordinal());
            return;
        }
        Motion m;
        if (current==Stage.OBSERVE) {
            bot.state=State.OBSERVE;
            m=follower.track(sample.pose,view,DT,true,.08);
        } else if (current==Stage.WAIT_ACK) {
            bot.state=State.WAIT; m=Motion.ZERO;
            if (planner.offered()) offer(t);
        } else {
            bot.state=current==Stage.PARK?State.PARK:State.ROUTE;
            // Stop inside, rather than on the exact observation boundary. Keep the outer veto unchanged.
            if (gate!=planner.goal()) {
                gate=planner.goal();
                interior=new Point(gate.x,gate.y,Math.max(1,gate.radius-1));
            }
            m=follower.track(sample.pose,interior,DT,false,.09);
        }
        bot.command(m.cmSec,m.radSec);
    }
}

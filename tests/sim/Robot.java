package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.intake.Inventory;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Intent;
import tests.sim.Scenario.Variant;
import static tests.sim.Arena.*;

/** A differential disk and a separate observer of its cargo. Only the disk knows ground truth. */
final class Robot {
    enum State { READY, ROUTE, OBSERVE, WAIT, PARK, PARKED, STOP, TRANSITION, SEEK, ALIGN, COLLECT, PLAY, REVIEW, END }
    final int id,side,slot;
    final boolean main;
    final double speed,skill,grip,bias;
    final Piece[] cargo=new Piece[BioBuzz.CAPACITY];
    Inventory load;
    int size,pollen,picks,tries,attempts,hits,flowers,yieldTicks;
    boolean movedAuto,movedTele,blocked,parkAuto,parkTele,leave;
    Pose2 pose;
    State state=State.READY;
    Intent intent=Intent.WAIT;
    double cmdV,cmdW,v,w,left,right,travel;
    static final double TRACK=29;

    Robot(Scenario s,int id) {
        this.id=id; side=id/2; slot=id%2; main=id==s.main;
        Random r=s.stream(10+id);
        pose=slot==0 ? pose(side,ROBOT_R,196+8*r.nextDouble(),(r.nextDouble()-.5)*.08) :
            pose(side,80+25*r.nextDouble(),ROBOT_R,Math.PI/2+(r.nextDouble()-.5)*.08);
        check(safeStart(id,pose),"unsafe spawn");
        skill=main?.68+.26*r.nextDouble():.4+.57*r.nextDouble();
        speed=(main?54+17*r.nextDouble():42+39*r.nextDouble())
            *(id==s.main+1 && s.variant==Variant.SLOW_PARTNER?.55:1);
        grip=(.963+.037*r.nextDouble())*(s.variant==Variant.SLICK?.88:1);
        bias=(r.nextDouble()-.5)*.028;
    }

    void stow(Piece b) {
        check(size<cargo.length && (b.type==Element.POLLEN || b.type.owner()==team(side)),"control");
        b.set(Piece.Place.CARGO,id,pose.x,pose.y,11);
        b.layer=size;
        cargo[size++]=b;
        if (b.type==Element.POLLEN) pollen++;
    }
    void reconcile() { load=new Inventory(BioBuzz.CAPACITY,size,0); }
    Piece depart(boolean nectar) {
        check(load.exact() && load.low()==size,"observer");
        for (int i=0;i<size;i++) if (cargo[i].type.nectar()==nectar) {
            load.beginRelease();
            Piece b=cargo[i];
            if (!nectar) pollen--;
            cargo[i]=cargo[--size]; cargo[size]=null;
            if (i<size) cargo[i].layer=i;
            load.exited(); attempts++;
            return b;
        }
        throw new IllegalStateException("empty exit");
    }
    boolean stationary() { return Math.abs(v)<1 && Math.abs(w)<.05; }
    boolean parked() { return lz(side,pose.x,pose.y,ROBOT_R); }
    boolean quiet() { return cmdV==0 && cmdW==0 && v==0 && w==0; }
    void stop(State why) {
        cmdV=cmdW=v=w=left=right=0;
        intent=Intent.WAIT; state=why;
    }
    void command(double linear,double angular) {
        check(Double.isFinite(linear+angular),"nonfinite motion");
        cmdV=clamp(linear,0,speed); cmdW=clamp(angular,-3.15,3.15);
    }
    double localX() { return flip(side,pose.x); }
    double localY() { return flip(side,pose.y); }
    private boolean valid(Robot[] robots,Pose2 next) {
        // Short swept segment, checked against the teammate and opponents at current positions.
        if (!safeCenter(next.x,next.y) || !safeCenter((next.x+pose.x)*.5,(next.y+pose.y)*.5)
                || flip(side,next.x)>MID-ROBOT_R) return false;
        for (Robot other:robots) if (other!=this) {
            if (Math.abs(other.pose.x-next.x)>2*ROBOT_R+10 || Math.abs(other.pose.y-next.y)>2*ROBOT_R+10) continue;
            if (segmentSq(other.pose.x,other.pose.y,pose.x,pose.y,next.x,next.y)<sq(2*ROBOT_R+.25)) return false;
        }
        return true;
    }
    /** Step under bounded linear and angular acceleration. */
    void move(Robot[] robots,boolean auto,boolean jam,boolean skid) {
        blocked=false;
        if (jam) { v=w=left=right=0; return; }
        v+=clamp(cmdV-v,-22,16);
        w+=clamp(cmdW-w,-1.4,1.4);
        if (quiet()) { left=right=0; return; }
        double ds=v*DT,turn=w*DT;
        left=ds-turn*TRACK*.5; right=ds+turn*TRACK*.5;
        double travelCm=ds*grip*(skid?.39:1);
        double yaw=turn*(.55+grip*.45)+ds*bias/TRACK+(skid?ds*.07/TRACK:0);
        Pose2 proposed=pose.advance(travelCm,yaw);
        if (travelCm>0 && !valid(robots,proposed)) {
            pose=new Pose2(pose.x,pose.y,pose.heading+yaw);
            blocked=true; yieldTicks++; v=0;
            left=-turn*TRACK*.5; right=turn*TRACK*.5;
            return;
        }
        pose=proposed;
        if (travelCm>0) {
            if (auto) movedAuto=true;
            else movedTele=true;
            travel+=travelCm;
        }
    }
}

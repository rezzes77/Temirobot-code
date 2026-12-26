package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Intent;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Situation;
import tests.sim.Journal.Event;
import tests.sim.Robot.State;
import tests.sim.Scenario.Fault;
import static tests.sim.Arena.*;

/** Three support scripts in AUTO. In TELEOP four independent synthetic driver pairs.
 * They may see the field from outside, assess cargo and cooperate within their own alliance. */
final class Pilot {
    private static final double[] DX=new double[16],DY=new double[16];
    static {
        for (int i=0;i<16;i++) { DX[i]=Math.cos(i*Math.PI/8); DY[i]=Math.sin(i*Math.PI/8); }
    }
    private final Field field;
    private final Robot bot,ally;
    private final Hive hive;
    private final Scenario s;
    private final LanePlanner nav;
    private final Situation scene=new Situation();
    private final Random decisions;
    private final double postX,postY,parkX,parkY;
    private final int autoFrom,autoLeave,preloads;
    private boolean stopped,forced,hold;
    private int ready,work,assigned,attempts,releaseTime,reviews;
    private double goalX,goalY;
    private Piece target;
    private Flower flower;
    private final Option yellow=new Option(),nectar=new Option(),cup=new Option();

    private static final class Option {
        int id=-1; double x,y,d;
        void reset() { id=-1; d=Double.POSITIVE_INFINITY; }
    }
    Pilot(Field f,int id) {
        field=f; bot=f.robots[id]; s=f.s;
        ally=f.robots[id^1]; hive=f.hives[bot.side]; nav=new LanePlanner(f,bot);
        Random r=s.stream(70+id);
        decisions=s.stream(100+id);
        postX=79+14*r.nextDouble();
        postY=(bot.slot==0?199:102)+12*r.nextDouble();
        parkX=30+3*r.nextDouble(); parkY=LZ_CENTER+(bot.slot==0?24:-24)+(r.nextDouble()-.5)*3;
        autoFrom=500+MS*r.nextInt(15);
        autoLeave=(bot.slot==0?10800:18100)+MS*r.nextInt(21);
        preloads=r.nextDouble()<.15?0:1+r.nextInt(4);
        hold=r.nextDouble()<.065;
        scene.kind=s.kind; scene.side=team(bot.side);
    }

    private void halt(int t,boolean cancel) {
        stopped=true; target=null; flower=null;
        bot.stop(cancel?State.STOP:State.PARKED);
        field.log.record(t,cancel?Event.STOP:Event.IDLE,bot.id,0);
    }
    private void park(int t) {
        bot.state=State.PARK; bot.intent=Intent.PARK;
        if (nav.drive(t,parkX,parkY,3.5)) halt(t,false);
    }
    void support(int t) {
        if (stopped) { check(bot.quiet(),"support resumed"); return; }
        if (hold || t>=MatchTimer.AUTO_MS-700) { halt(t,true); return; }
        if (t<autoFrom || t<ready) { bot.command(0,0); return; }
        if (t>=autoLeave || attempts>=preloads || bot.pollen==0) {
            if (bot.slot==1 && t<14500) { bot.state=State.WAIT; bot.command(0,0); return; }
            park(t); return;
        }
        bot.state=State.ROUTE;
        if (!nav.drive(t,postX,postY,4)) return;
        bot.state=State.ALIGN;
        if (hive.moving() || !nav.face(hive.x(),hive.y())) return;
        bot.state=State.PLAY;
        field.transfer(bot,t,false);
        attempts++; ready=t+1600+MS*decisions.nextInt(10);
    }
    void startDriver(int t) {
        target=null; flower=null; work=0;
        stopped=forced=false;
        nav.reset(); bot.stop(State.READY);
        // This is the modeled operator counting the cargo explicitly between modes.
        bot.reconcile();
        field.log.record(t,Event.CONFIRM_LOAD,bot.id,bot.size);
        ready=t+500+MS*decisions.nextInt(8);
    }
    private void consider(Option o,int id,double bx,double by,double stand,double penalty) {
        double lx=bot.localX(),ly=bot.localY();
        if (Math.hypot(bx-lx,by-ly)-stand+penalty>o.d) return;
        double ax=ally.localX(),ay=ally.localY();
        for (int j=0;j<16;j++) {
            double x=bx+stand*DX[j],y=by+stand*DY[j];
            if (!LanePlanner.inside(x,y) || sq(x-ax)+sq(y-ay)<sq(2*ROBOT_R+2)) continue;
            double d=Math.hypot(x-lx,y-ly)+penalty;
            if (d<o.d) { o.id=id; o.d=d; o.x=x; o.y=y; }
        }
    }
    private void options(Pilot partner,int t) {
        yellow.reset(); nectar.reset(); cup.reset();
        if (bot.load.hasRoom()) for (Piece b:field.balls) {
            if (b==partner.target || !field.available(bot,b,t)) continue;
            double x=flip(bot.side,b.x),y=flip(bot.side,b.y);
            if (x>MID || x>131 && y>128 && y<237) continue;
            double lane=bot.slot==0?(y<150?78:0):(y>214?78:0);
            boolean fromFlower=b.place==Piece.Place.FLOWER;
            if (fromFlower && partner.flower==field.flowers[b.owner]) continue;
            if (b.type==Element.POLLEN) consider(yellow,b.id,x,y,fromFlower?28:24,lane+(fromFlower?16:0));
            else consider(nectar,b.id,x,y,24,lane*.35);
        }
        for (int i=0;i<2;i++) {
            Flower f=field.flowers[2*bot.side+i];
            if (!f.room() || partner.flower==f || (partner.target!=null && partner.target.place==Piece.Place.FLOWER
                    && partner.target.owner==f.index)) continue;
            double bonus=(bot.slot==i?0:42)+(f.size==0?60:0);
            // Prefer a first claim to adding another ball to a flower we already own.
            for (int j=f.size-1;j>=0;j--) if (f.pieces[j].type.nectar() && f.scores(f.pieces[j])) {
                bonus+=42; break;
            }
            consider(cup,f.index,flip(bot.side,FX[f.index]),flip(bot.side,FY[f.index]),28,bonus);
        }
    }
    private void assignment(int t,Intent next,double x,double y) {
        bot.intent=next; assigned=t; work=0; goalX=x; goalY=y;
        nav.reset();
        field.log.record(t,Event.TARGET,bot.id,next.ordinal());
    }
    private void pick(int t,Intent kind,Option chosen) {
        check(chosen.id>=0,"bad candidate");
        target=field.balls[chosen.id]; assignment(t,kind,chosen.x,chosen.y);
    }
    private void choose(int t,Pilot partner) {
        target=null; flower=null;
        options(partner,t);
        Score us=field.score(bot.side);
        scene.knownLoad=bot.load.exact(); scene.controlled=bot.size; scene.pollen=bot.pollen;
        scene.ownNectar=bot.size-bot.pollen;
        scene.lead=us.total-field.score(1-bot.side).total;
        scene.freeLane=true; scene.parked=false;
        scene.mobility=us.mobility+(ally.parked() && ally.movedTele?BioBuzz.PARK:0);
        scene.tips=us.tips;
        scene.canPark=true;
        scene.parkEstimateMs=parkBudget();
        scene.cycleEstimateMs=4200+(int)(1900*(1-bot.skill));
        scene.hiveView=!hive.moving();
        scene.canFillFlower=cup.id>=0 && !(bot.side==s.side && s.variant==Scenario.Variant.HIVE_ONLY);
        scene.canFindPollen=yellow.id>=0;
        scene.canGetOwnNectar=nectar.id>=0;
        scene.partnerAtHive=ally.intent==Intent.HIVE;
        Intent choice=StrategyEngine.choose(t,scene);
        switch (choice) {
            case PARK: assignment(t,choice,parkX,parkY); break;
            case GET_POLLEN: pick(t,choice,yellow); break;
            case GET_NECTAR: pick(t,choice,nectar); break;
            case FLOWER:
                flower=field.flowers[cup.id];
                assignment(t,choice,cup.x,cup.y); break;
            case HIVE: assignment(t,choice,postX,postY); break;
            default:
                bot.stop(State.WAIT); ready=t+500;
        }
    }
    private int parkBudget() {
        return 4200+(int)(1350*Math.hypot(bot.localX()-parkX,bot.localY()-parkY)/bot.speed);
    }
    private void release(int t) {
        target=null; flower=null; work=0;
        bot.stop(State.WAIT);
        ready=t+300+100*decisions.nextInt(5);
    }
    private void fetch(int t) {
        if (!field.available(bot,target,t) || bot.pose.to(target.x,target.y)>34) { release(t); return; }
        bot.state=State.ALIGN;
        if (!nav.face(target.x,target.y)) return;
        bot.state=State.COLLECT;
        if (++work<4) return;
        boolean failed=s.main==bot.id && s.fault(Fault.ENTRY,t);
        boolean seen=field.collect(bot,target,t,failed);
        release(t);
        if (!seen) {
            reviews++; bot.state=State.REVIEW; releaseTime=t+2600;
            if (failed) { forced=true; halt(t,true); }
        }
    }
    private void deliver(int t) {
        bot.state=State.ALIGN;
        if (bot.intent==Intent.FLOWER) {
            if (!flower.room() || !MatchTimer.lastMinute(t)) { release(t); return; }
            if (!nav.face(FX[flower.index],FY[flower.index])) return;
            bot.state=State.PLAY;
            if (++work<9) return;
            field.flower(bot,flower,t);
        } else {
            if (hive.moving()) { bot.state=State.WAIT; work=0; return; }
            if (!nav.face(hive.x(),hive.y())) return;
            bot.state=State.PLAY;
            if (++work<9) return;
            // The simulated driver can rely on field visibility if the optional display is lost.
            field.transfer(bot,t,false);
        }
        release(t);
    }
    void driver(int t,Pilot partner) {
        if (stopped) { check(bot.quiet(),"driver resumed"); return; }
        if (bot.main && s.fault(Fault.DRIVER,t)) {
            forced=true;
            field.log.record(t,Event.DRIVER_STOP,bot.id,0);
            halt(t,true); return;
        }
        if (t>=MatchTimer.END_MS-600) { halt(t,true); return; }
        if (!bot.load.exact()) {
            check(bot.state==State.REVIEW && bot.quiet(),"unverified driver action");
            if (t<releaseTime) return;
            bot.reconcile();
            field.log.record(t,Event.CONFIRM_LOAD,bot.id,bot.size);
            release(t); return;
        }
        if (t<ready) return;
        // Training baseline: no verified AUTO sensors and no game actuators.
        // The only modeled TELEOP action here is an intentional parking drill by the driver.
        if (bot.main && s.variant==Scenario.Variant.DRIVE_ONLY) {
            park(t); return;
        }
        if (bot.intent==Intent.WAIT) choose(t,partner);
        else if (bot.intent!=Intent.PARK && MatchTimer.remaining(t)<=parkBudget()+1500) {
            target=null; flower=null;
            assignment(t,Intent.PARK,parkX,parkY);
        }
        if (bot.intent==Intent.WAIT) return;
        if (bot.intent==Intent.PARK) { park(t); return; }
        if (t-assigned>=11000 || (target!=null && !field.available(bot,target,t))) { release(t); return; }
        bot.state=State.SEEK;
        if (!nav.drive(t,goalX,goalY,3.8)) return;
        if (target!=null) fetch(t);
        else deliver(t);
    }
    int reviews() { return reviews; }
    boolean forced() { return forced; }
    boolean stopped() { return stopped; }
}

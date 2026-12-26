package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Scoreboard;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import static tests.sim.Arena.*;
import static tests.sim.Piece.Place;

/** Unit-level mechanics and independent boundaries, before any robot policies. */
public final class FieldTest {
    private static int passed;
    private static void ok(boolean b,String which) {
        if (!b) throw new AssertionError(which+" #"+passed);
        passed++;
    }
    private static void rejects(Runnable r) {
        try { r.run(); throw new AssertionError("expected block"); }
        catch (IllegalStateException expected) { passed++; }
    }
    static Scenario regular(int seed) {
        return new Scenario(seed,seed%2,Profile.BALANCED,Kind.QUALIFICATION,Scenario.Fault.NONE,Scenario.Variant.BASE);
    }

    private static void geometry() {
        for (int side=0;side<2;side++) {
            double x=flip(side,LZ_DEPTH+ROBOT_R-.00001),y=flip(side,LZ_CENTER);
            ok(lz(side,x,y,ROBOT_R) && !lz(1-side,x,y,ROBOT_R),"overlap own zone");
            ok(!lz(side,flip(side,LZ_DEPTH+ROBOT_R+.00001),y,ROBOT_R),"edge outside");
            ok(!lz(side,x,flip(side,LZ_CENTER+LZ_HALF+1),ROBOT_R),"rounded corner");
            ok(garden(side,flip(side,3.55),flip(side,8.649),3.55),"garden includes partial");
            ok(!garden(side,flip(side,3.55),flip(side,8.651),3.55),"garden outer edge");
            ok(!safeCenter(hiveX(side),hiveY(side,0)),"frame blocked");
            ok(!safeStart(side*2,pose(side,ROBOT_R,LZ_CENTER,0)),"illegal staging");
            ok(wall(pose(side,ROBOT_R,225,0)) && !wall(pose(side,ROBOT_R+.01,225,0)),"LEAVE");
            ok(cluster(side,0)==(side==0?34:42) && cluster(side,1)==(side==0?30:38),"cell order");
        }
        for (int i=0;i<4;i++) ok(!safeCenter(FX[i],FY[i]),"flower obstacle");
        ok(segmentSq(0,0,-3,0,3,0)==0 && segmentSq(2,0,-1,3,1,3)==10,"swept disk");
        ok(segmentSq(4,4,1,0,1,0)==25,"stationary");
    }

    private static void stacks() {
        Flower f=new Flower(1);
        f.add(new Piece(40)); f.add(new Piece(1)); f.add(new Piece(2));
        ok(f.scoring().length==2 && f.scoring()[0]==Element.POLLEN,"lowest entirely below");
        ok(f.bottom()==null,"no bottom nectar pull");
        Flower blocked=f;
        rejects(()->blocked.remove(45000));
        f=new Flower(2);
        for (int j=0;j<4;j++) f.add(new Piece(j));
        ok(f.scoring().length==3 && f.bottom().id==0,"initial scoring slice");
        f.add(new Piece(40)); f.add(new Piece(48));
        Scoreboard board=new Scoreboard();
        board.flower(2,f.scoring());
        ok(board.score(team(0)).bottom==5 && board.score(team(1)).owned==10,"opposing tops");
        ok(f.remove(42000).id==0 && f.scoring().length==4 && f.bottom().id==1,"restack");
        while (f.room()) f.add(new Piece(11));
        ok(f.height>=Flower.TOP && f.scores(f.pieces[f.size-1]),"last partial");
        Flower full=f;
        rejects(()->full.add(new Piece(13)));
    }

    private static void fields() {
        for (int seed=1;seed<=500;seed++) {
            Field field=new Field(regular(seed),Journal.QUIET);
            for (int i=0;i<2;i++) {
                ok(field.score(i).garden==4 && field.score(i).cell==6 && field.score(i).owned==0,"initial projection");
                ok(field.score(i).auto==0 && field.score(i).tips==0,"initial score");
                field.human(97000);
                ok(field.hives[i].fromReserve==0,"no unlocked reserve");
            }
            for (int t=98000;t<=112000;t+=100) field.human(t);
            field.audit();
            for (int i=0;i<2;i++) {
                ok(field.hives[i].fromReserve==5,"reserve unlocked");
                for (int j=0;j<5;j++) {
                    Piece b=field.balls[43+8*i+j];
                    ok(b.place==Place.FLOOR && lz(i,b.x,b.y,0),"first tile");
                }
            }
            for (Robot bot:field.robots) ok(!field.available(bot,field.balls[32],40000),"fifth");
        }
        Field f=new Field(regular(17),Journal.QUIET);
        rejects(()->f.transfer(f.robots[0],30000,true));
        rejects(()->f.transfer(f.robots[1],37999,true));
        rejects(()->f.transfer(f.robots[2],158000,true));
        f.robots[0].cargo[0]=f.robots[0].cargo[1];
        rejects(f::audit);
    }
    private static void tips() {
        for (int n=1;n<=500;n++) {
            Scenario s=regular(n);
            Hive h=new Hive(s.side,s);
            Scoreboard board=new Scoreboard();
            int t=n%2==0?29800:157800;
            int tag=h.group(),k=0;
            while (!h.moving()) h.load(t,new Piece(k++),Journal.QUIET);
            ok(h.swappedAt>t && h.contactAt>h.swappedAt,"reversal");
            ok(!h.evolve(h.swappedAt,board,Journal.QUIET) && board.score(team(s.side)).tips==0,"no partial TIP");
            int at=h.contactAt;
            ok(h.evolve(at,board,Journal.QUIET) && h.group()!=tag && h.count==0 && !h.moving(),"complete TIP");
            ok(!h.evolve(at+100,board,Journal.QUIET) && h.tips==1,"one TIP");
            Scoreboard.Score score=board.score(team(s.side));
            ok(score.tips==1 && (at<38000 ? score.autoTips==1 : score.teleTips==1),"transition vs settling");
        }
    }
    private static void movement() {
        Random r=new Random(99191);
        for (int n=0;n<2000;n++) {
            Piece b=new Piece(n%TOTAL);
            b.fall(0,SIZE*r.nextDouble(),SIZE*r.nextDouble(),80+80*r.nextDouble(),400*r.nextDouble()-200,400*r.nextDouble()-200);
            for (int j=0;j<100 && b.moving();j++) {
                b.settle(46+r.nextDouble()*50);
                ok(b.z>=b.r && b.x>=b.r && b.x<=SIZE-b.r && b.y>=b.r && b.y<=SIZE-b.r,"bounded fall");
            }
            ok(!b.moving() && b.place==Place.FLOOR && b.z==b.r,"settled");
        }
        Piece a=new Piece(1),b=new Piece(4);
        a.fall(0,30,50,a.r,40,0); b.loose(38,50);
        a.settle(50); a.repulse(b);
        ok(b.moving() && b.x-a.x>=a.r+b.r,"contact impulse");
        Field field=new Field(regular(93),Journal.QUIET);
        Robot head=field.robots[0]; head.pose=pose(0,50,260,Math.PI/2);
        Robot ally=field.robots[1]; ally.pose=pose(0,50,298,0);
        head.command(60,0); head.move(field.robots,true,false,false); head.move(field.robots,true,false,false);
        ok(head.blocked && head.pose.to(ally.pose.x,ally.pose.y)>=2*ROBOT_R,"yield");
    }
    private static void status() {
        int missing=0;
        for (int seed=1;seed<=100;seed++) {
            Field f=new Field(regular(seed),Journal.QUIET);
            Robot bot=f.robots[0];
            f.transfer(bot,1200,true);
            for (int t=1300;t<9900;t+=100) { f.evolve(t); f.audit(); }
            ok(!f.unsettled(),"drop settled");
            bot.pose=pose(0,31,LZ_CENTER+24,Math.PI);
            bot.movedAuto=true;
            f.assess(MatchTimer.AUTO_MS);
            Piece b=f.flowers[1].bottom();
            bot.pose=pose(0,34,2*TILE,Math.PI);
            ok(f.available(bot,b,38000),"pickup eligible");
            ok(!f.collect(bot,b,38000,true) && !bot.load.exact() && bot.load.high()==BioBuzz.CAPACITY,"missing pulse");
            if (bot.size==4) missing++;
            ok(!f.available(bot,f.flowers[1].bottom(),38500),"unknown blocks pickup");
            rejects(()->f.transfer(bot,39000,true));
            bot.reconcile();
            bot.pose=pose(0,31,LZ_CENTER+24,Math.PI);
            f.assess(MatchTimer.END_MS);
            f.finalizeScores();
            ok(f.score(0).autoPark==5 && f.score(0).leave==3 && f.score(0).telePark==5,"stationary after movement");
        }
        ok(missing>50 && missing<100,"covers both contact outcomes");
    }
    public static void main(String[] args) {
        geometry(); stacks(); fields(); tips(); movement(); status();
        System.out.println("FieldTest PASS checks="+passed+" fields=600 reversals=500 falls=2000 seed=99191");
    }
}

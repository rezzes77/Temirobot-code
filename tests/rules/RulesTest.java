package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.rules.Inspection;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.PinCount;
import org.firstinspires.ftc.teamcode.rules.Ranking;
import org.firstinspires.ftc.teamcode.rules.Scoreboard;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import static org.firstinspires.ftc.teamcode.config.Profile.Alliance.*;
import static org.firstinspires.ftc.teamcode.rules.BioBuzz.Element.*;

public final class RulesTest {
    private static int checks;
    private static void ok(boolean valid) {
        checks++;
        if (!valid) throw new AssertionError("rules #" + checks);
    }
    private static void reject(Runnable input) {
        try { input.run(); }
        catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError("bad input accepted");
    }

    private static void timing() {
        int a=0, t=0, mute=0, minute=0;
        for (long i=0; i<158000; i++) {
            boolean auto=MatchTimer.allowsMotion(i,true), tele=MatchTimer.allowsMotion(i,false);
            ok(!(auto && tele) && MatchTimer.remaining(i) > 0);
            if (auto) a++;
            else if (tele) t++;
            else mute++;
            if (MatchTimer.lastMinute(i)) minute++;
        }
        ok(a == Controller.AUTO_MS && a == 30000 && t == 120000 && t == Controller.TELEOP_MS);
        ok(mute == 8000 && minute == 60000 && MatchTimer.remaining(158000)==0);
        for (long at : new long[]{-1,30000,37999,158000,Long.MIN_VALUE,Long.MAX_VALUE})
            ok(!MatchTimer.allowsMotion(at,true) && !MatchTimer.allowsMotion(at,false));
        ok(MatchTimer.remaining(29999)==1 && MatchTimer.remaining(38000)==120000);
        ok(!MatchTimer.lastMinute(97999) && MatchTimer.lastMinute(98000));
        ok(!BioBuzz.flowerInteraction(RED_NECTAR,BioBuzz.Move.ENTER_TOP,97999));
        ok(BioBuzz.flowerInteraction(BLUE_NECTAR,BioBuzz.Move.ENTER_TOP,98000));
        ok(BioBuzz.flowerInteraction(POLLEN,BioBuzz.Move.REMOVE_BOTTOM,29999));
        ok(!BioBuzz.flowerInteraction(RED_NECTAR,BioBuzz.Move.REMOVE_BOTTOM,100000));
        ok(!BioBuzz.flowerInteraction(POLLEN,BioBuzz.Move.OTHER,100000));
        ok(!BioBuzz.flowerInteraction(POLLEN,BioBuzz.Move.ENTER_TOP,30000));
    }

    private static void control() {
        ok(BioBuzz.side('C')==RED && BioBuzz.side('D')==BLUE && BioBuzz.side('G')==Alliance.UNKNOWN);
        for (Alliance team : new Alliance[]{RED, BLUE}) {
            Element own=team==RED?RED_NECTAR:BLUE_NECTAR;
            Element other=team==RED?BLUE_NECTAR:RED_NECTAR;
            for (int n=0;n<=4;n++) {
                ok(BioBuzz.start(team,team,n,4-n,true,true,false,false,false,false,true));
                ok(!BioBuzz.start(team,team,n,3-n,true,true,false,false,false,false,true));
                ok(!BioBuzz.start(team,team,n,4-n,true,true,false,true,false,false,true));
                ok(!BioBuzz.start(team,BioBuzz.opposite(team),n,4-n,true,true,false,false,false,false,true));
                ok((BioBuzz.next(team,own,n,false,false,true,team)==BioBuzz.Control.OK) == (n<4));
                ok(BioBuzz.next(team,other,n,false,false,false,team)!=BioBuzz.Control.OK);
                ok(BioBuzz.next(team,POLLEN,n,true,false,true,team)==BioBuzz.Control.UNCERTAIN);
            }
            ok(BioBuzz.next(team,POLLEN,0,false,true,false,team)==BioBuzz.Control.FALLING);
            ok(BioBuzz.next(team,POLLEN,0,false,false,true,BioBuzz.opposite(team))==BioBuzz.Control.AUTO_PRIORITY);
            ok(!BioBuzz.humanEntry(team,own,0,0,false,97999,true,true,true));
            ok(BioBuzz.humanEntry(team,own,1,0,false,20000,true,true,true));
            ok(BioBuzz.humanEntry(team,own,0,0,true,20000,true,true,true));
            ok(!BioBuzz.humanEntry(team,own,2,2,false,97999,true,true,true));
            ok(BioBuzz.humanEntry(team,own,2,2,false,98000,true,true,true));
            ok(!BioBuzz.humanEntry(team,own,7,5,false,98000,true,true,true));
            ok(!BioBuzz.humanEntry(team,other,7,0,true,98000,true,true,true));
            ok(!BioBuzz.humanEntry(team,own,1,0,true,98000,false,true,true));
            ok(!BioBuzz.humanEntry(team,own,1,0,true,98000,true,true,false));
            ok(!BioBuzz.humanEntry(team,own,1,0,true,98000,true,false,true));
        }
        ok(BioBuzz.accessOk(8) && !BioBuzz.accessOk(9));
        ok(!BioBuzz.interferes(true,true,false,false,false));
        ok(BioBuzz.interferes(true,true,true,false,false));
        ok(BioBuzz.interferes(true,true,false,true,false));
        ok(!BioBuzz.legalHiveAction(true,false) && BioBuzz.legalHiveAction(true,true));
        PinCount p=new PinCount();
        p.advance(3000,true,0,0,false);
        p.advance(3000,false,61,0,false);
        ok(!p.beyondLimit() && p.active());
        p.advance(1,true,0,0,false);
        ok(p.beyondLimit());
        p.advance(3001,false,0,61,false);
        ok(!p.active());
        p.advance(3001,true,0,0,false);
        p.advance(1,false,0,0,true);
        ok(!p.active());
        p.advance(500,true,0,0,false);
        p.advance(3001,true,61,0,false);
        ok(!p.active());
        reject(()->p.advance(1,true,Double.NaN,0,false));
    }

    private static void example() {
        Scoreboard b=new Scoreboard();
        b.endAuto(RED,0,true,false,RED);
        b.endAuto(RED,1,true,false,RED);
        b.endAuto(BLUE,0,true,true,BLUE);
        b.endAuto(BLUE,1,false,false,BLUE);
        b.endTeleOp(RED,0,true,BLUE);
        b.endTeleOp(BLUE,0,true,BLUE);
        ok(!b.tip(RED,0,true,false) && !b.tip(RED,0,false,true));
        for (int i : new int[]{29999,30000,37999,38000,90000,157999,158500}) ok(b.tip(RED,i,true,true));
        b.field(RED,3,2);
        b.flower(0,POLLEN,RED_NECTAR,POLLEN,BLUE_NECTAR,POLLEN);
        b.flower(1,RED_NECTAR,POLLEN);
        b.flower(2,POLLEN);
        b.penalties(RED,1,1);
        b.penalties(BLUE,0,1);
        reject(()->Ranking.qualification(b.score(RED),b.score(BLUE),Ranking.STANDARD));
        b.finish();
        Score r=b.score(RED), u=b.score(BLUE);
        ok(r.auto==76 && r.tele==102 && r.credit==20 && r.total==198 && r.mobility==16);
        ok(u.auto==5 && u.tele==15 && u.total==45 && u.bottom==0);
        ok(Ranking.qualification(r,u,Ranking.STANDARD)==6);
        ok(Ranking.qualification(u,r,Ranking.STANDARD)==0);
        ok(Ranking.qualification(r,r,Ranking.STANDARD)==4);
        ok(Ranking.bonus(15,3,Ranking.STANDARD)==0);
        ok(Ranking.bonus(16,4,Ranking.STANDARD)==2);
        ok(Ranking.bonus(16,6,Ranking.STANDARD)==2);
        ok(Ranking.bonus(16,7,Ranking.thresholds(Ranking.Level.REGIONAL))==3);
        reject(()->Ranking.thresholds(Ranking.Level.FIRST_CHAMPIONSHIP));
        reject(()->Ranking.thresholds(Ranking.Level.PREMIER));
        Ranking.Record x=new Ranking.Record(), y=new Ranking.Record();
        x.add(r,u,Ranking.STANDARD,true,false);
        ok(x.played()==0 && Double.isNaN(x.rs()));
        x.add(r,u,Ranking.STANDARD,false,false);
        y.add(r,u,Ranking.STANDARD,false,false);
        y.add(r,u,Ranking.STANDARD,false,true);
        ok(x.rs()==6 && y.rs()==3 && x.compare(y)>0);
        ok(Ranking.playoff(20,20,Ranking.Dq.NONE)==Ranking.Outcome.ADDITIONAL_MATCH);
        ok(Ranking.playoff(99,0,Ranking.Dq.RED_FIRST)==Ranking.Outcome.BLUE_WIN);
        ok(Ranking.playoff(0,99,Ranking.Dq.BLUE_FIRST)==Ranking.Outcome.RED_WIN);
        ok(Ranking.playoff(99,0,Ranking.Dq.SIMULTANEOUS)==Ranking.Outcome.ADDITIONAL_MATCH);
        reject(()->b.tip(BLUE,159000,true,true));
        reject(()->b.field(RED,1,0));
        Scoreboard bad=new Scoreboard();
        reject(()->bad.flower(0,Element.UNKNOWN));
        reject(()->bad.field(BLUE,-1,2));
        bad.field(RED,35,0); bad.field(BLUE,32,0);
        reject(bad::finish);
    }

    private static void properties() {
        Random rnd=new Random(20261226L);
        for (int i=0; i<12000; i++) {
            Scoreboard board=new Scoreboard();
            int n=rnd.nextInt(9);
            Element[] stack=new Element[n];
            Element first=POLLEN, last=POLLEN;
            for (int j=0; j<n; j++) {
                stack[j]=Element.values()[1+rnd.nextInt(3)];
                if (stack[j]!=POLLEN) last=stack[j];
                if (first==POLLEN) first=last;
            }
            board.flower(rnd.nextInt(4),stack);
            int f=rnd.nextInt(5);
            board.penalties(RED,0,f);
            board.finish();
            Score r=board.score(RED), b=board.score(BLUE);
            ok(r.withoutFouls+b.withoutFouls==(first==POLLEN?0:5+2*n));
            ok(r.bottom==(first==RED_NECTAR?5:0) && r.owned==(last==RED_NECTAR?2*n:0));
            ok(b.credit==20*f && r.credit==0);
        }
    }

    private static void inspection() {
        Inspection v=new Inspection();
        ok(v.review().size()==Inspection.Issue.values().length);
        v.startWidth=v.startLength=v.startHeight=v.maxShort=18;
        v.maxLong=24; v.maxHeight=29;
        v.motors=v.servos=8; v.mainBatteries=v.switches=v.controllers=v.stations=1;
        v.extraExpansionHubs=1;
        v.consoleWidth=36; v.consoleDepth=18; v.consoleHeight=24;
        v.hardStops=v.singleAssembly=v.actuatorListChecked=v.approvedNiMH=v.powerPaths=true;
        v.approvedController=v.approvedStation=v.touchAccessible=v.consoleMeasured=true;
        v.onlyOfficialRadio=v.driverOnlyConnected=v.noExtraStreaming=v.androidConfigured=true;
        v.usbChecked=v.supportedCameras=v.unmodifiedOtherCoprocessors=true;
        ok(v.review().isEmpty());
        v.maxHeight=29.01; v.motors=9; v.noExtraStreaming=false; v.startWidth=Double.NaN;
        ok(v.review().size()==4);
        v.extraExpansionHubs=2; v.consoleDepth=18.01;
        ok(v.review().size()==6);
    }
    public static void main(String[] args) {
        timing(); control(); example(); properties(); inspection();
        System.out.println("PASS BIOBUZZ TU15 "+checks+" checks (12000 generated stacks, seed 20261226)");
    }
}

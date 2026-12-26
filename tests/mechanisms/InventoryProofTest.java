package tests;

import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.intake.Inventory;
import org.firstinspires.ftc.teamcode.scoring.GameMechanismInterface;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import java.util.Random;

/** Wires the same presence abstraction used by Hub, while exercising adversarial event orderings. */
public final class InventoryProofTest {
    private static int checks;
    private static void ok(boolean value) {
        checks++;
        if (!value) throw new AssertionError("inventory invariant "+checks);
    }
    private static void expectError(Runnable r) {
        try {r.run(); throw new AssertionError("unexpected success");}
        catch (IllegalArgumentException | IllegalStateException rejected) {checks++;}
    }
    private static void sensors() {
        Mechanisms.Config config=new Mechanisms.Config();
        Mechanisms.Input in=new Mechanisms.Input();
        in.entry=in.atGate=in.exit=in.home=false;
        GameMechanismInterface.sample(config,r->{throw new AssertionError("undeclared device");},in);
        ok(in.entry==null && in.exit==null && in.atGate==null && in.home==null);
        config.entrySensor=config.ballSensor=config.exitSensor=config.homeSensor=true;
        GameMechanismInterface.sample(config,r->r==Role.ENTRY ? null : Boolean.valueOf(r!=Role.EXIT),in);
        ok(in.entry==null && in.atGate && !in.exit && in.home);
        expectError(()->GameMechanismInterface.sample(config,r->{
            if (r==Role.EXIT) throw new IllegalStateException("cable");
            return true;
        },in));
        ok(in.entry==null && in.exit==null && in.atGate==null && in.home==null);
        GameMechanismInterface.sample(config,null,in);
        ok(in.entry==null && in.exit==null && in.atGate==null && in.home==null);
        GameMechanismInterface hardware=new Mechanisms(config,-1,-1);
        in.stop=true;
        Mechanisms.Output out=hardware.step(1,in);
        ok(out.intake==0 && out.gate==null && out.attempts==0 && out.feedAttempts==0);
    }
    private static void reports() {
        Inventory i=new Inventory(4,-1,-1);
        ok(!i.exact() && !i.hasRoom());
        expectError(()->i.operatorTotal(5));
        expectError(()->i.operatorTotal(-1));
        i.operatorTotal(2);
        ok(i.exact() && i.high()==2 && !i.aboard());
        expectError(i::beginRelease);
        i.reserve();
        ok(i.attempts()==1 && i.collected()==0 && i.high()==3 && i.low()==2 && !i.exact());
        i.unknown("NO_SENSOR");
        ok(i.collected()==0 && i.high()==4 && !i.hasRoom() && !i.exact());
        expectError(i::entered);
        i.operatorTotal(3);
        i.manualFeedAttempt();
        ok(i.feedAttempts()==1 && i.released()==0 && !i.exact());
        expectError(i::manualFeedAttempt);
        i.confirmEmpty();
        expectError(i::manualFeedAttempt);
        i.reserve(); i.entered(); i.beginRelease(); i.exited();
        ok(i.exact() && i.low()==0 && i.attempts()==2 && i.collected()==1 && i.feedAttempts()==2 && i.released()==1);
        expectError(i::exited);
        i.confirmOne(); i.beginRelease(); i.unknown("NO_SIGNAL");
        expectError(i::exited);
        ok(!i.exact() && i.released()==1);
        i.operatorTotal(4); i.visibleBall();
        ok(!i.exact() && i.low()==1 && i.high()==4);
        i.confirmEmpty(); i.reserve(); i.visibleBall();
        ok(!i.exact() && i.low()==1 && i.collected()==1);
    }

    public static void main(String[] args) {
        sensors(); reports();
        Random random=new Random(0xB413);
        for (int t=0;t<300;t++) {
            Inventory i=new Inventory(4,0,0);
            for (int n=0;n<500;n++) {
                int action=random.nextInt(11), pick=i.collected(), out=i.released();
                try {
                    switch (action) {
                        case 0: i.reserve(); break;
                        case 1: i.entered(); break;
                        case 2: i.unknown("LOST"); break;
                        case 3: i.confirmEmpty(); break;
                        case 4: i.beginRelease(); break;
                        case 5: i.exited(); break;
                        case 6: i.confirmOne(); break;
                        case 7: i.operatorTotal(random.nextInt(5)); break;
                        case 8: i.manualFeedAttempt(); break;
                        case 9: i.visibleBall(); break;
                        default: break;  // Includes detection-only and no-detection input
                    }
                } catch (IllegalStateException expected) {
                    ok(i.collected()==pick && i.released()==out);
                }
                ok(i.low()>=0 && i.low()<=i.high() && i.high()<=4);
                ok(i.attempts()>=i.collected() && i.feedAttempts()>=i.released());
                if (action!=1) ok(i.collected()==pick);
                if (action!=5) ok(i.released()==out);
                if (!i.exact()) ok(!i.hasRoom());
            }
        }
        System.out.println("InventoryProofTest PASS checks="+checks+" events=150000 seed=0xB413");
    }
}

package tests;

import java.lang.reflect.Method;
import java.util.Random;
import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.CrewNotice;
import org.firstinspires.ftc.teamcode.core.DuoRehearsal;
import org.firstinspires.ftc.teamcode.core.Inputs;
import static tests.Rig.ok;

/** Compare the Diagnostic display to complete mock sessions, including a simulated open stroke. */
public final class DuoRehearsalTest {
    private static final long SEED=27122026;
    private static final String[] PAD={"","","","","","","","R","L","RF","F","B","D","<",">","U","T","Y","X","YX","A"};
    private static long samples;

    private static Inputs assigned() {
        Inputs in=new Inputs();
        in.driver.id=10; in.observer.id=20;
        in.driver.linked=in.observer.linked=in.link=true;
        return in;
    }
    private static DuoRehearsal setup(boolean mirror) {
        DuoRehearsal screen=new DuoRehearsal();
        Inputs in=assigned();
        screen.select(in);
        if (mirror) {
            in.observer.right=true; screen.select(in); in.observer.right=false; screen.select(in);
        }
        in.driver.right=true; screen.select(in);
        ok(screen.cameraLabel().equals("COLORS"),"preview label");
        in.driver.right=false; screen.select(in);
        in.driver.x=true; screen.select(in);
        ok(screen.selection().equals("LOCKED"),"lock");
        screen.start(0);
        in.driver.x=false; in.driver.b=true;
        screen.select(in);
        ok(screen.selection().equals("LOCKED") && screen.keys()==(mirror?CrewMap.MIRROR:CrewMap.STANDARD),"fixed");
        return screen;
    }

    private static final class Pair implements AutoCloseable {
        final DuoRehearsal screen;
        final DuoTest rig;
        Pair(boolean mirror) {
            screen=setup(mirror);
            rig=new DuoTest(screen.keys(),null);
        }
        void tick(String d,String o,int count) {
            while (count-->0) {
                long now=rig.now;
                Command c=rig.run(d,o);
                screen.sample(now,rig.in);
                samples++;
                ok(!c.halt && !c.manualVeto && !screen.halted(),"unexpected halt");
                ok(screen.left()==rig.power[0] && screen.right()==rig.power[1] && screen.intake()==rig.power[4],"power preview");
                ok(screen.action().equals(c.manual.name()) && screen.reason().equals(c.reason),"stage");
                ok(screen.gatePermitted()==rig.control.manualGateEnabled(),"home state");
                ok(screen.attempts()==rig.control.lastStatus().attempts && screen.requests()==rig.control.lastStatus().feedAttempts,"requests");
                ok(screen.proposed()==rig.control.crew().proposedTotal(),"count");
            }
        }
        @Override public void close() {
            screen.stop(rig.now,"END");
            screen.sample(rig.now+1,rig.in);
            screen.start(rig.now+2);
            ok(screen.halted() && screen.left()==0 && screen.right()==0 && screen.intake()==0,"stopped");
            ok(!screen.gatePermitted() && screen.action().equals("NONE"),"stale preview");
            rig.close();
        }
    }

    private static void sequence(boolean mirror) {
        try (Pair p=new Pair(mirror)) {
            p.tick("","",1); p.tick("A","A",3); p.tick("","",18);
            p.tick("","D",1); p.tick("","",2);
            String drive=mirror?"L":"R", fine=mirror?"P":"T";
            p.tick(drive,"",3); p.tick(drive+"F"+fine,drive,30);
            ok(p.screen.peakWheelPercent()==35 && p.screen.attempts()==1,"precision pickup");
            p.tick("","",16); p.tick("",">",1); p.tick("","",1); p.tick("","D",3);
            ok(p.screen.confirmations()==2 && p.screen.load().equals("1..1 OPERATOR_TOTAL"),"count");
            p.tick("","",2); p.tick("A","",2); p.tick("A","U",1); p.tick("","",4);
            p.tick("A","",2); p.tick("A","Y",30); p.tick("A","YX",25);
            ok(p.screen.requests()==1 && p.rig.opens==1 && p.rig.homes==2,"one virtual stroke");
            ok(p.screen.load().endsWith("CHECK_AFTER_GATE"),"no inventory proof");
            p.tick("B","",1);
            ok(p.screen.event(p.rig.now).equals("CANCEL_BOTH") && p.screen.event(p.rig.now+1500).isEmpty(),"visible cancel");
        }
    }

    private static void faults() {
        DuoRehearsal noLock=new DuoRehearsal(); noLock.start(0);
        ok(noLock.halted() && noLock.reason().equals("NO_INIT_LOCK"),"lock required");
        for (int i=0;i<8;i++) {
            DuoRehearsal s=setup(false);
            Inputs in=assigned(); s.sample(0,in); s.sample(15,in);
            switch(i) {
                case 0: in.observer.id=10; break;
                case 1: in.link=false; break;
                case 2: in.driver.system=true; break;
                case 3: in.observer.turn=Double.NaN; break;
                case 4: in.stop=true; break;
                case 5: in.driver.linked=false; break;
                case 6: s.sample(136,in); break;
                default: s.sample(14,in); break;
            }
            s.sample(30,in); s.sample(50,assigned());
            ok(s.halted() && s.action().equals("NONE") && s.load().equals("UNKNOWN"),"latched "+i);
        }
        DuoRehearsal timed=setup(false);
        Inputs in=assigned();
        for (int ms=0;ms<119500;ms+=50) timed.sample(ms,in);
        ok(!timed.halted(),"not premature");
        timed.sample(119500,in);
        ok(timed.halted() && timed.reason().equals("DEADLINE_OR_GAP"),"cutoff");
        for (Method method:DuoRehearsal.class.getMethods()) {
            Class<?> out=method.getReturnType();
            if (method.getDeclaringClass()==DuoRehearsal.class)
                ok(out.isPrimitive() || out==String.class || out==CrewMap.class,"no output handles");
        }
    }

    private static void hints() {
        CrewNotice n=new CrewNotice();
        Command c=new Command(100);
        c.manualVeto=true; c.reason="RELEASE_THEN_A";
        n.remember(100,c);
        c=new Command(120);
        c.manualDisarm=true; c.reason="RELEASE_ALL";
        n.remember(120,c);
        ok(n.event(275).equals("RELEASE_THEN_A") && n.event(1499).equals("RELEASE_THEN_A")
            && n.event(1500).isEmpty(),"veto through one refresh, exact expiry");
        c.reason="CANCEL_BOTH"; n.remember(1600,c);
        c.reason="RELEASE_ALL"; n.remember(1680,c);
        ok(n.event(1800).equals("CANCEL_BOTH"),"no routine overwrite");
        c=new Command(1900); c.manual=Command.Manual.ARM;
        n.remember(1900,c); ok(n.event(1900).isEmpty(),"fresh arm");
        c.manual=Command.Manual.OPEN; c.reason="GATE_COMMAND"; n.remember(1920,c);
        ok(n.event(1930).equals(c.reason),"stroke request");
        n.remember(1940,c.stop("STOP")); ok(n.event(1940).isEmpty(),"stop wins");
    }
    public static void main(String[] args) {
        sequence(false); sequence(true); faults(); hints();
        Random r=new Random(SEED);
        for (int trial=0;trial<200;trial++) {
            try (Pair p=new Pair(trial%2==1)) {
                for (int m=0;m<4;m++) {
                    p.tick("B","",1);
                    p.tick("","",2);
                    p.tick("A","A",1);
                    p.tick("","",16);
                    p.tick("","D",1);
                    p.tick("","",1);
                    for (int j=0;j<19;j++) p.tick(PAD[r.nextInt(PAD.length)],PAD[r.nextInt(PAD.length)],1);
                }
            }
        }
        System.out.println("DuoRehearsalTest PASS seed="+SEED+" paired samples="+samples);
    }
}

package tests;

import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.Drive;
import static tests.Rig.*;
import static tests.CoreTest.close;

/** Independent references from the two sides in MyAmircode. No simulated sensor grants. */
public final class NamedDriveTest {
    private static Ports mapping() {
        Profile p=Profile.namedDrive();
        return new Ports(p,(r,name)->r.wheel() && !name.equals("frontRight") ? device(name) : null);
    }
    private static Inputs report(boolean rb,double x,double y) {
        Inputs i=new Inputs();
        i.link=i.driver.linked=true;
        i.driver.id=11;
        i.driver.rb=rb;
        i.driver.strafe=-x;
        i.driver.forward=-y;
        return i;
    }
    private static Rig ready() {
        Rig r=new Rig(mapping(),Mode.NAMED,Plan.HOLD);
        ok(r.control.blocked().isEmpty() && r.control.driveOnly(),"4 named wheels");
        r.step(0,report(true,0,-1));
        r.step(20,report(false,0,0));
        ok(r.prepares+r.writes==0,"no writes on held RB or neutral");
        r.step(40,report(true,0,0));
        ok(r.prepares==4 && r.off(),"4 wheels prepared at zero");
        return r;
    }
    private static void axes() {
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) {
            Rig r=ready();
            double scale=1.0/Math.max(1,Math.max(Math.abs(x-y),Math.abs(x+y)));
            Inputs i=report(true,x,y);
            i.driver.a=i.driver.y=i.driver.x=true;
            // The right stick and the other mechanisms have no authority in this mode.
            i.driver.turn=1;
            for (int tick=1;tick<=25;tick++) {
                r.step(40+20*tick,i);
                double v=scale*.04*tick;
                close(r.power,v*(x-y),v*(x+y),v*(x-y),v*(x+y),0,0,0,0);
            }
            ok(r.positions==0 && r.writes==100,"no non-wheel writes");
            i.driver.lt=1;
            r.step(560,i);
            double low=.35*scale;
            close(r.power,low*(x-y),low*(x+y),low*(x-y),low*(x+y),0,0,0,0);
            i.driver.rb=false;
            ok(r.step(580,i).quiet() && r.off(),"release immediately");
            r.guard.stop("end");
        }
    }
    private static void faults() {
        Ports p=mapping();
        for (Mode mode: new Mode[]{Mode.AUTO,Mode.PORT,Mode.TELEOP,Mode.DRY})
            ok(!new Controller(mode,p,Plan.LEAVE_PARK,0).blocked().isEmpty(),"no leakage to "+mode);
        ok(Profile.robot().driveLimit==.25,"match limit unchanged");
        for (double limit:new double[]{0,-1,1.01,Double.NaN,Double.POSITIVE_INFINITY}) {
            p.p.driveLimit=limit;
            ok(!p.driveBlock().isEmpty(),"invalid drive limit "+limit);
        }
        for (int scenario=0;scenario<7;scenario++) {
            Rig r=ready();
            Inputs i=report(true,0,-1);
            r.step(60,i);
            ok(!r.off(),"power before fault");
            long now=80;
            switch (scenario) {
                case 0: i.link=false; break;
                case 1: i.stop=true; break;
                case 2: i.driver.linked=false; break;
                case 3: i.driver.id++; break;
                case 4: i.driver.forward=Double.NaN; break;
                case 5: now=230; break;
                case 6: i.driver.system=true; break;
            }
            ok(r.step(now,i).halt && r.off(),"fault "+scenario);
            ok(r.step(now+20,report(true,0,-1)).halt && r.off(),"latched "+scenario);
        }
        Rig r=ready();
        r.step(60,report(true,0,-1));
        Inputs cancel=report(true,0,-1); cancel.driver.b=true;
        ok(r.step(80,cancel).quiet() && r.off(),"B zero");
        ok(r.step(100,report(true,0,-1)).quiet() && r.off(),"B cannot auto-resume");
        r.step(120,report(false,0,0));
        r.step(140,report(true,0,0));
        ok(!r.step(160,report(true,0,-1)).quiet(),"restart after neutral");
        r.guard.stop("END");
        ok(r.off(),"final zero");
    }
    private static void midWrite() {
        Ports ports=mapping();
        Rig r=new Rig(ports,Mode.NAMED,Plan.HOLD);
        OutputGuard.Check live=new OutputGuard.Check() {
            public long nowMs() { return r.clock; }
            public boolean allowed() { return true; }
            public boolean permits(Command c) { return c.quiet() || r.writes!=1; }
        };
        OutputGuard guard=new OutputGuard(ports,r,live,false,null,true);
        r.clock=40; guard.apply(r.control.step(40,report(false,0,0)));
        r.clock=60; guard.apply(r.control.step(60,report(true,0,0)));
        r.clock=80;
        Command c=r.control.step(80,report(true,0,-1));
        guard.apply(c);
        ok(!c.authorized && c.quiet() && r.off() && r.writes==5,"one write, then four zeros");
        r.clock=100; guard.apply(r.control.step(100,report(true,0,-1)));
        ok(r.off(),"no jump on stale held bumper");
        r.clock=120; guard.apply(r.control.step(120,report(false,0,0)));
        r.clock=140; guard.apply(r.control.step(140,report(true,0,0)));
        r.clock=160; guard.apply(r.control.step(160,report(true,0,-1)));
        ok(!r.off() && !guard.latched(),"fresh press works");
        guard.stop("END");
        ok(r.off(),"stopped");
    }
    private static void stickContinuity() {
        double[] values={-1,-.101,-.1,-.01,0,.1,.101,.9,1};
        for (double x:values) for (double y:values) for (double u:values) for (double v:values) {
            int a=side(x)*side(u),b=side(y)*side(v);
            ok(Drive.sameStick(x,y,u,v,.1)==(a>=0 && b>=0 && a+b>0),"stick continuity");
        }
        for (double bad:new double[]{-1.01,1.01,Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}) {
            ok(!Drive.sameStick(bad,1,1,1,.1) && !Drive.sameStick(1,bad,1,1,.1)
                    && !Drive.sameStick(1,1,bad,1,.1) && !Drive.sameStick(1,1,1,bad,.1)
                    && !Drive.sameStick(1,1,1,1,bad),"invalid stick reading");
        }
        for (int part=0;part<=4;part++) {
            Ports ports=mapping();
            Rig r=new Rig(ports,Mode.NAMED,Plan.HOLD);
            final int cutoff=4*10+part;
            OutputGuard.Check live=new OutputGuard.Check() {
                public long nowMs() { return r.clock; }
                public boolean allowed() { return true; }
                public boolean sameStick() { return r.clock!=240 || r.writes<cutoff; }
            };
            OutputGuard g=new OutputGuard(ports,r,live,false,null,true);
            r.session=new Session(r,r.control,g);
            r.step(0,report(false,0,0));
            r.step(20,report(true,0,0));
            Inputs input=report(true,1,0);
            input.driver.lt=.6;
            for (int t=40;t<240;t+=20) r.step(t,input);
            close(r.power,.35,.35,.35,.35,0,0,0,0);
            input.driver.lt=.45; // precision remains engaged across the veto
            Command c=r.step(240,input);
            ok(c.quiet() && !c.halt && !c.authorized && c.reason.equals("STICK_CHANGED")
                    && r.off() && r.writes==cutoff+4 && !g.latched(),"discard partial vector "+part);
            Inputs reversed=report(true,-1,0);
            reversed.driver.lt=.45;
            for (int t=1;t<=11;t++) {
                r.step(240+20*t,reversed);
                double w=-Math.min(.35,.04*t);
                close(r.power,w,w,w,w,0,0,0,0);
            }
            r.session.close();
        }
    }
    private static int side(double v) { return v<-.1 ? -1 : v>.1 ? 1 : 0; }
    public static void main(String[] args) {
        axes(); faults(); midWrite(); stickContinuity();
        System.out.println("NamedDriveTest PASS checks="+checks);
    }
}

package tests;

import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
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
            double scale=.25/Math.max(1,Math.max(Math.abs(x-y),Math.abs(x+y)));
            Inputs i=report(true,x,y);
            i.driver.a=i.driver.y=i.driver.x=true;
            // The right stick and the other mechanisms have no authority in this mode.
            i.driver.turn=1;
            for (int t=60;t<=240;t+=20) r.step(t,i);
            close(r.power,scale*(x-y),scale*(x+y),scale*(x-y),scale*(x+y),0,0,0,0);
            ok(r.positions==0 && r.writes==40,"no non-wheel writes");
            i.driver.lt=1;
            for (int t=260;t<=440;t+=20) r.step(t,i);
            for (double v : r.power) ok(Math.abs(v)<=.25*.35,"LT limit");
            i.driver.rb=false;
            ok(r.step(460,i).quiet() && r.off(),"release immediately");
            r.guard.stop("end");
        }
    }
    private static void faults() {
        Ports p=mapping();
        for (Mode mode: new Mode[]{Mode.AUTO,Mode.PORT,Mode.TELEOP,Mode.DRY})
            ok(!new Controller(mode,p,Plan.LEAVE_PARK,0).blocked().isEmpty(),"no leakage to "+mode);
        p.p.driveLimit=.26;
        ok(!p.driveBlock().isEmpty(),"limit cannot rise");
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
    public static void main(String[] args) {
        axes(); faults(); midWrite();
        System.out.println("NamedDriveTest PASS checks="+checks);
    }
}

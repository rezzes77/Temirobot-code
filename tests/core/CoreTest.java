package tests;

import org.firstinspires.ftc.teamcode.config.*;
import org.firstinspires.ftc.teamcode.config.Profile.*;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.drive.*;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import java.util.*;
import static tests.Rig.*;

import java.io.*;
import java.util.concurrent.CountDownLatch;

public final class CoreTest {
    static int scenarios;
    static void test(String name,Runnable r) {
        r.run(); scenarios++; System.out.println("PASS "+name);
    }
    static void close(double[] got, double... expected) {
        ok(got.length==expected.length,"length");
        for (int k=0;k<got.length;k++) ok(Math.abs(got[k]-expected[k])<1e-8,"wheel "+k+" "+Arrays.toString(got));
    }
    static void mapping() {
        Profile p=robot();
        ok(ports(p).driveBlock().isEmpty(),"configured");
        Ports bad=new Ports(p,(r,n)->device(n));
        ok(bad.conflict.startsWith("ALIAS"),"two different FR");
        Object ctrl=new Object();
        Ports same=new Ports(p,(r,n)->new Ports.Device(new Object(),ctrl,r.ordinal(),r.name()));
        ok(same.conflict.isEmpty(),"same FR alias and port");
        Ports dup=new Ports(p,(r,n)->new Ports.Device(new Object(),ctrl,r==Role.BR?0:r.ordinal(),r.name()));
        ok(dup.conflict.startsWith("DUP"),"same controller port");
        Ports separate=new Ports(p,(r,n)->new Ports.Device(new Object(),new Object(),0,r.name()));
        ok(separate.conflict.isEmpty(),"different Hubs");
        Ports servo=new Ports(p,(r,n)->new Ports.Device(new Object(),ctrl,r==Role.GATE?0:r.ordinal(),r.name()));
        ok(servo.conflict.isEmpty(),"same number different type");
        Ports swap=new Ports(p,(r,n)->device(r==Role.INTAKE?"LEFT":r==Role.LEFT?"INTAKE":r.name()));
        ok(!swap.conflict.isEmpty() && !swap.rollers() && !swap.intake(),"swapped");
        Ports missing=new Ports(p,(r,n)->r==Role.BR || r==Role.CAMERA?null:device(r.name()));
        ok(!missing.driveBlock().isEmpty() && !missing.ok(Role.CAMERA),"missing wheel");
        for (Role missingSensor:new Role[]{Role.ENTRY,Role.EXIT,Role.BALL,Role.HOME}) {
            Ports disconnected=new Ports(p,(r,n)->r==missingSensor?null:device(r.name()));
            ok(!disconnected.feed() && disconnected.feedReason().equals("MISSING "+missingSensor),"diagnostic "+missingSensor);
            if (missingSensor==Role.ENTRY) ok(!disconnected.intake() && disconnected.intakeReason().equals("MISSING ENTRY"),"diagnostic intake");
        }
        p.layout=Layout.DIFFERENTIAL_2;
        ok(missing.driveBlock().isEmpty() && !missing.uses(Role.BR),"two explicit channels");
        p.pins.get(Role.FL).sign=0; ok(!missing.driveBlock().isEmpty(),"unknown sign");
        p.pins.get(Role.FL).sign=1;
        p.mechanisms.rollersEnabled=p.mechanisms.intakeEnabled=false;
        ok(missing.driveBlock().isEmpty() && !missing.feed() && !missing.intake(),"chassis alone");
    }
    static void axes() {
        Layout m=Layout.MECANUM;
        close(Drive.mix(m,1,0,0),1,1,1,1);
        close(Drive.mix(m,-1,0,0),-1,-1,-1,-1);
        close(Drive.mix(m,0,0,1),-1,1,-1,1);
        close(Drive.mix(m,0,1,0),-1,1,1,-1);
        close(Drive.mix(m,1,1,0),0,1,1,0);
        close(Drive.mix(m,1,1,1),-1./3,1,1./3,1./3);
        close(Drive.mix(Layout.DIFFERENTIAL_4,.5,.8,.2),.3,.7,.3,.7);
        close(Drive.mix(Layout.DIFFERENTIAL_2,.5,.8,.2),.3,.7,0,0);
        close(Drive.mix(Layout.UNKNOWN,1,1,1),0,0,0,0);
        close(Drive.mix(m,Double.NaN,0,0),0,0,0,0);
        close(Drive.mix(m,Double.MAX_VALUE,-Double.MAX_VALUE,0),0,0,0,0);
        ok(Drive.wrap(179-(-179))==-2 && Drive.wrap(-179-179)==2,"angle wrap");
        Profile p=robot(); Drive d=new Drive(p);
        ok(d.shape(.07)==0 && d.shape(.5)<.5,"shape");
        close(d.manual(1,0,0,.6,0,100,false),.175,.175,.175,.175);
        close(d.manual(1,0,0,.4,0,100,false),.175,.175,.175,.175);
        close(d.manual(1,0,0,.1,0,100,false),.5,.5,.5,.5);
        d.reset(); close(d.manual(1,0,0,0,90,100,false),.5,-.5,-.5,.5);
        for (Layout l : new Layout[]{m,Layout.DIFFERENTIAL_2,Layout.DIFFERENTIAL_4}) {
            p.layout=l;
            d=new Drive(p);
            for (int[] v:new int[][]{{1,0,0},{0,1,0},{0,0,-1},{1,1,-1},{-1,0,0}}) {
                double[] expected=Drive.mix(l,v[0],v[1],v[2]);
                for(int i=0;i<4;i++) expected[i]*=p.driveLimit;
                d.reset(); close(d.manual(v[0],v[1],v[2],0,0,100,false),expected);
            }
        }
    }
    static void odometry() {
        Profile p=robot();
        Odometry o=new Odometry(p);
        Inputs a=input(10); o.sample(a,10,new int[]{-800,500,0,100},179);
        ok(a.positionValid && a.xCm==0 && !a.stationary,"origin");
        Inputs b=input(30); o.sample(b,30,new int[]{-780,520,20,120},-179);
        ok(b.positionValid && b.xCm==1 && b.headingDeg==2,"straight");
        o.sample(b,50,new int[]{-780,520,20,120},-179);
        ok(b.stationary,"no ticks");
        o.sample(b,70,new int[]{-680,521,21,121},-179);
        ok(!b.positionValid,"slip");
        o.sample(b,90,new int[]{-780,520,20,120},-179);
        ok(!b.positionValid,"slip latch");
        o=new Odometry(p);
        o.sample(b,100,new int[]{780,-520,20,120},0);
        ok(b.positionValid && b.xCm==0,"rebased after direction change");
        o.sample(b,120,new int[4],Double.NaN);
        ok(!b.positionValid,"no yaw");
    }
    static void isolation() {
        Profile p=robot();
        Rig r=new Rig(p,Mode.AUTO,Plan.LEAVE_PARK);
        r.step(0,input(0));
        ok(r.prepares==4,"LEAVE must only prepare wheels");
        for (int t=20;t<=300;t+=20) {
            Inputs i=input(t);i.sensors.exit=t>60;i.sensors.entry=t>60;
            Command c=r.step(t,i);
            ok(!c.halt && c.mech.gate==null && c.mech.intake==0,"LEAVE depends on mechanisms");
            ok(r.writes==4*(t/20),"LEAVE touched non-drive channel");
        }
        r.guard.stop("STOP");
        ok(r.writes==64 && r.off(),"LEAVE stop only owned motors");
        for(double rate:new double[]{0,Double.NaN,Double.POSITIVE_INFINITY,5.01,-.1}) {
            p.stillYawRate=rate;
            Odometry o=new Odometry(p);
            Inputs i=input(0);o.sample(i,0,new int[4],0);o.sample(i,20,new int[4],0);
            ok(!i.stationary,"invalid yaw threshold "+rate);
            ok(!Route.block(p,ports(p),Plan.LEAVE_PARK).isEmpty(),"unknown yaw tolerance");
        }
    }
    static void passive() {
        for (Mode mode : Mode.values()) {
            for (Profile p:new Profile[]{Profile.unverified(),robot()}) {
                if (p.driveVerified && mode!=Mode.INSPECT && mode!=Mode.DRY && mode!=Mode.AUTO) continue;
                Rig r=new Rig(p,mode,Plan.HOLD); Preview record=new Preview();
                for(int n=0;n<100;n++) {
                    Inputs i=input(n*20);
                    if (n>1) {i.driver.forward=1; i.driver.y=i.driver.x=i.driver.rb=true;}
                    Command c=r.step(n*20,i);
                    if (mode==Mode.DRY) record.accept(c);
                    else ok(c.quiet(),"real passive");
                }
                r.guard.stop("END");
                ok(r.writes+r.positions+r.prepares==0,"passive no write including zero");
                if(mode==Mode.DRY) ok(record.size()==64 && record.last().simulated,"recording");
            }
        }
        Profile p=robot();
        Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD);
        for(int j=0;j<4;j++) {
            Inputs i=input(20*j); i.driver.y=i.driver.a=i.driver.x=true;
            ok(r.step(20*j,i).quiet() && r.prepares==0,"held start");
        }
        r.step(80,input(80)); ok(r.prepares==7,"armed");
        Inputs i=input(100); i.driver.forward=1;
        close(r.step(100,i).wheels,.1,.1,.1,.1);
        i=input(120); i.driver.b=true; i.driver.forward=1;
        ok(r.step(120,i).quiet(),"B");
        i=input(140); i.driver.forward=1; ok(r.step(140,i).quiet(),"B requires neutral");
        i=input(160); i.driver.linked=false;
        ok(r.step(160,i).halt && r.step(180,input(180)).halt,"no link latch");
        r=new Rig(p,Mode.TELEOP,Plan.HOLD);
        r.step(0,input(0)); i=input(20); i.driver.forward=1; r.step(20,i);
        i=input(40); i.driver.id++; i.driver.y=true;
        ok(r.step(40,i).reason.equals("PAD_CHANGED") && r.off(),"swapped GP1 inherits no command");
    }
    static void assistance() {
        Profile p=robot(); p.fieldRelative=true;
        Rig r=new Rig(p,Mode.TELEOP,Plan.HOLD); r.step(0,input(0));
        Inputs i=input(20); i.driver.a=true; i.vision=hive(20,p.alliance,8);
        Command c=r.step(20,i); ok(c.wheels[0]<0 && c.tracking,"assist");
        i=input(40); i.driver.a=true; i.vision=hive(40,p.alliance,8); i.driver.turn=-1;
        c=r.step(40,i); ok(c.wheels[0]>0 && !c.tracking,"driver priority");
        i=input(60); i.driver.a=true; i.vision=hive(60,p.alliance,8);
        ok(r.step(60,i).quiet(),"release A before reacquire");
        i=input(80); i.driver.forward=1; i.headingDeg=Double.NaN;
        ok(r.step(80,i).quiet(),"lost imu");
        i=input(100); i.driver.forward=1; ok(r.step(100,i).quiet(),"lost imu hold");
        r.step(120,input(120));
        i=input(140); i.driver.forward=1; i.headingDeg=90;
        close(r.step(140,i).wheels,.1,.1,.1,.1);
        i=input(160); i.driver.a=true; i.vision=hive(160,p.alliance,8); ok(r.step(160,i).tracking,"new assist");
        i=input(180); i.driver.a=true; i.vision=hive(180,Alliance.BLUE,8);
        ok(r.step(180,i).quiet(),"opponent");
        i=input(200); i.driver.a=true; i.vision=hive(201,p.alliance,8);
        ok(r.step(200,i).quiet(),"future");
        i=input(220); i.driver.a=true; i.vision=hive(220,p.alliance,8);
        ok(r.step(220,i).tracking,"new data");
        i=input(240); i.driver.a=true;
        i.vision=new VisionSample(240,221,1,true,false,true,10,120,30,-1,"REPLAY",0,0,false);
        ok(r.step(240,i).quiet(),"retimed");
    }
    static void bench() {
        for (Role role:new Role[]{Role.FR,Role.LEFT,Role.INTAKE,Role.GATE}) {
            Profile p=robot(); p.benchRole=role;p.benchPower=.09;p.benchMs=80;
            p.benchServoFrom=.50;p.benchServoTo=.53;
            Rig r=new Rig(p,Mode.PORT,Plan.HOLD);
            Inputs i=input(0);i.driver.rt=1;i.driver.rb=true;
            ok(r.step(0,i).quiet() && r.prepares==0,"held");
            r.step(20,input(20));
            for(int t=40;t<=120;t+=20) {
                i=input(t);i.driver.rt=1;i.driver.rb=true;
                Command c=r.step(t,i);
                ok((t>=120)==c.quiet(),"bounded jog");
                if(t<120 && role.motor()) ok(r.power[role.ordinal()]==.09 && r.prepares==1,"one port");
            }
            ok(r.off() && r.positions==(role==Role.GATE?4:0),"single gate");
            if(role==Role.GATE) ok(!p.benchOrigin(Double.NaN) && !p.benchOrigin(.12) && p.benchOrigin(.50),"gate origin");
            for (int k=0;k<3;k++) {
                r=new Rig(p,Mode.PORT,Plan.HOLD); r.step(0,input(0));
                i=input(20);i.driver.rb=true;i.driver.rt=1; r.step(20,i);
                i=input(40);
                if(k==1)i.stop=true;
                if(k==2){ i.driver.rb=true;i.driver.rt=1;i.driver.right=true; }
                ok(r.step(40,i).halt && r.off(),"port cancel");
            }
        }
    }
    static void errors() {
        for (int at=1;at<=7;at++) {
            Rig r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);
            r.failPrepare=at;
            r.guard.apply(r.control.step(0,input(0)));
            ok(r.guard.latched() && r.zeros==7,"partial prep");
            r=new Rig(robot(),Mode.TELEOP,Plan.HOLD); r.step(0,input(0));
            r.clock=20; r.failAt=at;
            Inputs in=input(20);in.driver.forward=1;
            r.guard.apply(r.control.step(20,in));
            ok(r.guard.latched() && r.off() && r.zeros>=7,"partial write");
            int called=r.writes; r.guard.apply(r.control.step(40,input(40)));
            ok(r.writes==called,"no retry");
        }
        Rig r=new Rig(robot(),Mode.TELEOP,Plan.HOLD); r.step(0,input(0));
        r.failZero=Role.FL; r.guard.stop("STOP");
        ok(r.zeros==7 && r.guard.zeroFailures==1,"zero all independently");
        r=new Rig(robot(),Mode.TELEOP,Plan.HOLD); r.step(0,input(0));
        r.clock=20; r.stopAt=2; Inputs in=input(20);in.driver.forward=1;
        r.guard.apply(r.control.step(20,in));
        ok(r.off() && r.guard.latched(),"stop midway");
        r=new Rig(robot(),Mode.TELEOP,Plan.HOLD); r.step(0,input(0));
        r.clock=120;r.guard.apply(r.control.step(20,in));
        ok(r.guard.latched() && r.off(),"expired before write");
        r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);
        Session s=new Session(r,r.control,r.guard);r.provided=input(0);s.tick(0);r.clock=20;r.provided=in;s.tick(20);
        ok(!r.off(),"powered"); r.badRead=true; r.clock=40;
        ok(s.tick(40).halt && r.off(),"read fail");
        s.close();s.close();ok(r.released && s.tick(60).halt,"resource release");
        r=new Rig(robot(),Mode.TELEOP,Plan.HOLD);
        s=new Session(r,r.control,r.guard);r.provided=input(0);s.tick(0);
        r.clock=20;r.provided=in;s.tick(20);
        r.badRead=true; r.clock=141;
        ok(s.tick(141).reason.equals("DEADLINE_OR_GAP") && s.latest==null && r.off(),"stop before blocking read");
        s.close();
        for(int k=0;k<5;k++) {
            r=new Rig(robot(),Mode.TELEOP,Plan.HOLD); r.step(0,input(0));r.clock=20;
            Command c=r.control.step(20,input(20));
            if(k==0)c.wheels[0]=Double.NaN;
            if(k==1)c.mech.gate=.3;
            if(k==2)c.mech.feeding=true;
            if(k==3){ c.mech.leftTps=1000;c.mech.rightTps=900;c.mech.intake=.3; }
            if(k==4)c.mech.leftTps=Double.POSITIVE_INFINITY;
            r.guard.apply(c);ok(r.guard.latched() && r.off() && r.positions==0,"interlock "+k);
        }
    }
    static void display() {
        DriverSignal signal=new DriverSignal();
        Command c=new Command(0);
        c.mech.state="RECOVERED";
        signal.update(10,c,c.mech,true);
        c.mech.state="SPINUP";
        ok(signal.update(250,c,c.mech,true).equals("RECOVERED"),"DS missed one tick");
        ok(signal.update(270,c,c.mech,false).isEmpty(),"release");
        c.reason="EARLY_FIRE";
        signal.update(500,c,c.mech,true);
        c.reason="";
        ok(signal.update(650,c,c.mech,true).equals("EARLY_FIRE"),"brief refusal");
        c.halt=true;ok(signal.update(700,c,c.mech,true).isEmpty(),"no event after stop");
    }
    static void logging() {
        try {
            Timing stats=new Timing();
            for(int n=0;n<100;n++)stats.tick(n*20,50);
            stats.tick(2100,50);ok(stats.percentile(99)==20 && stats.percentile(100)==120,"p99");
            CountDownLatch release=new CountDownLatch(1);
            StringWriter buffer=new StringWriter();
            Recorder rec=new Recorder(2,()->{
                try {release.await();}catch(InterruptedException e){throw new IOException(e);}
                return buffer;
            });
            rec.offer("a");rec.offer("b");rec.offer("c");rec.close();
            ok(rec.dropped==1,"queue full");release.countDown();
            ok(rec.await(2000) && buffer.toString().contains("a\nb"),"writer");
            rec=new Recorder(8,()->{throw new IOException("no space");});
            rec.close();ok(rec.await(2000) && rec.failed(),"write failure");
        } catch(InterruptedException e) { throw new AssertionError(e); }
    }
    public static void main(String[] args) {
        test("role identity, mapping and staged availability",CoreTest::mapping);
        test("kinematics and precision",CoreTest::axes);
        test("odometry and sign reset",CoreTest::odometry);
        test("drive-only route and measured yaw limit",CoreTest::isolation);
        test("passive, held start and cancellation",CoreTest::passive);
        test("help, manual priority, IMU, frame leases",CoreTest::assistance);
        test("single port and time limits",CoreTest::bench);
        test("partial writes, failures and lifecycle",CoreTest::errors);
        test("DS event visibility",CoreTest::display);
        test("timing, bounded log loss and failed disk",CoreTest::logging);
        System.out.println("CoreTest PASS groups="+scenarios+" checks="+checks);
    }
}

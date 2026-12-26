package tests;

import java.util.Random;
import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.CrewMap.Key;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.CrewSetup;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.core.Session;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.ColorDetections;
import static tests.Rig.ok;

/** Full two-pad practice loop, including mid-write cancellation and identity changes. */
public final class DuoTest implements OutputGuard.Sink,OutputGuard.Check,Session.Source {
    final Profile p=Profile.namedDuo();
    final CrewMap keys;
    final Controller control;
    final Session loop;
    final OutputGuard guard;
    Inputs in;
    long now;
    java.util.function.LongSupplier liveClock;
    java.util.function.ObjLongConsumer<Inputs> observations;
    int opens,homes,prepares,writes,released,vetoAt=-1,detachAt=-1;
    boolean link=true,stop,denyDuo,injectB;
    double[] power=new double[8];
    ColorDetections detections;
    private static final String[] STATES={"","","","","","B","R","F","RF","A","U","Y","YX","L","X","<",">","D","T"};

    DuoTest() { this(CrewMap.STANDARD,null); }
    DuoTest(CrewMap keys,Role missing) {
        this.keys=keys;
        Ports ports=new Ports(p,(r,name)->r==missing || name.equals("frontRight") ? null : Rig.device(name));
        control=new Controller(Mode.DUO,ports,Profile.Plan.HOLD,0,keys);
        guard=new OutputGuard(ports,this,this,!control.blocked().isEmpty(),null,false);
        loop=new Session(this,control,guard);
    }
    public Inputs read(long t) {
        if (observations!=null) observations.accept(in,t);
        return in;
    }
    public long nowMs() { return liveClock==null ? now : liveClock.getAsLong(); }
    public boolean allowed() { return link && !stop && control.crew().owners(in.driver,in.observer); }
    public boolean permitsDuo(Command c) {
        if (writes==vetoAt) {
            if (injectB) in.observer.b=true;
            else in.driver.rb=in.driver.lb=in.driver.a=false;
            vetoAt=-1;
        }
        return !denyDuo && control.crew().permits(in.driver,in.observer,c);
    }
    public void release() { released++; ok(off(),"camera released under power"); }
    public void prepare(Role r,boolean velocity) {
        ok(!velocity && r.motor() && r!=Role.SPINNER,"non-T4 preparation");
        prepares++;
    }
    public void motor(Role r,double v,boolean velocity) {
        ok(!velocity && r.motor() && r!=Role.SPINNER && Double.isFinite(v) && Math.abs(v)<=1,"motor");
        if (v!=0) {
            ok(allowed() && !in.driver.b && !in.observer.b,"invalid owner");
            if (r.wheel()) ok(keys.drive.held(in.driver) && !in.driver.a,"motion without driver");
            if (r.roller()) ok(in.driver.a && keys.spin.held(in.observer) && !keys.drive.held(in.driver),"spin");
            if (r==Role.INTAKE) ok(v==Profile.MANUAL_IN ? keys.collect.held(in.observer) :
                    keys.reverse.held(in.observer),"wrong intake owner");
        }
        power[r.ordinal()]=v;
        if (++writes==detachAt) in.observer.linked=false;
    }
    public void position(double value) {
        ok(allowed(),"servo after stop");
        if (value==Profile.MANUAL_HOME) { homes++; return; }
        ok(value==Profile.MANUAL_OPEN && in.driver.a && keys.spin.held(in.observer) &&
                keys.feed.held(in.observer) && !in.observer.b && !in.driver.b,"uncommanded OPEN");
        ok(power[5]==Profile.MANUAL_LEFT && power[6]==Profile.MANUAL_RIGHT,"both manual motors");
        for (int i=0;i<=4;i++) ok(power[i]==0,"drive/intake during feed");
        opens++;
    }
    private boolean off() {
        for (double value:power) if (value!=0) return false;
        return true;
    }
    private static void pad(Pad p,int id,String s) {
        p.linked=!s.contains("?"); p.id=s.contains("!") ? 77 : id;
        p.system=s.contains("S"); p.forward=s.contains("F") ? 1 : s.contains("N") ? Double.NaN : 0;
        p.strafe=s.contains("H") ? .02 : 0;
        p.a=s.contains("A"); p.b=s.contains("B"); p.x=s.contains("X"); p.y=s.contains("Y");
        p.rb=s.contains("R"); p.lb=s.contains("L"); p.lt=s.contains("T") ? 1 : 0; p.rt=s.contains("P") ? 1 : 0;
        p.up=s.contains("U"); p.down=s.contains("D"); p.left=s.contains("<"); p.right=s.contains(">");
    }
    Command run(String one,String two) {
        in=new Inputs(); in.stop=stop; in.link=link;
        pad(in.driver,10,one); pad(in.observer,20,two);
        in.colors=detections;
        Command c=loop.tick(now);
        if (c.halt || c.manualVeto || !c.authorized || in.driver.b || in.observer.b) ok(off(),"stale vector");
        if (!c.halt) {
            Mechanisms.Output m=control.lastStatus();
            ok(m.low>=0 && m.low<=m.high && m.high<=4,"inventory bounds");
            ok(m.collected==0 && m.released==0,"no physical sensors");
        }
        now+=20;
        return c;
    }
    Command hold(String one,String two,int n) {
        Command c=null;
        while (n-->0) c=run(one,two);
        return c;
    }
    void idle(int n) { hold("","",n); }
    void start() {
        ok(run("","").reason.equals("BOTH_PRESS_A"),"release");
        ok(run("A","").quiet(),"asynchronous press");
        ok(run("A","A").manual==Command.Manual.ARM,"both A");
        ok(run("","").reason.equals("CONTROL") && off() && homes+opens==0,"both release");
    }
    void count(int n) {
        idle(14);
        while (control.crew().proposedTotal()!=n) {
            String key=control.crew().proposedTotal()<n ? ">" : "<";
            run("",key); idle(1);
        }
        ok(run("","D").reason.equals("COUNT_CONFIRMED"),"explicit count "+n);
        ok(control.lastStatus().exact && control.lastStatus().high==n,"reported total");
        idle(1);
    }
    void mentor() {
        start(); count(1);
        run("A","");
        ok(run("A","U").manual==Command.Manual.HOME && homes==1,"mentor home");
        run("",""); run("A","");
        ok(hold("A","Y",30).spinning() && !off(),"manual roller request");
    }
    void close() {
        int servo=homes+opens;
        loop.close(); loop.close();
        ok(released==1 && off() && servo==homes+opens,"idempotent cleanup without new servo command");
        ok(run("RF","RYX").halt && off() && servo==homes+opens,"late tick");
    }

    static void select() {
        CrewSetup menu=new CrewSetup();
        Pad a=new Pad(),b=new Pad();
        pad(a,1,"X"); pad(b,2,"");
        menu.apply(a,b,.08); ok(!menu.locked(),"X held at INIT");
        for (Pad g:new Pad[]{a,b}) {
            pad(a,1,""); menu.apply(a,b,.08);
            pad(a,1,"X"); g.rightY=.081;
            menu.apply(a,b,.08);
            ok(!menu.locked() && menu.message().equals("RELEASE_STICKS_TOUCH"),"right Y at INIT");
            g.rightY=0; menu.apply(a,b,.08);
            ok(!menu.locked(),"releasing extra input with X held");
            g.rightY=Double.NaN;
            menu.apply(a,b,.08);
            ok(!menu.locked() && !g.valid(),"corrupt axis ignored");
            g.rightY=0;
        }
        pad(a,1,""); menu.apply(a,b,.08);
        pad(a,1,">"); menu.apply(a,b,.08); menu.apply(a,b,.08);
        ok(menu.camera()==org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode.COLORS,"one edge");
        pad(a,1,""); menu.apply(a,b,.08);
        pad(b,2,"<"); menu.apply(a,b,.08);
        ok(menu.keys()==CrewMap.MIRROR,"mirror");
        pad(b,2,""); menu.apply(a,b,.08);
        pad(a,1,"X"); ok(menu.apply(a,b,.08)==CrewSetup.Action.CONFIRM && menu.owners(1,2),"locked");
        pad(a,1,">"); menu.apply(a,b,.08); ok(menu.owners(1,2),"lock stable");
        b.id=3;
        ok(menu.apply(a,b,.08)==CrewSetup.Action.CLEAR && menu.camera()==null && !menu.locked(),"new pad resets");
        pad(a,1,""); menu.apply(a,b,.08);
        pad(a,1,"<"); menu.apply(a,b,.08);
        ok(menu.camera()==org.firstinspires.ftc.teamcode.config.LimelightConfig.Mode.APRILTAG,"wrap to tags");
        pad(a,1,""); menu.apply(a,b,.08);
        pad(a,1,"X"); menu.apply(a,b,.08);
        pad(b,3,"B"); ok(menu.apply(a,b,.08)==CrewSetup.Action.CLEAR,"operator cancellation in INIT");
        boolean rejected=false;
        try {new CrewMap(Key.X,Key.RB,Key.LB,Key.X,Key.Y);}
        catch (IllegalArgumentException expected) {rejected=true;}
        ok(rejected,"wrong driver control");
        rejected=false;
        try {new CrewMap(Key.LB,Key.RB,Key.RB,Key.X,Key.Y);}
        catch (IllegalArgumentException expected) {rejected=true;}
        ok(rejected,"duplicate map");
    }
    static void drive() {
        for (CrewMap keys:new CrewMap[]{CrewMap.STANDARD,CrewMap.MIRROR}) {
            DuoTest r=new DuoTest(keys,null);
            String rb=keys.drive==Key.RB?"R":"L",lt=keys.drive==Key.RB?"T":"P";
            r.hold("RF","RY",12); r.hold("","?",5); r.hold("A","A",8);
            ok(r.writes+r.prepares==0,"no held arm");
            r.start();
            r.hold(rb+"F","",30); ok(r.off(),"stick not centered");
            r.run("",""); r.run(rb,""); r.hold(rb+"H","",6);
            ok(r.off(),"deadband");
            r.hold(rb+"F","",25);
            CoreTest.close(r.power,1,-1,1,-1,0,0,0,0);
            r.run(rb+"F"+lt,"");
            CoreTest.close(r.power,.35,-.35,.35,-.35,0,0,0,0);
            r.run("F",""); ok(r.off(),"deadman");
            r.run("",""); r.run(rb,""); r.run(rb+"F","");
            ok(r.run(rb+"F","B").manualDisarm && r.off(),"operator B");
            r.hold(rb+"F","",10); ok(r.off(),"B latches neutral");
            r.close();
        }
    }
    static void inventory() {
        DuoTest r=new DuoTest();
        r.start();
        ok(r.run("","R").reason.equals("RECOUNT") && r.off(),"unknown load");
        r.start();
        r.count(4);
        ok(r.run("","R").reason.equals("FULL") && r.off(),"full");
        r.start(); r.count(0);
        r.idle(15); r.run("",">");
        ok(!r.control.lastStatus().exact,"editing invalidates old total");
        r.idle(1); r.count(0);
        r.detections=ColorDetections.decode(new double[]{7602,1,1,1,.55,.45,.12,.98},r.now,null);
        r.run("R",""); r.hold("RF","R",20);
        ok(r.power[0]>0 && r.power[4]==-1 && r.control.lastStatus().attempts==1,"collect while driving");
        r.detections=null;
        r.idle(50);
        ok(!r.control.lastStatus().exact && r.control.lastStatus().high==4 &&
                r.control.lastStatus().collected==0 && r.off(),"lost image is not entry");
        r.count(1); ok(r.control.lastStatus().collected==0,"count not an entry");
        r.run("","L"); ok(r.power[4]==1 && !r.control.lastStatus().exact,"reverse invalidates");
        r.close();
        r=new DuoTest(new CrewMap(Key.LB,Key.X,Key.Y,Key.RB,Key.LB),null);
        r.start(); r.count(0);
        r.run("","X"); ok(r.power[4]==-1,"remapped intake");
        r.hold("","X",210); ok(r.off(),"intake limit");
        r.close();
        r=new DuoTest(CrewMap.STANDARD,Role.INTAKE);
        r.start(); r.count(0); r.run("","R");
        ok(r.off() && r.control.lastStatus().attempts==0,"no intake at name");
        r.close();
        r=new DuoTest(CrewMap.STANDARD,Role.FL);
        r.run("",""); ok(r.prepares==0 && r.writes==0,"drive missing");
        r.close();
    }
    static void mentorOnly() {
        DuoTest r=new DuoTest();
        r.start(); r.count(2);
        r.hold("","UY",8);
        ok(r.off() && r.homes+r.opens==0,"operator alone");
        r.close();
        r=new DuoTest(); r.mentor();
        ok(r.run("A","YX").manual==Command.Manual.OPEN && r.opens==1,"X fresh");
        r.hold("A","YX",40); r.hold("A","Y",5); r.hold("A","YX",4);
        ok(r.opens==1 && r.homes==2 && r.control.lastStatus().feedAttempts==1,"no held reopen");
        r.run("",""); r.idle(4); r.run("A","");
        ok(r.run("A","Y").reason.equals("CHECK_BALL_COUNT") && r.off(),"recount after gate");
        r.close();
        r=new DuoTest(); r.mentor(); r.run("A","YX"); r.stop=true;
        ok(r.run("A","YX").halt && r.opens==1 && r.homes==1 && r.off(),"STOP no new gate command");
        r.close();
        r=new DuoTest(); r.mentor();
        r.run("A","YX"); r.run("B","YX");
        ok(r.off() && r.homes==2 && r.opens==1,"manual cancel from open");
        r.close();
        r=new DuoTest(); r.mentor(); r.run("","Y"); r.hold("A","YX",50);
        ok(r.off() && r.opens==0,"lost first consent");
        r.close();
    }
    static void breaks() {
        for (String loss:new String[]{"?","S","!","N"}) for (int side=1;side<=2;side++) {
            DuoTest r=new DuoTest(); r.start(); r.run("R",""); r.hold("RF","",15);
            ok(r.run(side==1?loss:"RF",side==2?loss:"").halt && r.off(),"owner loss "+loss);
            ok(r.run("RF","").halt,"no recovery after gamepad change");
            r.close();
        }
        for (int index=0;index<=7;index++) for (int fault=0;fault<2;fault++) {
            DuoTest r=new DuoTest(); r.start(); r.run("R",""); r.hold("RF","",10);
            r.vetoAt=r.writes+index; r.injectB=fault==1;
            ok(r.run("RF","").manualVeto && r.off(),"mid-vector veto "+index);
            r.hold("RF","",30);
            ok(r.off(),"re-arm required");
            r.close();
            r=new DuoTest(); r.mentor();
            r.vetoAt=r.writes+index; r.injectB=fault==1;
            ok(r.run("A","YX").manualVeto && r.off() && r.opens==0,"veto before opening "+index);
            r.close();
        }
        DuoTest r=new DuoTest(); r.start(); r.run("R",""); r.hold("RF","",5);
        r.detachAt=r.writes+3;
        ok(r.run("RF","").halt && r.off(),"disconnect in setPower loop");
        r.close();
        r=new DuoTest(); r.start(); r.run("R",""); r.hold("RF","",5); r.link=false;
        ok(r.run("RF","").halt && r.off(),"radio");
        r.close();
        r=new DuoTest(); r.start(); r.run("R",""); r.hold("RF","",5); r.now+=121;
        ok(r.run("RF","").halt && r.off(),"scheduler stall");
        r.close();
        r=new DuoTest(); r.start(); r.run("R","");
        while(r.now<119500) r.run("RF","");
        ok(!r.off() && r.run("RF","").halt && r.off(),"deadline margin 119.5 s");
        r.close();
    }
    static void random() {
        Random gen=new Random(20261227);
        for (int trial=0;trial<80;trial++) {
            DuoTest r=new DuoTest(); r.start(); r.count(gen.nextInt(5));
            for (int n=0;n<900;n++) {
                if (n%60==0) {r.idle(2); r.run("A","A"); r.idle(2);}
                String one=STATES[gen.nextInt(STATES.length)], two=STATES[gen.nextInt(STATES.length)];
                Command c=r.run(one,two);
                ok(!c.halt,"unhandled sequence "+c.reason+" "+trial+" "+n);
            }
            r.close();
        }
    }
    public static void main(String[] args) {
        select(); drive(); inventory(); mentorOnly(); breaks(); random();
        System.out.println("DuoTest PASS checks="+Rig.checks+" randomTicks=72000 seed=20261227");
    }
}

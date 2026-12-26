package tests;

import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import java.util.Arrays;
import static tests.Rig.ok;

/** Full session with a recording sink. Servo positions below are commands only. */
public final class ManualTest implements OutputGuard.Check,OutputGuard.Sink,Session.Source {
    private final Profile p=Profile.namedManual();
    private final Ports ports=new Ports(p,(r,n)->n.equals("frontRight") ? null : Rig.device(n));
    private final Controller controller=new Controller(Mode.MANUAL,ports,Profile.Plan.HOLD,0);
    private final OutputGuard guard=new OutputGuard(ports,this,this,false,null,false);
    private final Session session=new Session(this,controller,guard);
    private final double[] power=new double[8];
    private int opens,homes,prepares,writes,vetoAt=-1,vetoPrepare=-1;
    private boolean live=true,deny,failMotor;
    private long now;
    private Inputs in;
    @Override public long nowMs() { return now; }
    @Override public boolean allowed() { return live; }
    @Override public boolean permits(Command c) { return !deny && vetoAt!=writes && vetoPrepare!=prepares; }
    @Override public Inputs read(long t) { return in; }
    @Override public void release() { ok(off(),"closed with power"); }
    @Override public void prepare(Role r,boolean velocity) {
        ok(!velocity && r!=Role.SPINNER,"wrong manual motor mode");
        prepares++;
    }
    @Override public void motor(Role r,double value,boolean velocity) {
        ok(!velocity && r!=Role.SPINNER,"unexpected write");
        if (failMotor && r==Role.RIGHT && value!=0) throw new IllegalStateException("test");
        power[r.ordinal()]=value;
        writes++;
    }
    @Override public void position(double v) {
        ok(live && !in.stop && in.link,"servo during stop");
        if (v==.85) homes++;
        else {
            ok(v==.30 && in.driver.y && in.driver.x,"unsolicited gate");
            ok(power[5]==-.85 && power[6]==-.85*.85,"not both rollers");
            for (int i=0;i<5;i++) ok(power[i]==0,"base or intake during feed");
            opens++;
        }
    }
    boolean off() { for(double v:power) if(v!=0) return false; return true; }
    Command step(String keys) {
        in=new Inputs();
        Inputs.Pad g=in.driver;
        in.link=!keys.contains("!"); in.stop=keys.contains("#");
        g.linked=!keys.contains("?"); g.id=keys.contains("2")?2:1;
        g.forward=keys.contains("F")?1:0;
        g.lt=keys.contains("T")?1:0;
        g.rb=keys.contains("R"); g.lb=keys.contains("L");
        g.x=keys.contains("X"); g.y=keys.contains("Y");
        g.a=keys.contains("A"); g.b=keys.contains("B"); g.up=keys.contains("U");
        Command c=session.tick(now);
        if (c.halt || !c.authorized || g.b) ok(off(),"cancel or stop");
        now+=20;
        return c;
    }
    void hold(String keys,int count) { for(int i=0;i<count;i++) step(keys); }
    void unlock() { step(""); step("A"); step(""); step("U"); step(""); }
    void start() {
        hold("ARYX",4);
        ok(prepares+writes+homes+opens==0,"buttons held during START");
        unlock();
        ok(prepares==7 && homes==1 && opens==0 && off(),"separate UP closes once");
    }
    void spin() { hold("Y",30); ok(power[5]<0 && power[6]<0,"Y power"); }
    static void drive() {
        ManualTest r=new ManualTest();
        r.step(""); r.step("A"); r.step("");
        for (int tick=1;tick<=25;tick++) {
            r.step("F");
            double v=.04*tick;
            CoreTest.close(r.power,v,-v,v,-v,0,0,0,0);
        }
        r.step("FT");
        CoreTest.close(r.power,.35,-.35,.35,-.35,0,0,0,0);
        r.step("F");
        CoreTest.close(r.power,.39,-.39,.39,-.39,0,0,0,0);
        r.hold("F",20);
        r.step("FB");
        ok(r.off() && r.homes+r.opens==0,"cancel full drive without gate");
        r.session.close();
    }
    static void controls() {
        ManualTest r=new ManualTest();
        r.step(""); r.step("A"); r.hold("U",20); r.step("");
        ok(r.homes==0 && r.off(),"A or held UP moved gate");
        r.step("RF"); ok(r.power[4]<0 && r.homes==0,"drive and collect without gate");
        r.step("U"); r.hold("U",5); r.step(""); r.hold("YX",45);
        ok(r.off() && r.homes+r.opens==0,"UP without neutral or unconfirmed shot");
        r.step(""); r.step("U"); r.step(""); r.spin(); r.step("B");
        r.step(""); r.step("A"); r.step(""); r.hold("Y",30);
        ok(r.off() && r.homes==1 && r.opens==0,"cancel resets gate permission");
        r.session.close();
        r=new ManualTest();
        r.start(); r.step("RF");
        ok(r.power[0]>0 && r.power[1]<0 && r.power[4]==-1,"drive and collect");
        r.step("RL"); r.step("R"); ok(r.off(),"conflicting intake latched");
        r.step(""); r.step("L"); ok(r.power[4]==1,"reverse");
        r.step("R"); ok(r.off(),"direction reversal needs release");
        r.step(""); r.hold("R",210); ok(r.off(),"intake timeout");
        r.step(""); r.step("X"); r.hold("YX",40); ok(r.opens==0,"X before Y");
        r.step(""); r.hold("YX",40); ok(r.opens==0,"early X was queued");
        r.step("Y"); r.step("YX");
        ok(r.opens==1,"fresh X");
        r.hold("YX",55);
        ok(r.opens==1 && r.homes==2,"bounded stroke");
        r.step("Y"); r.step("YX"); ok(r.opens==1,"repeat while Y held");
        r.step(""); r.spin(); r.step("YX"); r.step("B");
        ok(r.opens==2 && r.homes==3 && r.off(),"B closes active gate");
        r.step(""); r.step("R"); ok(r.off(),"B requires fresh A");
        r.unlock(); r.spin(); r.step("YX"); r.step("YF");
        ok(r.off() && r.opens==3 && r.homes==5,"stick cancels the stroke");
        r.step(""); r.spin(); r.step("YR"); ok(r.off(),"intake conflicts with Y");
        r.step(""); r.hold("Y",410); r.step("YX");
        ok(r.off() && r.opens==3,"spin timeout");
        r.session.close();
    }
    static void faults() {
        for (double invalid:new double[]{1.01,-1.01,Double.NaN,Double.POSITIVE_INFINITY}) {
            ManualTest trial=new ManualTest();
            trial.step(""); trial.step("A"); trial.step(""); trial.hold("F",25);
            Command bad=new Command(trial.now);
            bad.authorized=true; bad.expiresMs=trial.now+20; bad.wheels[0]=invalid;
            trial.guard.apply(bad);
            ok(trial.guard.latched() && trial.off(),"invalid wheel command "+invalid);
            trial.session.close();
        }
        for (int i=1;i<=7;i++) {
            ManualTest init=new ManualTest();
            init.vetoPrepare=i;
            ok(init.step("").halt && init.prepares==i && init.guard.latched(),"partial setup "+i);
            init.vetoPrepare=-1;
            ok(init.step("A").halt && init.homes==0 && init.off(),"no reset after partial setup");
        }
        for (String fault:Arrays.asList("!","#","?","2","gap","live")) {
            ManualTest r=new ManualTest(); r.start(); r.spin(); r.step("YX");
            if (fault.equals("gap")) r.now+=160;
            if (fault.equals("live")) r.live=false;
            ok(r.step(fault).halt && r.off(),"fault "+fault);
            r.session.close();
            ok(r.homes==1 && r.opens==1,"no extra servo after "+fault);
        }
        for (int offset=0;offset<=7;offset++) {
            ManualTest r=new ManualTest(); r.start(); r.spin();
            r.vetoAt=r.writes+offset;
            Command c=r.step("YX");
            ok(c.manualVeto && r.opens==0 && r.off(),"live veto "+offset);
            r.hold("YX",40);
            ok(r.opens==0 && r.off(),"no rearm under held keys");
            r.step(""); r.step("Y"); ok(r.off(),"no rearm without A after live veto");
            r.unlock(); r.spin(); r.step("YX");
            ok(r.opens==1,"fresh attempt");
            r.deny=true; r.step("YX"); ok(r.homes==3 && r.off(),"close on live release");
            r.session.close();
        }
        ManualTest r=new ManualTest(); r.start(); r.failMotor=true;
        ok(r.step("Y").halt && r.off() && r.opens==0,"partial roller write");
        r=new ManualTest(); r.start(); r.step("R");
        Command injected=new Command(r.now);
        injected.authorized=true; injected.expiresMs=r.now+20;
        injected.manual=Command.Manual.OPEN; injected.mech.gate=.30;
        r.guard.apply(injected);
        ok(r.guard.latched() && r.opens==0 && r.off(),"unsolicited opening");
        r=new ManualTest(); r.start(); r.spin(); r.step("YX");
        Command mix=new Command(r.now);
        mix.authorized=true; mix.expiresMs=r.now+20; mix.wheels[0]=.1; mix.mech.gate=.85;
        r.guard.apply(mix);
        ok(r.guard.latched() && r.homes==1 && r.off(),"no simultaneous gate and chassis");
    }
    static void limits() {
        ManualTest r=new ManualTest(); r.start();
        while (r.now<118800) r.step("");
        r.spin(); r.step("YX");
        ok(r.opens==0 && !r.off(),"no room for a gate stroke");
        while (r.now<119500) r.step("Y");
        Command c=r.step("Y");
        ok(c.halt && r.off() && r.homes==1 && r.opens==0,"manual cutoff");
        int writes=r.writes;
        while (r.now<=120020) r.step("ARYX");
        ok(r.off() && r.writes==writes && r.opens==0,"manual was restarted");
        r.session.close();
    }
    public static void main(String[] args) {
        drive(); controls(); faults(); limits();
        System.out.println("ManualTest PASS checks="+Rig.checks);
    }
}

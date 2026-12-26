package tests;

import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import static tests.Rig.ok;

/** Deterministic changes DURING one vector, not only between control ticks. */
public final class BoundaryTest implements OutputGuard.Check, OutputGuard.Sink {
    final Profile p=Profile.namedDuo();
    final Ports ports=new Ports(p,(r,name)->name.equals("frontRight") ? null : Rig.device(name));
    final Controller control=new Controller(Controller.Mode.DUO,ports,Profile.Plan.HOLD,0);
    final OutputGuard guard=new OutputGuard(ports,this,this,false,null);
    final Inputs in=new Inputs();
    final double[] power=new double[Role.values().length];
    long now,issued,change;
    int hook=-1,place,calls,lateMotors,latePositions,open,homes;
    boolean lost;
    BoundaryTest() {
        in.link=in.driver.linked=in.observer.linked=true;
        in.driver.id=7; in.observer.id=9;
        tick();
        in.driver.a=in.observer.a=true; tick();
        in.driver.a=in.observer.a=false; tick();
        ok(!guard.latched() && control.crew().owners(in.driver,in.observer),"Duo start");
    }
    public long nowMs() { return now; }
    private void delay(int point) {
        if (place==point && ++calls==hook) {
            now+=change;
            if (change==0) lost=true;
        }
    }
    public boolean allowed() {
        delay(0);
        return !lost;
    }
    public boolean permits(Command c) { delay(1); return true; }
    public boolean permitsDuo(Command c) {
        delay(2);
        return control.crew().permits(in.driver,in.observer,c);
    }
    public void prepare(Role r,boolean velocity) { ok(!velocity,"manual"); }
    public void motor(Role r,double amount,boolean velocity) {
        if (amount!=0 && invalid()) lateMotors++;
        power[r.ordinal()]=amount;
    }
    public void position(double amount) {
        if (invalid()) latePositions++;
        if (amount==Profile.MANUAL_OPEN) open++;
        if (amount==Profile.MANUAL_HOME) homes++;
    }
    boolean invalid() { return lost || now<issued || now-issued>=p.leaseMs || now>=119500; }
    void tick() { issued=now; guard.apply(control.step(now,in)); now+=20; }
    void drive() {
        in.driver.rb=true; tick();
        in.driver.forward=1; tick();
        ok(power[0]!=0,"moving first");
    }
    void spin() {
        for (int k=0;k<15;k++) tick();
        in.observer.right=true; tick(); in.observer.right=false; tick();
        in.observer.down=true; tick(); in.observer.down=false; tick();
        in.driver.a=true; tick(); in.observer.up=true; tick();
        in.driver.a=in.observer.up=false; tick();
        in.driver.a=true; tick(); in.observer.y=true;
        for (int k=0;k<30;k++) tick();
        ok(homes==1 && open==0 && power[5]!=0,"supervised stroke fixture");
    }
    void check(int point,int call,long delta,boolean servo) {
        if (servo) { spin(); in.observer.x=true; } else drive();
        place=point; calls=0; hook=call; change=delta;
        tick();
        String label=point+"/"+call+"/"+delta+"/"+servo;
        ok(calls>=hook,"hook not reached "+label);
        ok(lateMotors+latePositions==0,"issued after expiry or link loss "+label);
        for (double v:power) ok(v==0,"no residual command "+label);
        ok(guard.latched(),"stop latch "+label);
        ok(open==(servo && call==10 ? 1 : 0),"new stroke after fault "+label);
        guard.stop("CLOSE");
        ok(homes==(servo ? 1 : 0),"no unsolicited restore "+label);
    }
    static void delays() {
        for (boolean servo:new boolean[]{false,true})
            for (int point=0;point<3;point++)
                for (int call=1;call<=(servo?10:9);call++)
                    for (long delta:new long[]{-1,0,90,200}) new BoundaryTest().check(point,call,delta,servo);
    }
    static void shortenedLease() {
        // A camera sample or a phase deadline can expire long before the regular lease.
        for (int point=0;point<3;point++) for (int call=1;call<=9;call++)
            for (long delta:new long[]{11,12,13}) {
                BoundaryTest t=new BoundaryTest();
                t.drive(); t.place=point; t.calls=0; t.hook=call; t.change=delta;
                t.issued=t.now;
                Command c=t.control.step(t.now,t.in);
                c.expiresMs=t.now+12;
                t.guard.apply(c);
                ok(t.guard.latched()==(delta>=12),"short lease threshold");
                ok((t.power[0]==0)==(delta>=12),"zero after short lease");
                t.guard.stop("END");
            }
    }
    static void jitter() {
        for (CrewMap keys:new CrewMap[]{CrewMap.STANDARD,CrewMap.MIRROR}) {
            DuoTest t=new DuoTest(keys,null);
            t.start();
            String drive=keys==CrewMap.STANDARD ? "R" : "L";
            t.run(drive,"");
            for (double noise:new double[]{-.08,-.01,0,.01,.08}) {
                Command c=t.run(drive+"FH","");
                t.in.driver.strafe=noise;
                ok(t.control.crew().permits(t.in.driver,t.in.observer,c),"jitter in unused lateral axis "+noise);
                t.in.driver.forward=-1;
                ok(!t.control.crew().permits(t.in.driver,t.in.observer,c),"reverse");
                t.in.driver.forward=0; t.in.driver.turn=1;
                ok(!t.control.crew().permits(t.in.driver,t.in.observer,c),"right stick cannot sustain left");
            }
            t.close();
        }
    }
    public static void main(String[] args) {
        if (args.length==0 || args[0].equals("jitter")) jitter();
        if (args.length==0 || args[0].equals("delays")) { delays(); shortenedLease(); }
        System.out.println("BoundaryTest PASS checks="+Rig.checks+" faultWindows=228 shortLeases=81 jitter=10");
    }
}

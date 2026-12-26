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
    Command tick() {
        issued=now;
        Command command=control.step(now,in);
        guard.apply(command);
        now+=20;
        return command;
    }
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
        Command blocked=tick();
        String label=point+"/"+call+"/"+delta+"/"+servo;
        ok(calls>=hook,"hook not reached "+label);
        ok(lateMotors+latePositions==0,"issued after expiry or link loss "+label);
        for (double v:power) ok(v==0,"no residual command "+label);
        ok(guard.latched(),"stop latch "+label);
        String kind=delta<0 ? "CLOCK_-1_90" : delta==0 ? "LIVE" : "LEASE_"+delta+"_90";
        ok(blocked.cutDetail.equals(kind+"_"+Math.max(0,call-2)),"cut evidence "+label+" "+blocked.cutDetail);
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
                ok(c.cutDetail.equals(delta<12 ? "" : "LEASE_"+delta+"_12_"+Math.max(0,call-2)),
                        "report the shorter limit");
                t.guard.stop("END");
            }
    }
    static void recordCuts() throws Exception {
        // Time advances at each possible boundary of a seven-motor write vector.
        for (int slot=0;slot<=7;slot++) {
            final int finished=slot;
            DuoTest r=new DuoTest();
            r.start(); r.run("R",""); r.run("RF","");
            int previous=r.writes;
            long now=r.now;
            r.liveClock=()->now+(r.writes>=previous+finished ? 101 : 0);
            Command c=r.run("RF","");
            ok(c.halt && c.quiet() && c.cutDetail.equals("LEASE_101_90_"+slot),"synchronous cut "+slot);
            ok(r.writes==previous+slot+7,"zero attempts count "+slot);
            String reason=slot==7?"STOP_AFTER_WRITE":"STALE_OR_STOP";
            ok(r.guard.reason.equals(reason),"phase "+slot);
            java.io.StringWriter text=new java.io.StringWriter();
            org.firstinspires.ftc.teamcode.core.Recorder log=new org.firstinspires.ftc.teamcode.core.Recorder(4,()->text);
            log.record("SIM","T5","TELEOP",now,20,r.in,c,r.control.lastStatus(),r.guard.reason);
            r.close();
            log.finish("SIM","T5","TELEOP",now+101,r.control.lastStatus(),r.guard.reason,r.guard.zeroFailures);
            ok(log.await(2000) && !log.failed() && log.dropped==0,"cut recorder");
            String[] lines=text.toString().split("\\r?\\n");
            ok(lines.length==3 && lines[1].contains(",HALT_") && lines[1].contains("_CUT_"+c.cutDetail+","+reason+",")
                    && lines[2].contains(",CLOSED,"+reason+",") && !lines[2].contains("_CUT_"),"cut CSV");
        }
    }
    static void prepareCuts() {
        for (int slot=0;slot<=7;slot++) {
            final int completed=slot;
            DuoTest r=new DuoTest();
            r.liveClock=()->r.now+(r.prepares>=completed ? r.p.leaseMs : 0);
            Command c=r.run("","");
            if (!c.halt) c=r.run("A","A");
            if (!c.halt) c=r.run("","");
            ok(c.halt && c.quiet() && r.prepares==slot,"failed init zero "+slot);
            ok(c.cutDetail.equals("LEASE_90_90_"+slot),"init step "+c.cutDetail);
            ok(c.reason.equals(slot==0 ? "STALE_OR_STOP" : "INIT_EXPIRED"),"init reason "+c.reason);
            ok(r.homes+r.opens==0 && r.guard.zeroFailures==0,"no servo on interrupted init");
            r.close();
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
    public static void main(String[] args) throws Exception {
        if (args.length==0 || args[0].equals("jitter")) jitter();
        if (args.length==0 || args[0].equals("delays")) { delays(); shortenedLease(); recordCuts(); prepareCuts(); }
        System.out.println("BoundaryTest PASS checks="+Rig.checks+" faultWindows=228 shortLeases=81 cutLogs=8 initCuts=8 jitter=10");
    }
}

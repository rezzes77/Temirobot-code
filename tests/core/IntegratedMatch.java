package tests;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.Locale;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Plan;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.Controller.Mode;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.Session;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import org.firstinspires.ftc.teamcode.vision.BallChaseController;
import org.firstinspires.ftc.teamcode.vision.BallObservation;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;
import org.firstinspires.ftc.teamcode.vision.CellSelector;
import org.firstinspires.ftc.teamcode.vision.TagPose;
import static tests.Rig.*;

/** Desktop only. Synthetic detections, beams and encoder feedback. Exits do not prove scores. */
public final class IntegratedMatch {
    private enum Run { CYCLE, DRIVER, AUTO_LIMIT, LOST_CELL, STOP }
    private static final long START=4_000_000_007L;
    private static final int STEP=20;
    private final Run run;
    private final Profile p=robot();
    private final Rig rig;
    private final Controller control;
    private final CellSelector cells=new CellSelector(p.camera,p.alliance.name());
    private final BallChaseController chase=new BallChaseController(p.camera);
    private final long start;
    private final int duration, cutoff;
    private int entry=-1, exit=-1, halt=-1, writesAtHalt;
    private boolean loaded, approached, assisted;
    private double x, leftTicks, rightTicks;
    private String reason="";
    private Command previous;

    private IntegratedMatch(Run run) {
        this.run=run;
        boolean auto=run==Run.CYCLE || run==Run.AUTO_LIMIT;
        Mode mode=auto ? Mode.AUTO : Mode.TELEOP;
        Plan plan=auto ? (run==Run.CYCLE ? Plan.CYCLE_PARK : Plan.LEAVE_PARK) : Plan.HOLD;
        start=START+(auto ? 0 : 30_000);
        duration=auto ? 30_000 : 120_000;
        cutoff=duration-p.stopMarginMs;
        loaded=run==Run.CYCLE;
        if (run==Run.AUTO_LIMIT) {
            // Deliberately slow progress so the drive is active right up to the deadline.
            p.lane().power=.015;
            p.lane().travelMs=cutoff;
        }
        Ports ports=ports(p);
        rig=new Rig(ports,mode,plan);
        rig.traceIo=false;
        // Rig's default controller starts at zero. Bind its fake ports to a real START epoch.
        control=new Controller(mode,ports,plan,start);
        ok(control.blocked().isEmpty(),"blocked "+control.blocked());
    }

    private double wire(Role role) { return rig.power[role.ordinal()]; }
    private int writes() { return rig.writes+rig.positions+rig.prepares; }

    private Inputs sample(int t,int dt) {
        Inputs i=input(start+t);
        double fl=wire(Role.FL), fr=wire(Role.FR);
        x+=(fl+fr)*.5*dt*.1; // simulated straight-line speed at full power is 100 cm/s
        i.xCm=x;
        i.stationary=fl==0 && fr==0;
        Mechanisms.Input m=i.sensors;
        m.leftTps=wire(Role.LEFT);
        m.rightTps=wire(Role.RIGHT);
        leftTicks+=m.leftTps*dt/1000.;
        rightTicks+=m.rightTps*dt/1000.;
        m.leftTicks=(int)Math.round(leftTicks);
        m.rightTicks=(int)Math.round(rightTicks);
        if (entry>=0) {
            m.entry=t-entry<=80;
            if (t-entry>=160) { loaded=true; entry=-1; }
        }
        m.atGate=loaded;
        m.home=!rig.wasOpen;
        m.exit=exit>=0 && t-exit<=80;
        if (rig.mode==Mode.TELEOP) {
            int cycle=t%30_000;
            i.driver.down=t==360; // inspect empty once after a fresh START
            i.driver.right=cycle>=400 && cycle<900;
            i.driver.rb=cycle>=560 && cycle<900;
            i.driver.a=cycle>=920 && cycle<2200;
            i.driver.y=cycle>=1400 && cycle<2200;
            i.driver.x=cycle>=1720 && cycle<1860;
            if (cycle>=3000 && cycle<4000) i.driver.forward=-.5;
            if (cycle>=29_000) i.driver.forward=.5;
            i.stop=run==Run.STOP && t==1720;
        }
        if (run==Run.AUTO_LIMIT) return i;
        // One synthetic frame per two control ticks, reusing its capture timestamp and identity.
        long at=start+t/40*40, seq=t/40+1;
        if (control.pollenMode() || i.driver.right) {
            CameraConfig c=p.camera;
            double range=rig.mode==Mode.AUTO ? 68-x : 52;
            double radius=BallObservation.Kind.POLLEN.diameterCm/2;
            BallObservation ball=new BallObservation(BallObservation.Kind.POLLEN,c.cx,
                    c.cy+c.fy*(c.heightCm-radius)/range,c.fx*radius/range,.95,false);
            i.vision=chase.observe(start+t,1,seq,at,Collections.singletonList(ball));
        } else {
            boolean lost=run==Run.LOST_CELL && t>=1720 && t<1760;
            double offset=i.driver.a && t%30_000<1120 ? -12 : 0;
            TagPose tag=new TagPose(true,34,50,offset,120,28,0,0,0);
            i.vision=cells.observe(start+t,1,seq,at,0,lost ? Collections.emptyList() : Collections.singletonList(tag));
        }
        return i;
    }

    private void observe(int t,Inputs i,Command c) {
        rig.invariant(c,i);
        ok(c.issuedMs==start+t,"clock origin");
        if (!c.halt) ok(c.expiresMs<=start+cutoff && c.expiresMs>c.issuedMs,"invalid lease");
        if (c.afterFeed) cells.invalidate();
        if (c.tracking && i.vision.pollenStable && wire(Role.FL)>0) approached=true;
        if (c.tracking && i.driver.a && wire(Role.FL)<0 && wire(Role.FR)>0) assisted=true;
        if (wire(Role.INTAKE)>0 && entry<0) {
            ok(!loaded && c.tracking && i.vision.intakeRange,"pickup without isolated POLLEN");
            entry=t;
        }
        if (c.mech.feeding && (previous==null || !previous.mech.feeding)) {
            ok(previous!=null && previous.mech.ready,"feed before READY");
            ok(loaded && rig.wasOpen && i.vision.cellStable,"invalid gate opening");
            ok(i.sensors.leftTps==p.mechanisms.leftTarget() && i.sensors.rightTps==p.mechanisms.rightTarget(),
                    "both encoders required");
            loaded=false;
            exit=t;
        }
        if (rig.mode==Mode.TELEOP && t==STEP) ok(!c.mech.exact,"inventory carried across START");
        if (rig.mode==Mode.TELEOP && t==1720) {
            ok(previous.mech.ready && i.driver.x,"expected READY before request");
            if (i.stop) ok(rig.off() && rig.positions==0,"write during STOP");
            if (run==Run.LOST_CELL) ok(!c.tracking && !c.mech.ready && !rig.wasOpen,"fire after target loss");
        }
        if (t==cutoff-1 && (run==Run.DRIVER || run==Run.AUTO_LIMIT)) {
            ok(wire(Role.FL)>0 && !c.halt && c.expiresMs==start+cutoff,"last 1 ms must be live");
        }
    }

    private void trace(Writer csv,int t,Inputs i,Command c) throws IOException {
        Mechanisms.Output m=control.lastStatus();
        String state=i==null ? "CLOSED" : c.halt ? "HALT" : c.state;
        String mechanism=c.halt ? "STOPPED" : m.state;
        if (csv!=null) {
            String sensors=i==null ? ",,," : i.sensors.entry+","+i.sensors.atGate+","+i.sensors.exit+","+i.sensors.home;
            String driver=i==null || rig.mode==Mode.AUTO ? ",,,,,," : i.driver.forward+","+i.driver.down+","
                    +i.driver.right+","+i.driver.rb+","+i.driver.a+","+i.driver.y+","+i.driver.x;
            csv.write(run+","+rig.mode+","+t+","+(start+t)+","+state+","+c.reason+","+mechanism+","
                    +(i==null ? "" : i.vision.status)+","+c.tracking+","+x+","+wire(Role.FL)+","+wire(Role.FR)+","
                    +wire(Role.BL)+","+wire(Role.BR)+","+wire(Role.INTAKE)+","+wire(Role.LEFT)+","
                    +wire(Role.RIGHT)+","+(c.mech.gate==null ? "" : c.mech.gate)+","+sensors+","+m.low+","+m.high+","
                    +m.collected+","+m.released+","+writes()+","+driver+"\n");
        }
        if (i==null) return;
        boolean changed=previous==null || !m.state.equals(previous.mech.state) || !c.state.equals(previous.state);
        boolean pickupStart=c.tracking && "CHASE".equals(i.vision.status) && !previous.tracking;
        boolean driverEvent=run==Run.DRIVER && (t<3000 ? changed : c.afterFeed);
        if (c.halt || run==Run.CYCLE && (changed || pickupStart) || driverEvent
                || t==1720 && run==Run.LOST_CELL || t==cutoff-1 && !rig.off()) {
            System.out.printf(Locale.ROOT,"%s %7.3fs %-9s %-10s %-10s x=%5.1f cm in=%d out=%d %s%n",
                    run,t/1000.,state,mechanism,i.vision.status,x,m.collected,m.released,c.reason);
        }
    }

    private void play(Writer csv) throws IOException {
        Session session=new Session(rig,control,rig.guard);
        int end=run==Run.LOST_CELL || run==Run.STOP ? 2400 : duration+STEP;
        try {
            for (int t=0,last=0;t<=end;) {
                rig.clock=start+t;
                if (halt<0) {
                    rig.provided=sample(t,t-last);
                    Command c=session.tick(rig.clock);
                    observe(t,rig.provided,c);
                    if (c.halt) {
                        halt=t;
                        reason=c.reason;
                        session.close();
                        writesAtHalt=writes();
                    }
                    trace(csv,t,rig.provided,c);
                    previous=c;
                } else {
                    Command c=session.tick(rig.clock);
                    ok(c.halt && c.quiet() && rig.off() && writes()==writesAtHalt,"write after close");
                    trace(csv,t,null,c);
                }
                last=t;
                t=t==cutoff-STEP ? cutoff-1 : t==cutoff-1 ? cutoff : t+STEP;
            }
        } finally { session.close(); }
        Mechanisms.Output m=control.lastStatus();
        ok(rig.off() && !rig.wasOpen && rig.released && rig.guard.zeroFailures==0,"shutdown");
        if (run==Run.CYCLE) {
            ok(approached && halt<cutoff && reason.equals("ROUTE_COMPLETE_CHECK_PARK"),"cycle "+reason);
            ok(Math.abs(x-p.lane().parkCm)<=p.lane().toleranceCm,"park tolerance");
        }
        if (run==Run.DRIVER || run==Run.AUTO_LIMIT)
            ok(halt==cutoff && reason.equals("DEADLINE_OR_GAP"),"deadline "+halt+" "+reason);
        if (run==Run.STOP) ok(halt==1720 && reason.equals("STOP"),"STOP");
        if (run==Run.LOST_CELL) ok(halt<0 && !rig.wasOpen,"unexpected halt or queued fire");
        if (rig.mode==Mode.TELEOP) ok(assisted,"no assisted turn");
        int shots=run==Run.CYCLE ? 2 : run==Run.DRIVER ? 4 : 0;
        int pickups=run==Run.AUTO_LIMIT ? 0 : run==Run.DRIVER ? 4 : 1;
        ok(m.collected==pickups && m.released==shots && rig.opens==shots,"unexpected count "+run);
        if (end>duration) System.out.printf(Locale.ROOT,"%s %.3fs outputs off through %.3fs, writes after halt=0%n",
                run,duration/1000.,end/1000.);
    }

    public static void main(String[] args) throws IOException {
        try (Writer csv=args.length==0 ? null : Files.newBufferedWriter(Paths.get(args[0]),
                StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW)) {
            if (csv!=null) csv.write("run,phase,ms,clock_ms,state,reason,mechanism,vision,tracking,x_cm,fl,fr,bl,br,"
                    +"intake,left_tps,right_tps,gate_write,entry,at_gate,exit,home,low,high,collected,released,writes,"
                    +"forward,dpad_down,dpad_right,rb,a,y,x\n");
            for (Run run:Run.values()) new IntegratedMatch(run).play(csv);
        }
        System.out.println("IntegratedMatch PASS AUTO=30000ms TELEOP=120000ms scenarios="+Run.values().length+" checks="+checks);
    }
}

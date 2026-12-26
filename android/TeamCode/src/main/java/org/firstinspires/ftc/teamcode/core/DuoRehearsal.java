package org.firstinspires.ftc.teamcode.core;

import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;

/**
 * Practice the inputs to Duo without looking up any hardware. Only numbers and
 * labels leave this class. No Session, OutputGuard, sinks, camera or file access.
 */
public final class DuoRehearsal {
    private final Profile profile=Profile.namedDuo();
    private final CrewSetup setup=new CrewSetup();
    private Controller controller;
    private Command last;
    private boolean running;
    private long lastTick=-1, until=-1;
    private String recent="";
    private int confirmed, peakWheel;

    public void select(Inputs input) {
        if (running) return;
        setup.apply(input.driver,input.observer,profile.deadband);
    }

    public void start(long initAnchor) {
        if (running) return;
        running=true;
        if (!setup.locked()) {
            stop(initAnchor,"NO_INIT_LOCK");
            return;
        }
        // Only the primary name for each role exists on this imaginary, fully fitted rig.
        Ports ports=new Ports(profile,(role,name)->role==Role.SPINNER ||
                !profile.pins.get(role).name.equals(name) ? null :
                new Ports.Device(role,null,-1,"SIM."+role));
        controller=new Controller(Controller.Mode.DUO,ports,Profile.Plan.HOLD,initAnchor,setup.keys());
    }

    public void sample(long now,Inputs input) {
        if (!running || halted()) return;
        if (input.stop) { stop(now,"STOP"); return; }
        if (!setup.owners(input.driver.id,input.observer.id)) { stop(now,"PAD_CHANGED"); return; }
        if (!input.link) { stop(now,"LINK"); return; }
        if (!input.driver.valid() || !input.observer.valid()) { stop(now,"INVALID_PAD"); return; }
        if (now==lastTick) return;
        lastTick=now;
        Command c=controller.step(now,input);
        c.simulated=true;
        last=c;
        if (c.halt) return;
        if ("COUNT_CONFIRMED".equals(c.reason)) confirmed++;
        if (c.manualDisarm || c.manual==Command.Manual.HOME || c.manual==Command.Manual.OPEN ||
                c.reason.endsWith("_LIMIT") || "COUNT_CONFIRMED".equals(c.reason)
                || "DOWN_TO_CONFIRM".equals(c.reason) || "RELEASE_X".equals(c.reason)) {
            recent=c.reason;
            until=now+1400;
        }
        double max=0;
        for (double wheel:c.wheels) max=Math.max(max,Math.abs(wheel));
        peakWheel=Math.max(peakWheel,(int)Math.round(100*max));
    }

    public void stop(long now,String reason) {
        if (halted()) return;
        running=true;
        last=new Command(now).stop(reason);
        last.simulated=true;
        until=-1;
    }

    public int marginMs() { return profile.stopMarginMs; }
    public double deadband() { return profile.deadband; }
    public String selection() { return setup.message(); }
    public String cameraLabel() { return setup.camera()==null?"OFF":setup.camera().name(); }
    public CrewMap keys() { return setup.keys(); }
    public boolean started() { return running; }
    public boolean halted() { return last!=null && last.halt; }
    public String state() { return halted()?"STOP":last==null?"WAIT":last.state; }
    public String reason() { return last==null?"":last.reason; }
    public String event(long now) { return now<until && !halted()?recent:""; }
    public double left() { return last==null?0:last.wheels[0]; }
    public double right() { return last==null?0:last.wheels[1]; }
    public int peakWheelPercent() { return peakWheel; }
    public double intake() { return last==null?0:last.mech.intake; }
    public String action() { return last==null?"NONE":last.manual.name(); }
    public boolean gatePermitted() { return !halted() && controller!=null && controller.manualGateEnabled(); }
    public int confirmations() { return confirmed; }
    public int proposed() { return controller==null?0:controller.crew().proposedTotal(); }
    public String load() {
        if (controller==null || halted()) return "UNKNOWN";
        Mechanisms.Output m=controller.lastStatus();
        return m.low+".."+m.high+" "+m.source;
    }
    public int attempts() { return controller==null?0:controller.lastStatus().attempts; }
    public int requests() { return controller==null?0:controller.lastStatus().feedAttempts; }
}

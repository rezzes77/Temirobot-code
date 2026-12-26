package org.firstinspires.ftc.teamcode.opmode;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import org.firstinspires.ftc.robotcore.internal.network.NetworkConnectionHandler;
import org.firstinspires.ftc.teamcode.core.DuoRehearsal;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.hardware.Pads;

/** Two real controllers, virtual mechanism responses. Never looks up a hardware device. */
@TeleOp(name="Temirobot DuoCheck", group="Diagnostics")
public final class DuoCheck extends ReadOnlyMode {
    private final DuoRehearsal sim=new DuoRehearsal();
    private final Inputs in=new Inputs();
    private final Pads.Reader primary=new Pads.Reader(), secondary=new Pads.Reader();
    private long previous=-1;

    @Override int prepareScreen() { return sim.marginMs(); }
    private void readPads() {
        primary.read(gamepad1,in.driver);
        secondary.read(gamepad2,in.observer);
    }
    @Override void beforeStart() {
        long now=nowMs();
        if (previous>=0 && now>=previous && now-previous<5) return;
        previous=now;
        readPads();
        sim.select(in);
    }
    @Override void afterStart(long start) {
        previous=-1;
        sim.start(start);
    }
    @Override void handleInput() {
        long now=nowMs();
        if (sim.halted() || (previous>=0 && now>=previous && now-previous<5)) return;
        previous=now;
        readPads();
        in.stop=isStopRequested();
        in.link=NetworkConnectionHandler.getInstance().isPeerConnected();
        sim.sample(now,in);
    }
    private void showPad(String name,Inputs.Pad pad) {
        String status=!pad.valid()?"INVALID":pad.crewNeutral(sim.deadband())?"NEUTRAL":
                pad.stickPress?"STICK PRESS":pad.touchPress?"TOUCHPAD":"INPUT";
        telemetry.addData(name+" id / X Y / LT RT","%d %s %+.2f %+.2f / %.2f %.2f",
                pad.id,status,-pad.strafe,-pad.forward,pad.lt,pad.rt);
        if (Math.abs(pad.turn)>sim.deadband() || !(Math.abs(pad.rightY)<=sim.deadband()))
            telemetry.addData(name+" right X Y","%+.2f %+.2f",-pad.turn,pad.rightY);
    }
    @Override void report() {
        telemetry.addLine("SIM ONLY | No motors, servo, camera or sensors");
        telemetry.addLine(sim.keys().guide());
        if (sim.halted()) {
            telemetry.addData("SIM STOP",sim.reason());
            telemetry.addLine("Restart INIT for another practice.");
            return;
        }
        showPad("GP1",in.driver);
        showPad("GP2",in.observer);
        if (!sim.started()) {
            telemetry.addData("SIM setup",sim.selection());
            telemetry.addLine("GP2 L/R keys | GP1 X lock | B reset");
            telemetry.addData("GP1 L/R camera label only",sim.cameraLabel());
            telemetry.addLine("START > release both > both A > release");
            return;
        }
        telemetry.addData("SIM",sim.state()+" / "+sim.reason());
        String event=sim.event(nowMs());
        if (!event.isEmpty()) telemetry.addData("Recent",event);
        telemetry.addData("SIM wheels L/R | peak","%+.2f %+.2f | %d%%",sim.left(),sim.right(),sim.peakWheelPercent());
        telemetry.addData("SIM in | action | home","%+.2f | %s | %s",sim.intake(),sim.action(),
                sim.gatePermitted()?"requested":"locked");
        telemetry.addData("SIM GP2 L/R DOWN",sim.proposed()+" | "+sim.load());
        telemetry.addData("SIM counts / intakes / strokes","%d / %d / %d",
                sim.confirmations(),sim.attempts(),sim.requests());
        telemetry.addLine("Left stick X drive, Y turn | B cancel | STOP end");
    }
    @Override void release() { sim.stop(nowMs(),"END"); }
}

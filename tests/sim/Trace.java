package tests.sim;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.PoseEstimator;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Point;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Intent;
import org.firstinspires.ftc.teamcode.vision.AprilTagLocalization;
import tests.sim.Journal.Event;
import static tests.sim.Arena.*;

/** Version 1: all lengths mm, angles tenths of a degree, times ms. Delta updates only for balls.
 * Only generated IDs, finite numbers and enum constants are serialized. No arbitrary strings. */
final class Trace implements Match.Monitor {
    private final StringBuilder frames=new StringBuilder(410000);
    private final StringBuilder events=new StringBuilder(6000);
    private final long[] previous=new long[TOTAL];
    private int last=-1,count;
    Trace() { Arrays.fill(previous,Long.MIN_VALUE); }
    static int mm(double value) {
        check(Double.isFinite(value) && Math.abs(value)<100000,"nonfinite trace");
        return (int)Math.round(value*10);
    }
    private static int angle(double value) { return mm(Math.toDegrees(value)); }
    private static int bit(boolean value) { return value?1:0; }

    @Override public void record(int t,Event event,int who,int value) {
        check(t>=last,"out of order");
        last=t;
        if (events.length()>0) events.append(',');
        events.append('[').append(t).append(',').append(event.ordinal()).append(',').append(who).append(',')
            .append(value).append(']');
    }

    private void robots(Field f) {
        for (Robot b:f.robots) {
            if (b.id>0) frames.append(',');
            frames.append('[').append(mm(b.pose.x)).append(',').append(mm(b.pose.y)).append(',').append(angle(b.pose.heading))
                .append(',').append(b.state.ordinal()).append(',').append(b.intent.ordinal())
                .append(',').append(b.pollen).append(',').append(b.size)
                .append(',').append(b.load.low()).append(',').append(b.load.high()).append(',').append(bit(b.load.exact()))
                .append(',').append(mm(b.v)).append(',').append(angle(b.w))
                .append(',').append(b.attempts).append(',').append(b.hits).append(',').append(b.picks)
                .append(',').append(b.tries).append(',').append(b.flowers).append(',').append(bit(b.blocked)).append(']');
        }
    }
    private void hives(Field f) {
        for (Hive h:f.hives) {
            if (h.side>0) frames.append(',');
            frames.append('[').append(h.tips).append(',').append(h.count).append(',').append(h.group()).append(',')
                .append(bit(h.moving())).append(',').append(5-h.fromReserve).append(']');
        }
    }
    private void scores(Field f) {
        for (int i=0;i<2;i++) {
            if (i>0) frames.append(',');
            Score s=f.score(i);
            frames.append('[').append(s.total).append(',').append(s.auto).append(',').append(s.tele)
                .append(',').append(s.leave).append(',').append(s.autoPark).append(',').append(s.telePark)
                .append(',').append(s.autoTips).append(',').append(s.teleTips).append(',').append(s.cell)
                .append(',').append(s.owned).append(',').append(s.bottom).append(',').append(s.garden)
                .append(',').append(s.credit).append(']');
        }
    }
    private void sensors(Match m,int t) {
        AutoPilot a=m.auto;
        PoseEstimator e=a.estimate;
        Pose2 p=e.pose();
        if (p==null) frames.append("-1,-1,0,-1,-1,-1");
        else frames.append(mm(p.x)).append(',').append(mm(p.y)).append(',').append(angle(p.heading))
            .append(',').append(mm(e.sigmaCm())).append(',').append(angle(e.sigmaYawRad())).append(',').append(mm(a.endError));
        VirtualCamera c=m.camera;
        AprilTagLocalization.Cluster h=c.cluster;
        frames.append(',').append(e.status().ordinal()).append(',').append(e.timestamp())
            .append(',').append(c.status.ordinal()).append(',').append(c.at())
            .append(',').append(h==null?-1:h.first).append(',').append(h==null?0:h.mask)
            .append(',').append(h==null?0:Math.round(h.confidence*100))
            .append(',').append(h==null?0:h.state.ordinal()).append(',').append(a.planner.stage().ordinal())
            .append(',').append(a.planner.reason().ordinal()).append(',').append(a.planner.index())
            .append(',').append(a.planner.offers()).append(',').append(a.attempts)
            .append(',').append(bit(m.s.fault(m.s.fault,t))).append(",[");
        for (int i=0;i<c.count();i++) {
            int[] o=c.target(i);
            if (i>0) frames.append(',');
            frames.append('[').append(o[0]).append(',').append(o[1]).append(',').append(o[2]).append(',')
                .append(o[3]).append(',').append(o[4]).append(']');
        }
        frames.append(']');
    }
    private void balls(Field f) {
        boolean first=true;
        for (Piece b:f.balls) {
            int x=mm(b.x),y=mm(b.y),z=mm(b.z);
            // Collision-free packing: place 3, owner+1 3, layer 4, x,y 13 each, z 12.
            check(b.owner>=-1 && b.owner<=3 && b.layer<16 && x>=-500 && x<7500
                    && y>=-500 && y<7500 && z>=0 && z<4096,"trace shape");
            long q=(((((((long)b.place.ordinal()<<3)|(b.owner+1))<<4|b.layer)<<13)|(x+500))<<13)|(y+500);
            q=(q<<12)|z;
            if (q==previous[b.id]) continue;
            previous[b.id]=q;
            if (!first) frames.append(',');
            first=false;
            frames.append('[').append(b.id).append(',').append(b.place.ordinal()).append(',').append(b.owner)
                .append(',').append(b.layer).append(',').append(x).append(',').append(y).append(',').append(z).append(']');
        }
    }
    @Override public void sample(Match m,int t) {
        if (count++>0) frames.append(',');
        frames.append('[').append(t).append(",[");
        robots(m.field); frames.append("],[");
        hives(m.field); frames.append("],[");
        scores(m.field); frames.append("],[");
        sensors(m,t); frames.append("],[");
        balls(m.field); frames.append("]]");
    }
    private static void names(StringBuilder out,String key,Enum<?>[] entries) {
        out.append('"').append(key).append("\":[");
        for (int i=0;i<entries.length;i++) {
            if (i>0) out.append(',');
            out.append('"').append(entries[i].name()).append('"');
        }
        out.append(']');
    }
    private static void point(StringBuilder out,Point p) {
        out.append('[').append(mm(p.x)).append(',').append(mm(p.y)).append(',').append(mm(p.radius)).append(']');
    }
    String json(Match m) {
        MatchSuite.contract(m);
        check(count>=791 && m.complete,"incomplete trace");
        Scenario s=m.s;
        StringBuilder out=new StringBuilder(frames.length()+events.length()+3500);
        out.append("{\"format\":\"TEMIROBOT_1\",\"model\":").append(Scenario.REVISION)
            .append(",\"seed\":").append(s.seed).append(",\"side\":\"").append(team(s.side))
            .append("\",\"kind\":\"").append(s.kind).append("\",\"profile\":\"").append(s.profile)
            .append("\",\"variant\":\"").append(s.variant).append("\",\"fault\":\"").append(s.fault)
            .append("\",\"main\":").append(s.main).append(",\"names\":{");
        names(out,"event",Event.values()); out.append(',');
        names(out,"state",Robot.State.values()); out.append(',');
        names(out,"intent",Intent.values()); out.append(',');
        names(out,"place",Piece.Place.values()); out.append(',');
        names(out,"camera",VirtualCamera.Status.values()); out.append(',');
        names(out,"cluster",AprilTagLocalization.State.values()); out.append(',');
        names(out,"estimate",PoseEstimator.Status.values()); out.append(',');
        names(out,"stage",AutonomousManager.Stage.values()); out.append(',');
        names(out,"reason",AutonomousManager.Reason.values()); out.append(',');
        names(out,"fault",Scenario.Fault.values());
        out.append("},\"route\":[");
        for (int i=0;i<m.auto.course.length();i++) { point(out,m.auto.course.waypoint(i)); out.append(','); }
        point(out,m.auto.course.park);
        out.append("],\"result\":{\"trace\":\"").append(Long.toHexString(m.digest)).append("\",\"stopMs\":")
            .append(m.auto.endedAt).append(",\"autoPark\":").append(m.field.robots[s.main].parkAuto)
            .append(",\"telePark\":").append(m.field.robots[s.main].parkTele)
            .append(",\"maxErrorMm\":").append(m.auto.measurements==0?-1:mm(m.auto.maxError)).append(",\"rp\":[")
            .append(m.rp[0]).append(',').append(m.rp[1]).append("],\"playoff\":\"")
            .append(m.playoff==null?"":m.playoff.name()).append("\",\"audits\":").append(m.field.checks)
            .append("},\"events\":[").append(events).append("],\"frames\":[").append(frames).append("]}");
        return out.toString();
    }
    static String generate(Scenario s) {
        Trace trace=new Trace();
        return trace.json(new Match(s,trace).run());
    }
}

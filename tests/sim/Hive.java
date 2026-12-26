package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.Scoreboard;
import tests.sim.Journal.Event;
import static tests.sim.Arena.*;

/** A synthetic bistable load threshold. Reversal and damper contact are separate instants.
 * The threshold is not a FIRST constant and is never an input to the season rules engine. */
final class Hive {
    final int side;
    final Piece[] cell=new Piece[16];
    private final Random r;
    final double threshold,nectarUnits;
    int tips,count,swappedAt=-1,contactAt=-1,fromReserve;
    double units;
    Hive(int side,Scenario s) {
        this.side=side; r=s.stream(20+side);
        nectarUnits=1.04+.19*r.nextDouble();
        threshold=4.55+1.6*r.nextDouble()+(s.variant==Scenario.Variant.TIGHT?1.25:s.variant==Scenario.Variant.LOOSE?-.6:0);
        check(3*nectarUnits<threshold,"preload stable");
    }
    double x() { return hiveX(side); }
    double y() { return hiveY(side,tips); }
    int group() { return cluster(side,tips); }
    boolean moving() { return contactAt>=0; }
    void enter(Piece b) {
        check(count<cell.length && !moving(),"entry during reversal");
        b.set(Piece.Place.CELL,side,x(),y(),115);
        b.layer=count; cell[count++]=b;
        units+=b.type.nectar()?nectarUnits:1;
    }
    void load(int ms,Piece b,Journal log) {
        enter(b);
        if (units>=threshold) {
            swappedAt=ms+500+MS*r.nextInt(6);
            contactAt=swappedAt+MS*(1+r.nextInt(3));
            log.record(ms,Event.TIP_PENDING,side+4,group());
        }
    }
    boolean evolve(int ms,Scoreboard board,Journal log) {
        if (!moving() || ms<contactAt) return false;
        boolean tip=board.tip(team(side),ms,ms>=swappedAt,ms>=contactAt);
        check(tip,"incomplete TIP");
        for (int i=0;i<count;i++) {
            double angle=(r.nextDouble()-.5)*2.35;
            double speed=68+85*r.nextDouble(), dir=side==0?-1:1;
            cell[i].fall(ms,x()+dir*12,y()+(r.nextDouble()-.5)*27,82,
                dir*speed*Math.cos(angle),speed*Math.sin(angle));
            cell[i]=null;
        }
        units=0; count=0; contactAt=swappedAt=-1; tips++;
        log.record(ms,Event.TIP,side+4,tips);
        return true;
    }
    boolean eligible(int ms) {
        return BioBuzz.humanEntry(team(side),side==0 ? BioBuzz.Element.RED_NECTAR:BioBuzz.Element.BLUE_NECTAR,
            tips,fromReserve,false,ms,true,true,true);
    }
}

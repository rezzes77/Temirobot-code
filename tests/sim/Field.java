package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import org.firstinspires.ftc.teamcode.rules.Scoreboard;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import tests.sim.Journal.Event;
import tests.sim.Piece.Place;
import static tests.sim.Arena.*;

/** The only owner of transfers between containers. All 56 identities are conserved.
 * No Android imports, USB, physical commands or real mechanism constants. */
final class Field {
    final Scenario s;
    final Robot[] robots=new Robot[4];
    final Piece[] balls=new Piece[TOTAL];
    final Flower[] flowers=new Flower[4];
    final Hive[] hives=new Hive[2];
    final Journal log;
    final Scoreboard board=new Scoreboard();
    private final Score[] cache=new Score[2];
    private final Random[] play=new Random[4],pick=new Random[4];
    private final Random spill;
    private final double braking;
    private final int[] nextReserve={40100,40600},garden=new int[2];
    private boolean moving,dirty=true;
    int moves,checks,transferCount,transits;

    Field(Scenario s,Journal log) {
        this.s=s; this.log=log; spill=s.stream(91);
        braking=(74+s.stream(92).nextDouble()*45)*(s.variant==Scenario.Variant.SLICK?.62:1);
        for (int i=0;i<TOTAL;i++) balls[i]=new Piece(i);
        int k=0;
        for (int i=0;i<4;i++) {
            Robot bot=robots[i]=new Robot(s,i);
            play[i]=s.stream(30+i); pick[i]=s.stream(40+i);
            for (int j=0;j<BioBuzz.PRELOAD;j++) bot.stow(balls[k++]);
            bot.reconcile();
        }
        for (int i=0;i<4;i++) {
            Flower f=flowers[i]=new Flower(i);
            for (int j=0;j<BioBuzz.FLOWER_START;j++) f.add(balls[k++]);
        }
        for (int i=0;i<2;i++) for (int j=0;j<BioBuzz.GARDEN_START;j++)
            balls[k++].loose(flip(i,3.55+j*7.11),flip(i,3.55));
        for (int i=0;i<2;i++) {
            Hive h=hives[i]=new Hive(i,s);
            for (int j=0;j<BioBuzz.CELL_START;j++) h.enter(balls[k++]);
            for (int j=0;j<BioBuzz.RESERVE;j++) {
                Piece b=balls[k++];
                b.set(Place.RESERVE,i,flip(i,-12),flip(i,MID+10*(j-2)),b.r);
                b.layer=j;
            }
        }
        check(k==TOTAL,"initial field");
        audit();
    }
    void human(int t) {
        if (!MatchTimer.allowsMotion(t,false)) return;
        for (int side=0;side<2;side++) {
            Hive h=hives[side];
            if (t<nextReserve[side] || !h.eligible(t)) continue;
            // Introduce at first contact with the LZ tile. Wait for a free spot.
            Piece reserve=balls[BioBuzz.POLLEN+side*BioBuzz.NECTAR_PER_SIDE+BioBuzz.CELL_START+h.fromReserve];
            check(reserve.place==Place.RESERVE && reserve.owner==side,"reserve");
            nextReserve[side]=t+800;
            for (int j=0;j<10;j++) {
                double x=flip(side,j<5?7:20), y=flip(side,LZ_CENTER+(j%5-2)*11);
                boolean free=true;
                for (Robot bot:robots) if (bot.pose.to(x,y)<ROBOT_R+reserve.r+1) free=false;
                for (Piece b:balls) if ((b.place==Place.FLOOR || b.place==Place.ROLL)
                        && sq(x-b.x)+sq(y-b.y)<sq(reserve.r+b.r+.2)) free=false;
                if (!free) continue;
                check(lz(side,x,y,0),"human release");
                reserve.loose(x,y); h.fromReserve++;
                nextReserve[side]=t+2400;
                log.record(t,Event.RESERVE,side+4,reserve.id);
                dirty=true; transferCount++;
                break;
            }
        }
    }
    private boolean collectible(Piece b) {
        return b.place==Place.FLOOR || (b.place==Place.FLOWER && flowers[b.owner].bottom()==b);
    }
    boolean available(Robot bot,Piece b,int t) {
        return b!=null && collectible(b) && bot.load.hasRoom()
            && BioBuzz.next(team(bot.side),b.type,bot.size,!bot.load.exact(),false,t<MatchTimer.AUTO_MS,
                b.x<MID?Alliance.RED:Alliance.BLUE)==BioBuzz.Control.OK;
    }
    boolean collect(Robot bot,Piece b,int t,boolean missingPulse) {
        check(MatchTimer.allowsMotion(t,false) && available(bot,b,t) && bot.pose.to(b.x,b.y)<=34
            && bot.stationary(),"unsafe simulated entry");
        log.record(t,Event.ATTEMPT,bot.id,b.id); bot.tries++;
        bot.load.reserve();
        if (pick[bot.id].nextDouble()>.74+.24*bot.skill) {
            bot.load.unknown("NO_PULSE");
            log.record(t,Event.EMPTY,bot.id,b.id);
            return false;
        }
        if (b.place==Place.FLOWER) check(flowers[b.owner].remove(t)==b,"wrong layer");
        bot.stow(b);
        dirty=true; transferCount++;
        if (missingPulse) {
            bot.load.unknown("ENTRY_LOST");
            log.record(t,Event.UNKNOWN,bot.id,b.id);
            return false;
        }
        bot.load.entered(); bot.picks++;
        log.record(t,Event.PICK,bot.id,b.id);
        return true;
    }
    void flower(Robot bot,Flower f,int t) {
        check(bot.size>bot.pollen && bot.stationary() && f.room() && bot.pose.to(FX[f.index],FY[f.index])<=34,
            "unsafe flower entry");
        Piece b=bot.depart(true);
        check(BioBuzz.flowerInteraction(b.type,BioBuzz.Move.ENTER_TOP,t),"early nectar");
        transferCount++; dirty=true;
        if (play[bot.id].nextDouble()<.58+.38*bot.skill) {
            f.add(b); bot.flowers++;
            log.record(t,Event.FLOWER,bot.id,f.index);
        } else {
            b.fall(t,FX[f.index],FY[f.index],55,35*(spill.nextDouble()-.5),45*(spill.nextDouble()-.5));
            moving=true;
            log.record(t,Event.MISS,bot.id,b.id);
        }
    }
    void transfer(Robot bot,int t,boolean stableView) {
        Hive h=hives[bot.side];
        check(MatchTimer.allowsMotion(t,t<MatchTimer.AUTO_MS) && bot.stationary() && !h.moving()
            && bot.pollen>0 && bot.load.exact() && BioBuzz.legalHiveAction(true,true),"unsafe transfer");
        Random r=play[bot.id];
        Piece b=bot.depart(false);
        b.set(Place.TRANSIT,bot.side,bot.pose.x,bot.pose.y,24);
        b.start=t; b.duration=MS*(5+r.nextInt(5)); b.cellAtStart=h.group();
        b.fromRobot=bot.id; b.x0=b.x; b.y0=b.y;
        // Terminal plane dispersion is an experimental hypothesis. No launch speed, spin or actuator angle.
        double sigma=7+14*(1-bot.skill)+.036*bot.pose.to(h.x(),h.y())+(stableView?0:3.5);
        double u=sigma*r.nextGaussian(),v=sigma*.8*r.nextGaussian();
        b.inside=Math.abs(u)+b.r<=25.4 && Math.abs(v)+b.r<=17.8;
        b.tx=clamp(h.x()+u,b.r,SIZE-b.r); b.ty=clamp(h.y()+v,b.r,SIZE-b.r);
        moving=true; dirty=true; transits++; transferCount++;
        log.record(t,Event.TRANSFER,bot.id,b.id);
    }
    private void flight(Piece b,int t) {
        double f=clamp((double)(t-b.start)/b.duration,0,1);
        b.x=b.x0+(b.tx-b.x0)*f; b.y=b.y0+(b.ty-b.y0)*f;
        b.z=24+115*f+4*68*f*(1-f);
        if (f<1) return;
        transits--;
        Hive h=hives[b.owner];
        if (b.inside && h.group()==b.cellAtStart && !h.moving()) {
            h.load(t,b,log); robots[b.fromRobot].hits++;
            log.record(t,Event.HIT,b.fromRobot,b.id);
        } else {
            log.record(t,Event.MISS,b.fromRobot,b.id);
            b.fall(t,b.x,b.y,b.z,(b.owner==0?-1:1)*(40+spill.nextDouble()*105),180*(spill.nextDouble()-.5));
        }
        dirty=true; transferCount++;
    }
    void evolve(int t) {
        // Damper is evaluated before another arrival at the same instant.
        for (Hive h:hives) if (h.evolve(t,board,log)) { moving=dirty=true; transferCount++; }
        if (!moving) return;
        dirty=true;
        for (Piece b:balls) {
            if (b.place==Place.TRANSIT) flight(b,t);
            else if ((b.place==Place.FALL || b.place==Place.ROLL) && t>b.start) b.settle(braking);
        }
        moving=false;
        for (Piece b:balls) {
            if (b.place==Place.ROLL) {
                for (Piece other:balls) if (other.place==Place.FLOOR || (other.place==Place.ROLL && b.id<other.id))
                    b.repulse(other);
            }
            if (b.moving()) moving=true;
        }
    }
    boolean unsettled() { return moving || hives[0].moving() || hives[1].moving(); }

    void assess(int t) {
        check(t==MatchTimer.AUTO_MS || t==MatchTimer.END_MS,"assessment time");
        dirty=true;
        for (Robot bot:robots) {
            Alliance side=team(bot.side),zone=bot.parked()?side:Alliance.UNKNOWN;
            if (t==MatchTimer.AUTO_MS) {
                bot.leave=bot.movedAuto && !wall(bot.pose); bot.parkAuto=bot.movedAuto && bot.parked();
                board.endAuto(side,bot.slot,bot.movedAuto,wall(bot.pose),zone);
                log.record(t,Event.AUTO_ASSESSED,bot.id,(bot.leave?BioBuzz.LEAVE:0)+(bot.parkAuto?BioBuzz.PARK:0));
            } else {
                boolean moved=bot.movedTele || bot.movedAuto;
                bot.parkTele=moved && bot.parked();
                board.endTeleOp(side,bot.slot,moved,zone);
                log.record(t,Event.TELE_ASSESSED,bot.id,bot.parkTele?BioBuzz.PARK:0);
            }
        }
    }
    private void refresh() {
        garden[0]=garden[1]=0;
        for (Piece b:balls) if (b.place==Place.FLOOR || b.place==Place.ROLL) {
            for (int i=0;i<2;i++) if (garden(i,b.x,b.y,b.r)) garden[i]++;
        }
        for (int i=0;i<2;i++) board.field(team(i),hives[i].count,garden[i]);
        for (Flower f:flowers) board.flower(f.index,f.scoring());
        cache[0]=board.score(Alliance.RED); cache[1]=board.score(Alliance.BLUE);
        dirty=false;
    }
    Score score(int side) {
        if (dirty) refresh();
        return cache[side];
    }
    void finalizeScores() {
        check(!unsettled() && transits==0,"still moving");
        audit(); refresh(); board.finish();
        cache[0]=board.score(Alliance.RED); cache[1]=board.score(Alliance.BLUE);
        for (int i=0;i<2;i++) check(cache[i].tips==hives[i].tips,"TIP count");
    }

    private long mark(long set,Piece b,Place place,int owner) {
        check(b!=null && b.place==place && b.owner==owner && balls[b.id]==b,"piece owner");
        long bit=1L<<b.id;
        check((set&bit)==0,"duplicate");
        return set|bit;
    }
    void audit() {
        long seen=0;
        for (Robot bot:robots) {
            int pollen=0;
            check(bot.size>=0 && bot.size<=4 && bot.size>=bot.load.low() && bot.size<=bot.load.high(),"control bounds");
            for (int i=0;i<bot.size;i++) {
                Piece b=bot.cargo[i];
                seen=mark(seen,b,Place.CARGO,bot.id);
                if (b.type==Element.POLLEN) pollen++;
                else check(b.type.owner()==team(bot.side),"opponent nectar");
            }
            check(pollen==bot.pollen && safeCenter(bot.pose.x,bot.pose.y),"robot invariant");
            for (Robot a:robots) if (a.id<bot.id)
                check(sq(a.pose.x-bot.pose.x)+sq(a.pose.y-bot.pose.y)>=sq(2*ROBOT_R),"overlap");
        }
        for (Flower f:flowers) for (int i=0;i<f.size;i++) seen=mark(seen,f.pieces[i],Place.FLOWER,f.index);
        for (Hive h:hives) for (int i=0;i<h.count;i++) seen=mark(seen,h.cell[i],Place.CELL,h.side);
        int red=0,blue=0,passing=0;
        for (Piece b:balls) {
            check(Double.isFinite(b.x+b.y+b.z) && b.z>=b.r,"ball pose");
            if (b.place==Place.RESERVE) {
                check(b.type.owner()==team(b.owner),"reserve side");
                seen=mark(seen,b,Place.RESERVE,b.owner);
                if (b.owner==0) red++; else blue++;
            } else if (b.place==Place.TRANSIT) {
                seen=mark(seen,b,Place.TRANSIT,robots[b.fromRobot].side); passing++;
            } else if (b.place==Place.FLOOR || b.place==Place.ROLL || b.place==Place.FALL) {
                check(b.x>=b.r && b.x<=SIZE-b.r && b.y>=b.r && b.y<=SIZE-b.r,"floor bound");
                seen=mark(seen,b,b.place,-1);
            }
        }
        check(red+hives[0].fromReserve==BioBuzz.RESERVE && blue+hives[1].fromReserve==BioBuzz.RESERVE,"reserve quota");
        check(seen==(1L<<TOTAL)-1 && passing==transits,"missing piece");
        checks++;
    }
}

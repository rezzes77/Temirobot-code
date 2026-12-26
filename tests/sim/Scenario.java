package tests.sim;

import java.util.Random;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Course;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import static tests.sim.Arena.*;

/** One serializable experiment key. No global random state: each domain has its own stream. */
final class Scenario {
    static final int REVISION=1;
    enum Fault { NONE, CAMERA, STALE, IMU, ENCODER, JAM, BLOCKED, CANCEL, ACK, DRIVER, SLIP, ENTRY, SCALE }
    enum Variant { BASE, DIM, SLICK, TIGHT, LOOSE, SLOW_PARTNER, HIVE_ONLY, DRIVE_ONLY }
    final int seed, side, main;
    final Profile profile;
    final Kind kind;
    final Fault fault;
    final Variant variant;
    Scenario(int seed,int side,Profile profile,Kind kind,Fault fault,Variant variant) {
        if (seed<1 || seed>999999999 || side<0 || side>1 || profile==null || kind==null || fault==null || variant==null)
            throw new IllegalArgumentException("scenario");
        this.seed=seed; this.side=side; this.profile=profile; this.kind=kind; this.fault=fault;
        this.variant=variant; main=2*side;
    }
    Random stream(int channel) {
        long x=(long)seed*0x9e3779b97f4a7c15L+channel*0x6a09e667f3bcc909L;
        x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;
        x=(x^(x>>>27))*0x94d049bb133111ebL;
        return new Random(x^(x>>>31));
    }
    Course course() {
        switch (profile) {
            case CONSERVATIVE: return new Course(team(side),park(main),point(side,63,202,4));
            case BALANCED: return new Course(team(side),park(main),point(side,85,180,4));
            case NAVIGATION: return new Course(team(side),park(main),point(side,58,214,4),
                point(side,89,159,4),point(side,41,166,4),point(side,87,222,4));
            default: return new Course(team(side),park(main));
        }
    }
    boolean fault(Fault f,int t) {
        if (fault!=f) return false;
        switch (f) {
            case CAMERA: case STALE: return (t>=600 && t<28000) || (t>=58000 && t<84000);
            case IMU: return t>=600 && t<4300;
            case ENCODER: return t>=600 && t<30000;
            case BLOCKED: return t>=700 && t<12000;
            case CANCEL: return t>=1100 && t<30000;
            case JAM: return t>=300 && t<5300;
            case SLIP: return t>=500 && t<3300;
            case ACK: return t<30000;
            case DRIVER: return t>=78000 && t<158000;
            case ENTRY: return t>=38000 && t<158000;
            case SCALE: return t<30000;
            default: return false;
        }
    }
    @Override public String toString() {
        return seed+"/"+team(side)+"/"+profile+"/"+kind+"/"+fault+"/"+variant;
    }
}

package tests.sim;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPOutputStream;
import org.firstinspires.ftc.teamcode.rules.Scoreboard.Score;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import tests.sim.Scenario.Fault;
import tests.sim.Scenario.Variant;
import static tests.sim.Arena.*;

/** A paired, seed-indexed benchmark. One compressed record per complete 158 s game.
 * Measurement timestamps are printed separately, so repeated runs can compare decompressed bytes. */
public final class Batch {
    static final int FIRST_SEED=27000000;
    static final String HEADER="seed,side,kind,variant,fault,profile,stage,reason,detour,stopMs,leave,autoPark,telePark,"
        +"offers,autoAttempts,errorMm,maxErrorMm,rmseMm,seen,drop,stable,tries,picks,review,plays,hits,flowers,"
        +"yieldTicks,forced,auto,tele,score,against,mobility,tips,autoTips,cell,bottom,owned,garden,rp,commands,"
        +"audits,settlingMs,trace";
    private final ThreadMXBean thread=ManagementFactory.getThreadMXBean();
    private final long start=System.nanoTime(),cpuStart=cpu();
    private int games;
    private long audits,digest;
    private long cpu() { return thread.isCurrentThreadCpuTimeSupported()?thread.getCurrentThreadCpuTime():-1; }
    private static int bit(boolean value) { return value?1:0; }
    static String row(Match m) {
        Scenario s=m.s;
        Robot b=m.field.robots[s.main];
        Pilot p=m.pilots[s.main];
        AutoPilot a=m.auto;
        Score us=m.field.score(s.side);
        return new StringBuilder(250).append(s.seed).append(',').append(team(s.side)).append(',').append(s.kind)
            .append(',').append(s.variant).append(',').append(s.fault).append(',').append(s.profile)
            .append(',').append(a.planner.stage()).append(',').append(a.planner.reason()).append(',')
            .append(a.planner.detour()==null?"NONE":a.planner.detour().name()).append(',').append(a.endedAt)
            .append(',').append(bit(b.leave)).append(',').append(bit(b.parkAuto)).append(',').append(bit(b.parkTele))
            .append(',').append(a.planner.offers()).append(',').append(a.attempts)
            .append(',').append(a.measurements==0?-1:Math.round(a.endError*10)).append(',').append(a.measurements==0?-1:Math.round(a.maxError*10))
            .append(',').append(a.measurements==0?-1:Math.round(Math.sqrt(a.errorSquares/a.measurements)*10))
            .append(',').append(m.camera.frames).append(',').append(m.camera.dropped).append(',').append(m.camera.stable)
            .append(',').append(b.tries).append(',').append(b.picks).append(',').append(p.reviews())
            .append(',').append(b.attempts).append(',').append(b.hits).append(',').append(b.flowers)
            .append(',').append(b.yieldTicks).append(',').append(bit(p.forced())).append(',').append(us.auto)
            .append(',').append(us.tele).append(',').append(us.total).append(',').append(m.field.score(1-s.side).total)
            .append(',').append(us.mobility).append(',').append(us.tips).append(',').append(us.autoTips)
            .append(',').append(us.cell).append(',').append(us.bottom).append(',').append(us.owned).append(',').append(us.garden)
            .append(',').append(m.rp[s.side]).append(',').append(m.commands).append(',').append(m.field.checks)
            .append(',').append(m.t-org.firstinspires.ftc.teamcode.rules.MatchTimer.END_MS)
            .append(',').append(Long.toHexString(m.digest)).append('\n').toString();
    }
    private void batch(BufferedWriter out,int seeds,Variant v,Fault fault) throws IOException {
        for (int j=0;j<seeds;j++) {
            for (Profile p:Profile.values()) {
                Scenario s=new Scenario(FIRST_SEED+j,j%2,p,(j&2)==0?Kind.QUALIFICATION:Kind.PLAYOFF,fault,v);
                try {
                    Match m=new Match(s,null).run();
                    MatchSuite.contract(m);
                    out.write(row(m));
                    digest=31*digest+m.digest;
                    audits+=m.field.checks; games++;
                } catch (RuntimeException|AssertionError failure) {
                    throw new IllegalStateException("Failed "+s,failure);
                }
            }
            if ((j+1)%1000==0 || j==seeds-1) {
                out.flush();
                Runtime r=Runtime.getRuntime();
                System.out.println("games="+games+" "+v+" "+fault+" seeds="+(j+1)+" wallMs="+(System.nanoTime()-start)/1000000
                    +" heapUsedMiB="+(r.totalMemory()-r.freeMemory())/1048576+" heapLimitMiB="+r.maxMemory()/1048576);
            }
        }
    }
    private void run(Path path,boolean full) throws IOException {
        try (BufferedWriter out=new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(new BufferedOutputStream(
                Files.newOutputStream(path,StandardOpenOption.CREATE_NEW)),32768),StandardCharsets.US_ASCII))) {
            out.write(HEADER); out.write('\n');
            batch(out,full?12000:16,Variant.BASE,Fault.NONE);
            for (Variant v:Variant.values()) if (v!=Variant.BASE) batch(out,full?1200:4,v,Fault.NONE);
            for (Fault f:Fault.values()) if (f!=Fault.NONE) batch(out,full?200:4,Variant.BASE,f);
        }
        check(games==(full?91200:368),"missing runs");
        long cpuMs=cpuStart<0?-1:(cpu()-cpuStart)/1000000;
        System.out.println("Batch PASS games="+games+" distinctSeeds="+(full?12000:16)
            +" identityChecks="+audits+" wallMs="+(System.nanoTime()-start)/1000000
            +" mainThreadCpuMs="+cpuMs+" digest="+Long.toHexString(digest)+" gzipBytes="+Files.size(path));
    }
    public static void main(String[] args) throws IOException {
        if (args.length!=2 || !(args[0].equals("full") || args[0].equals("quick")))
            throw new IllegalArgumentException("Batch full|quick NEW_OUTPUT.csv.gz");
        new Batch().run(Paths.get(args[1]),args[0].equals("full"));
    }
}

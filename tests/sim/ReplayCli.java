package tests.sim;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import org.firstinspires.ftc.teamcode.strategy.AutonomousManager.Profile;
import org.firstinspires.ftc.teamcode.strategy.StrategyEngine.Kind;
import tests.sim.Scenario.Fault;
import tests.sim.Scenario.Variant;

/** Exact experiment key used in the batch CSV, command line and desktop. */
public final class ReplayCli {
    static Scenario parse(String[] a) {
        if (a.length!=6 || !a[0].matches("[1-9][0-9]{0,8}") || !(a[1].equals("RED") || a[1].equals("BLUE")))
            throw new IllegalArgumentException("seed RED|BLUE kind profile variant fault");
        return new Scenario(Integer.parseInt(a[0]),a[1].equals("RED")?0:1,Profile.valueOf(a[3]),
            Kind.valueOf(a[2]),Fault.valueOf(a[5]),Variant.valueOf(a[4]));
    }
    public static void main(String[] args) throws IOException {
        if (args.length!=7) throw new IllegalArgumentException(
            "ReplayCli 27000000 RED QUALIFICATION BALANCED BASE NONE NEW_OUTPUT.json");
        String[] key=new String[6];
        System.arraycopy(args,0,key,0,6);
        Scenario s=parse(key);
        byte[] data=Trace.generate(s).getBytes(StandardCharsets.UTF_8);
        try (OutputStream out=Files.newOutputStream(Paths.get(args[6]),StandardOpenOption.CREATE_NEW)) {
            out.write(data);
        }
        System.out.println("Replay "+s+" bytes="+data.length);
    }
}

package tests;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.zip.GZIPInputStream;
import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import org.firstinspires.ftc.teamcode.rules.Scoreboard;
import org.firstinspires.ftc.teamcode.rules.Ranking;
import static org.firstinspires.ftc.teamcode.config.Profile.Alliance.*;

/** Read-only cross-check against published facts. Timings within each phase are NOT reconstructed. */
public final class SeasonOracle {
    private static final String HEADER = "event,id,level,series,color,team1,team2,dq,absent,surrogate,off,"
            + "leave,autoPark,park,autoTips,tipsTele,cell,garden,flowers,flowerPoints,minor,major,credit,"
            + "auto,tele,total,swarm,p1,p2";

    private static void check(boolean v, String why) {
        if (!v) throw new AssertionError(why);
    }

    private static int n(String[] row, int i) {
        int value = Integer.parseInt(row[i]);
        if (value < 0 || value > 10000000) throw new IllegalArgumentException("invalid number");
        return value;
    }
    private static void facts(Scoreboard b, String[] row, Alliance team) {
        for (int i=0; i<2; i++) {
            // Only final achievement bits are in the source. They say nothing about actual trajectories.
            int bit = 1 << i;
            b.endAuto(team,i,true,(n(row,11)&bit)==0,(n(row,12)&bit)!=0?team:UNKNOWN);
            b.endTeleOp(team,i,true,(n(row,13)&bit)!=0?team:UNKNOWN);
        }
        b.field(team,n(row,16),n(row,17));
        b.penalties(team,n(row,20),n(row,21));
    }

    private static void compare(String key, String[] row, Scoreboard.Score s) {
        check(n(row,19)==s.bottom+s.owned,key+" flower");
        check(n(row,22)==s.credit,key+" penalties");
        check(n(row,23)==s.auto && n(row,24)==s.tele && n(row,25)==s.total,key+" total");
        int bonus = Ranking.bonus(s.mobility,s.tips,Ranking.STANDARD);
        check(n(row,26)+n(row,27)+n(row,28)==bonus && n(row,26)==(s.mobility>=Ranking.STANDARD.swarm?1:0)
                && n(row,27)==(s.tips>=Ranking.STANDARD.first?1:0) && n(row,28)==(s.tips>=Ranking.STANDARD.second?1:0),
            key+" bonus flags (no playoff RP awarded)");
    }

    static void verify(String[] red, String[] blue) {
        String key=red[0]+"/"+red[1];
        check(red.length==29 && blue.length==29 && red[4].equals("red") && blue[4].equals("blue"),key);
        for (int col : new int[]{0,1,2,3,18}) check(red[col].equals(blue[col]),key+" pair");
        Scoreboard b=new Scoreboard();
        facts(b,red,RED);
        facts(b,blue,BLUE);
        for (int col=14; col<=15; col++) {
            long phaseTime = col==14 ? 0L : 38000L;
            int r=n(red,col), u=n(blue,col);
            check(r<2001 && u<2001,key+" tip range");
            for (int j=0; j<r; j++) b.tip(RED,phaseTime,true,true);
            for (int j=0; j<u; j++) b.tip(BLUE,phaseTime,true,true);
        }
        String[] flowers=red[18].split("/",-1);
        check(flowers.length==4,key+" volume");
        for (int j=0;j<4;j++) {
            Element[] e=new Element[flowers[j].length()];
            for (int i=0;i<e.length;i++) {
                switch (flowers[j].charAt(i)) {
                    case 'P': e[i]=Element.POLLEN; break;
                    case 'R': e[i]=Element.RED_NECTAR; break;
                    case 'B': e[i]=Element.BLUE_NECTAR; break;
                    default: throw new IllegalArgumentException("unknown element");
                }
            }
            b.flower(j,e);
        }
        b.finish();
        compare(key,red,b.score(RED));
        compare(key,blue,b.score(BLUE));
    }

    public static void main(String[] args) throws Exception {
        int matches = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(Paths.get(args.length==0 ?
                        "data/season/scores.csv.gz" : args[0]))), StandardCharsets.UTF_8))) {
            check(HEADER.equals(reader.readLine()),"score schema");
            String line;
            while ((line=reader.readLine())!=null) {
                String other=reader.readLine();
                check(other!=null,"truncated pair");
                verify(line.split(",",-1),other.split(",",-1));
                matches++;
            }
        }
        check(matches>0,"no data");
        System.out.println("SeasonOracle PASS "+matches+" archived matches, "+(2*matches)+" alliance scores");
    }
}

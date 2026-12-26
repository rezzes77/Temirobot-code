package tests.sim;

import java.util.Random;
import static tests.sim.Arena.check;

/** DL1 cache, deadline, consent, fault injection and independent replays in the desktop model. */
public final class LiveLabTest {
    private static final String H="DL1 STD COLORS\n";
    private static final String ARM=H+"20 1 1 0 0 0 0\n120 0 0 0 0 0 0\n";
    private static final String CONFIRM=ARM+"420 0 128 0 0 0 0\n520 0 0 0 0 0 0\n";
    private static final String ROLL=CONFIRM+"920 16 0 0 0 0 0\n1020 16 16 0 100 0 0\n";
    static final String EXAMPLE=ROLL+"1620 0 0 0 0 0 0\n2020 0 512 0 0 0 0\n2120 0 0 0 0 0 0\n"+
        "2220 0 128 0 0 0 0\n2620 0 0 0 0 0 0\n2820 16 0 0 0 0 0\n3020 16 0 100 0 0 0\n"+
        "3520 16 2 100 0 0 0\n4020 0 0 0 0 0 0\n@ 4400 STOP";
    private static int checks;
    private static void expect(boolean ok) {
        check(ok,"LiveLabTest "+(++checks));
    }
    private static void has(String s,String value) {
        if (!s.contains(value)) throw new AssertionError("missing "+value+" in "+s.substring(0,Math.min(600,s.length())));
        checks++;
    }
    private static void reject(LiveLab.Cursor cursor,String code,boolean review) {
        try {
            if (review) LiveLab.review(code,false);
            else cursor.frame(code);
            throw new AssertionError("accepted "+code.substring(0,Math.min(code.length(),100)));
        } catch (IllegalArgumentException expected) { checks++; }
    }
    private static String once(String code) {
        try (LiveLab.Cursor c=new LiveLab.Cursor()) { return c.frame(code); }
    }
    private static void regression() {
        try (LiveLab.Cursor c=new LiveLab.Cursor()) {
            has(c.frame(H+"@ 0"),"BOTH_PRESS_A");
            has(c.frame(ARM+"@ 400"),"DUO_RUN");
            has(c.frame(CONFIRM+"@ 900"),"\"checks\":1");
            String drive=c.frame(ROLL+"@ 1600");
            has(drive,"\"power\":[1000,-1000,1000,-1000,");
            has(drive,"\"inside\":1");
            has(drive,"\"known\":false");
            expect(c.ticks==80);
            expect(c.frame(ROLL+"@ 1600").equals(drive) && c.ticks==80);
            for (String f:new String[]{"STOP","PAD1","PAD2","LINK","GAP"}) {
                String reason=f.startsWith("PAD")?"PAD_CHANGED":f.equals("GAP")?"DEADLINE_OR_GAP":f;
                String terminal=c.frame(ROLL+"@ 1600 "+f);
                has(terminal,"\"reason\":\""+reason+"\"");
                has(terminal,"\"stopped\":true");
                has(terminal,"\"power\":[0,0,0,0,0,0,0]");
                has(terminal,"\"targets\":[]");
            }
            String delayed=c.frame(ROLL+"1620 8208 0 0 100 0 0\n@ 1920");
            has(delayed,"\"camera\":\"USB\"");
            has(delayed,"\"seen\":-1");
            has(c.frame(ROLL+"1620 8208 0 0 100 0 0\n1940 16 0 0 100 0 0\n@ 2180"),
                "\"camera\":\"COLORS\"");
            String change=ROLL+"1620 16 2 0 100 0 0\n@ 1780";
            expect(c.frame(change).equals(once(change)));
            has(c.frame(change),"\"cancels\":1");
            String moved=ROLL+"@ 1620";
            expect(c.frame(moved).equals(once(moved)));
            // A command appended retroactively after a preview. Rebuild from scratch.
            String late=ROLL+"1200 0 0 0 0 0 0\n@ 1800";
            expect(c.frame(late).equals(once(late)));
            has(c.frame(ROLL+"1620 4112 0 0 100 0 0\n@ 1640"),"RELEASE_STICKS_TOUCH");
            String mismatch=ARM+"420 0 512 0 0 0 0\n520 0 0 0 0 0 0\n820 0 128 0 0 0 0\n@ 1000";
            has(c.frame(mismatch),"\"wrong\":1");
            has(c.frame(mismatch),"\"mismatchMs\":200");
            String trigger=CONFIRM+"920 16 0 0 0 0 0\n1020 16 0 0 100 55 0\n";
            has(c.frame(trigger+"@ 1420"),"\"power\":[350,-350,350,-350");
            has(c.frame(trigger+"1440 16 0 0 100 40 0\n@ 1720"),"\"power\":[350,-350,350,-350");
            has(c.frame(trigger+"1440 16 0 0 100 35 0\n@ 1940"),"\"power\":[1000,-1000,1000,-1000");
            has(c.frame(ROLL.replace("STD COLORS","MIRROR APRILTAG").replace(" 16 "," 32 ")+"@ 1400"),
                "\"mirror\":true");
        }
    }
    private static void invalid() {
        try (LiveLab.Cursor c=new LiveLab.Cursor()) {
            for (String code:new String[]{null,"","DL1","CL1\n@ 0","DL1 STD NONE\n@ 0","DL1 OTHER OFF\n@ 0",
                    H+"@ -20",H+"@ 21",H+"@ 20",H+"@ 0 HOLD",H+"@ 0\n",H+"@ 000 STOP ",
                    H+"@ 0\n@ 0",H+"@ 0\r",H+"@ 0 USB",H+"@ 0 \u0000",ARM+"@ 20",ARM+"@ 120000",
                    ARM+"@ 119500 STOP",ARM+"@ 220 PAD3",H+"40 1 1 0 0 0 0\n@ 120",
                    ARM+"120 0 0 0 0 0 0\n@ 420",ARM+"100 0 0 0 0 0 0\n@ 400",
                    new String(new char[LiveLab.BYTES+1])}) reject(c,code,false);
            for (String value:new String[]{"0 0 0 0 0 0","1 0 0 0 0 0 0","20 0 0 0 0 0",
                    "20 0 0 0 0 0 0 ","20 0 0 NaN 0 0 0","20 0 -1 0 0 0 0","20 0 8192 0 0 0 0",
                    "20 16384 0 0 0 0 0","20 1024 0 0 0 0 0","20 -1 0 0 0 0 0","20 0 0 -101 0 0 0",
                    "20 0 0 0 101 0 0","20 0 0 0 0 -1 0","20 0 0 0 0 0 101","20 0 0 0 0 0 0\n"})
                reject(c,H+value+"\n@ 40",false);
            reject(c,ROLL+"@ 1200",true);
            expect(c.frame(ROLL+"@ 1400").equals(once(ROLL+"@ 1400")));
        }
    }
    private static void deadline() {
        check(LiveLab.LIMIT==119500,"stop margin");
        String end=ROLL+"@ 119500";
        String last=once(end);
        has(last,"DEADLINE_OR_GAP");
        has(last,"\"power\":[0,0,0,0,0,0,0]");
        String review=LiveLab.review(end,false);
        has(review,"\"frames\":[");
        expect(review.split("\"started\":true",-1).length-1==1196);
        expect(review.endsWith(last.substring(last.indexOf("\"frame\":")+8,last.length()-1)+"]}"));
        String csv=LiveLab.review(end,true);
        has(csv,"SIM_LIVE_");
        has(csv,"CLOSED");
        has(csv,"DEADLINE_OR_GAP");
    }
    private static void repeated() {
        Random r=new Random(2612074);
        int[] keys={0,0,0,1,2,4,8,12,48,64,128,256,512,16,32,4096};
        try (LiveLab.Cursor cursor=new LiveLab.Cursor()) {
            for (int n=0;n<80;n++) {
                String body=ARM;
                for (int i=420;i<2420;i+=100) {
                    int a=keys[r.nextInt(keys.length)],b=keys[r.nextInt(keys.length)];
                    if (r.nextInt(5)==0) a|=8192;
                    body+=i+" "+a+" "+b+" "+(r.nextInt(201)-100)+" "+(r.nextInt(201)-100)+
                        " "+r.nextInt(101)+" "+r.nextInt(101)+"\n";
                    String now=body+"@ "+(i+80);
                    expect(cursor.frame(now).equals(once(now)));
                }
            }
        }
    }
    private static void storage() {
        StringBuilder body=new StringBuilder("DL1 MIRROR APRILTAG\n");
        for (int i=20;i<=119500;i+=20)
            body.append(i).append(i%40==0?" 13311 8191 -100 -100 100 100\n":" 13310 8190 -100 -100 100 100\n");
        body.append("@ 119500");
        expect(body.length()<=LiveLab.BYTES);
        has(once(body.toString()),"\"stopped\":true");
    }
    public static void main(String[] args) {
        if (args.length==1 && args[0].equals("demo")) {
            System.out.println(EXAMPLE.replace("\n","\\n"));
            System.out.println(LiveLab.review(EXAMPLE,false));
            System.out.print(LiveLab.review(EXAMPLE,true));
            return;
        }
        regression(); invalid(); deadline(); repeated(); storage();
        System.out.println("LiveLab PASS checks="+checks+" seed=2612074 paired=1600");
    }
    private LiveLabTest() {}
}

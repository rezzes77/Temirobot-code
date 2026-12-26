package tests.sim;

import java.util.Random;
import static tests.sim.Arena.check;

/** These same lessons ship as offline examples and run through the desktop JAR. */
public final class CrewLabTest {
    private CrewLabTest() {}
    private static final String CAM="CL1\nI 512 0\nI 0 0";
    private static final String TAG="CL1\nI 256 0\nI 0 0";
    private static final String START="\nI 4 0\nI 0 0\nS";
    private static final String ARM="\nT 100 1 1 0 0\nT 400 0 0 0 0";
    private static final String EMPTY="\nT 100 0 128 0 0\nT 400 0 0 0 0";
    private static final String GO="\nT 100 16 0 0 0\nT 600 16 16 0 100\nT 400 0 0 0 0";
    private static final String PICK=CAM+START+ARM+EMPTY+GO;
    private static final String ONE="\nT 100 0 512 0 0\nT 100 0 0 0 0\nT 100 0 128 0 0\nT 400 0 0 0 0";
    private static final String CHECKED=PICK+ONE;
    private static final String HOME="\nT 100 1 0 0 0\nT 100 1 64 0 0\nT 400 0 0 0 0";
    private static final String STROKE="\nT 100 1 0 0 0\nT 600 1 8 0 0\nT 100 1 12 0 0\nT 100 1 8 0 0\nT 400 0 0 0 0";
    private static final String MOVE="\nT 100 16 0 0 0\nT 600 16 0 0 100";
    private static final String MIRROR=TAG+"\nI 0 256\nI 0 0"+START+ARM+
            "\nT 100 32 0 0 0\nT 600 2080 0 0 100\nUSB\nT 100 32 0 0 80\nUSB\nT 200 0 0 0 0";
    private static final String[] LESSONS={
        CHECKED+"\nSTOP",
        CAM+START+ARM+"\nT 100 0 16 0 0\nT 400 0 0 0 0"+ARM+MOVE+"\nT 100 16 2 0 100\nT 100 0 0 0 0\nSTOP",
        MIRROR+"\nPAD2",
        CHECKED+HOME+STROKE+"\nSTOP",
        CAM+START+ARM+MOVE+"\nGAP",
        CAM+START+ARM+EMPTY+"\nT 120000 0 0 0 0"
    };

    private static void valid(String code) {
        CrewLab lab=CrewLab.simulate(code);
        check(lab.off() && (lab.controller==null || lab.released),"replay cleanup");
        if (lab.last!=null) check(!lab.last.reason.startsWith("WRITE_"),"bench invariant failed");
    }
    private static void rejected(String code,boolean csv) {
        try {
            if (csv) CrewLab.export(code);
            else CrewLab.render(code);
            throw new AssertionError("accepted invalid practice history");
        } catch (IllegalArgumentException expected) { /* independent reset on next call */ }
    }
    private static void faults() {
        String base=CAM+START+ARM+MOVE;
        String[] input={"STOP","PAD1","PAD2","GAP","LINK","T 120000 16 0 0 100"};
        String[] reasons={"STOP","PAD_CHANGED","PAD_CHANGED","DEADLINE_OR_GAP","LINK","DEADLINE_OR_GAP"};
        for (int i=0;i<input.length;i++) {
            CrewLab l=CrewLab.simulate(base+"\n"+input[i]);
            check(l.stopped && l.released && l.off() && l.last.reason.equals(reasons[i]),"termination "+input[i]);
            if (i==5) check(l.time==120000-l.profile.stopMarginMs && l.bench.bumps>0,"wall/deadline");
            String terminal=l.frames.get(l.frames.size()-1);
            check(terminal.contains("\"targets\":[]") && terminal.contains("\"power\":[0,0,0,0,0,0,0]"),"expired");
        }
        CrewLab camera=CrewLab.simulate(MIRROR);
        String series=String.join(",",camera.frames);
        check(series.contains("\"camera\":\"USB\",\"age\":-1,\"seen\":-1") &&
                series.contains("\"sticker\":\"STABLE\"") && camera.controller.crew().guide().contains("LB drive"),
                "tag loss and recovery");
        CrewLab hold=CrewLab.simulate(CAM+START+ARM+MOVE+"\nUSB");
        check(!hold.stopped && hold.last.wheels[0]==1 && hold.last.wheels[1]==-1,"USB must not steer");
        check(CrewLab.simulate(CAM+START+ARM+"\nT 400 16 0 0 100").last.quiet(),"center first");
        check(CrewLab.simulate(CAM+START+ARM+"\nT 200 16 0 0 0\nT 200 16 0 6 6").last.quiet(),"dead zone");
        check(CrewLab.simulate(CAM+START+ARM+MOVE+"\nT 20 0 2 0 100").last.quiet(),"B stop");
    }
    private static void custody() {
        CrewLab a=CrewLab.simulate(PICK);
        check(a.bench.cargo==1 && !a.last.mech.exact && a.last.mech.attempts==1 && a.last.mech.collected==0,
                "simulated possession is never evidence");
        CrewLab b=CrewLab.simulate(CHECKED);
        check(b.last.mech.exact && b.last.mech.low==1 && b.last.mech.high==1 && b.last.mech.collected==0,
                "operator count");
        CrewLab c=CrewLab.simulate(CHECKED+HOME+STROKE);
        check(c.bench.cargo==0 && c.bench.tray==1 && c.opens==1 && c.homes==2 && c.last.mech.feedAttempts==1
                && !c.last.mech.exact && c.last.mech.released==0,"tray transfer");
        check(CrewLab.simulate(CHECKED+STROKE).opens==0,"blocked gate");
        check(CrewLab.simulate(CHECKED+HOME+"\nT 600 1 8 0 0\nT 100 1 12 0 0").opens==0,"no consent");
        CrewLab reverse=CrewLab.simulate(CHECKED+"\nT 200 0 32 0 0");
        check(reverse.bench.cargo==0 && reverse.bench.tray==0 && !reverse.last.mech.exact,"reverse");
        CrewLab wrong=CrewLab.simulate(CAM+START+ARM+ONE+HOME+STROKE);
        check(wrong.bench.misses==1 && wrong.opens==1 && wrong.bench.tray==0,"wrong manual report");
        check(CrewLab.simulate(CAM+START+ARM+EMPTY+"\nT 5000 0 16 0 0").last.quiet(),"intake timeout");
        check(CrewLab.simulate(CHECKED+HOME+"\nT 100 1 0 0 0\nT 9000 1 8 0 0").last.quiet(),"roller timeout");
    }
    private static void grammar() {
        String base="CL1"+START+"\n";
        for (String tail:new String[]{"S","I 0 0","USB","T 100 0 0 0 -101","T 100 0 0 101 0","T 0 0 0 0 0",
                "T 120020 0 0 0 0","T 21 0 0 0 0","T 40 -1 0 0 0","T 40 0 4096 0 0","T 20 0 0  0 0",
                "T 20 0 0 NaN 0","STOP\nS","STOP ","LINK\nSTOP","", "GAP\nT 20 0 0 0 0"}) rejected(base+tail,false);
        for (String code:new String[]{"","CL1\n","CL1\nS","CL1\nI 4 2\nS","CL1\nI 0 0\nSTOP","CL1\nI 0",
                "CL2","CL1\nI 4096 0","CL1\nI -1 0","CL1\nI 4 0\r\nS","CL1\nI 4 0\nI 2 0\nS"}) rejected(code,false);
        StringBuilder code=new StringBuilder("CL1");
        for (int i=0;i<CrewLab.STEPS;i++) code.append("\nI 0 0");
        valid(code.toString()); rejected(code.append("\nI 0 0").toString(),false);
        rejected(new String(new char[8193]),false);
        rejected(CHECKED,true); rejected("CL1",true);
    }
    private static void scripts() {
        int[] states={0,0,0,0,1,2,4,8,12,16,32,64,128,256,512,1024,2048,1040,2080,48};
        Random r=new Random(6204426);
        for (int k=0;k<512;k++) {
            StringBuilder history=new StringBuilder((k%2==0?CAM:TAG)+START+ARM+EMPTY);
            for (int step=0;step<25;step++) {
                if (r.nextInt(19)==0) history.append("\nUSB");
                else history.append("\nT ").append(20*(1+r.nextInt(15)))
                        .append(' ').append(states[r.nextInt(states.length)])
                        .append(' ').append(states[r.nextInt(states.length)])
                        .append(' ').append(r.nextBoolean()?0:r.nextInt(201)-100)
                        .append(' ').append(r.nextBoolean()?0:r.nextInt(201)-100);
            }
            history.append("\nSTOP");
            CrewLab lab=CrewLab.simulate(history.toString());
            check(lab.last.reason.equals("STOP") && lab.off() && lab.released,"property script "+k);
        }
    }
    public static void main(String[] args) {
        if (args.length==1) {
            if (args[0].equals("lessons")) {
                System.out.print("window.TEMIROBOT_CREW=[");
                for (int i=0;i<LESSONS.length;i++) {
                    if (i>0) System.out.print(',');
                    String code=LESSONS[i];
                    System.out.print("{\"code\":\""+code.replace("\n","\\n")+"\",\"trace\":"+CrewLab.render(code)+"}");
                }
                System.out.print("];\n");
            } else if (args[0].equals("logs")) {
                for (String s:LESSONS) System.out.println(CrewLab.export(s).replace("\r\n","\n").replace("\n","\\n"));
            } else if (args[0].equals("csv")) System.out.print(CrewLab.export(LESSONS[3]));
            else if (args[0].equals("trace")) System.out.println(CrewLab.render(LESSONS[3]));
            else throw new IllegalArgumentException("lessons, trace, csv, logs");
            return;
        }
        for (String s:LESSONS) {
            valid(s);
            check(CrewLab.render(s).equals(CrewLab.render(s)),"non-repeatable lesson");
            String csv=CrewLab.export(s);
            check(csv.contains("SIM_CREW_") && csv.contains(",CLOSED,") && csv.equals(CrewLab.export(s)),"CSV replay");
        }
        grammar(); faults(); custody(); scripts();
        System.out.println("CrewLabTest PASS lessons="+LESSONS.length+" seed=6204426 histories=512 inputs=12800");
    }
}

package tests.sim;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.firstinspires.ftc.teamcode.config.CrewMap;
import org.firstinspires.ftc.teamcode.config.Ports;
import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.core.Command;
import org.firstinspires.ftc.teamcode.core.Controller;
import org.firstinspires.ftc.teamcode.core.CrewSetup;
import org.firstinspires.ftc.teamcode.core.Inputs;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.core.OutputGuard;
import org.firstinspires.ftc.teamcode.core.Recorder;
import org.firstinspires.ftc.teamcode.core.Session;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
import static tests.sim.Arena.check;
import static tests.sim.Trace.mm;

/**
 * Local, stateless step trainer. Recalculate the bounded history in a fresh JVM
 * object on every request. There is no wall-clock control thread or physical I/O.
 * CL1 is a compact text format for synthetic input, never a robot command protocol.
 */
final class CrewLab implements Session.Source,OutputGuard.Sink,OutputGuard.Check {
    static final int BYTES=8192, STEPS=240;
    private static final Pattern NUMBER=Pattern.compile("-?[0-9]{1,6}");
    private static final Pattern IDENT=Pattern.compile("[A-Za-z0-9_ -]{1,72}");
    private static final String PHASE="TELEOP";
    final Profile profile=Profile.namedDuo();
    final CrewSetup setup=new CrewSetup();
    final CrewBench bench=new CrewBench();
    final double[] power=new double[8];
    final List<String> frames=new ArrayList<>();
    private final String run;
    private final StringWriter csv;
    private final Recorder log;
    private Inputs input;
    private Session loop;
    private OutputGuard guard;
    Controller controller;
    Command last;
    int time,opens,homes;
    boolean stopped,released;
    private boolean opened;
    private int one,two,x,y,liveLt=-1,liveRt=-1;
    private String event="";

    CrewLab(String code,boolean export) {
        run=(code.startsWith("DL1 ")?"SIM_LIVE_":"SIM_CREW_")+Integer.toHexString(code.hashCode());
        csv=export?new StringWriter():null;
        log=export?new Recorder(6144,()->csv):null;
        init(0,0);
    }
    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Invalid practice sequence");
    }
    static int number(String token,int low,int high) {
        require(NUMBER.matcher(token).matches());
        int value=Integer.parseInt(token);
        require(value>=low && value<=high);
        return value;
    }
    private static void pad(Pad g,int id,int mask,int horizontal,int vertical) {
        g.id=id; g.linked=id>=0;
        g.a=(mask&1)!=0; g.b=(mask&2)!=0; g.x=(mask&4)!=0; g.y=(mask&8)!=0;
        g.rb=(mask&16)!=0; g.lb=(mask&32)!=0;
        g.up=(mask&64)!=0; g.down=(mask&128)!=0; g.left=(mask&256)!=0; g.right=(mask&512)!=0;
        g.lt=(mask&1024)!=0?1:0; g.rt=(mask&2048)!=0?1:0;
        // DL1 only. An unused control must cancel Duo even on the desktop.
        g.stickPress=(mask&4096)!=0;
        // Same convention as Pads.read, +x to the right and +y up on this virtual stick.
        g.strafe=-horizontal*.01; g.forward=vertical*.01;
    }
    private void init(int a,int b) {
        input=new Inputs();
        pad(input.driver,10,one=a,0,0);
        pad(input.observer,20,two=b,0,0);
        setup.apply(input.driver,input.observer,profile.deadband);
    }
    private void begin() {
        require(loop==null && setup.locked() && setup.owners(10,20));
        Ports p=new Ports(profile,(role,name)->name.equals("frontRight")?null:
                new Ports.Device(role,null,-1,"SIM_"+name));
        controller=new Controller(Controller.Mode.DUO,p,Profile.Plan.HOLD,0,setup.keys());
        check(controller.blocked().isEmpty(),"practice mapping");
        guard=new OutputGuard(p,this,this,false,null,false);
        loop=new Session(this,controller,guard);
        one=two=x=y=0;
        tick(0,"");
    }
    void liveStart(boolean mirror,String camera) {
        if (mirror) { init(0,256); init(0,0); }
        if (!"OFF".equals(camera)) {
            init("COLORS".equals(camera)?512:256,0);
            init(0,0);
        }
        init(4,0);
        init(0,0);
        begin();
    }
    void liveTick(int a,int b,int horizontal,int vertical,int lt,int rt,String fault) {
        require(!stopped && loop!=null);
        event="";
        liveLt=lt; liveRt=rt;
        one=(a&8191)|(lt>=10?1024:0)|(rt>=10?2048:0);
        two=b; x=horizontal; y=vertical;
        bench.usb=(a&8192)==0;
        tick("GAP".equals(fault)?160:20,fault);
    }
    @Override public Inputs read(long now) {
        if (input.link && !input.stop && !input.assignedPadLost) bench.observe(input,time,setup.camera());
        return input;
    }
    @Override public void release() { check(off() && !released,"practice stop"); released=true; }
    @Override public long nowMs() { return time; }
    @Override public boolean allowed() {
        return !input.stop && input.link && !input.assignedPadLost && controller.crew().owners(input.driver,input.observer);
    }
    @Override public boolean permitsDuo(Command c) {
        return controller.crew().permits(input.driver,input.observer,c);
    }
    @Override public void prepare(Role r,boolean velocity) {
        check(!velocity && r.motor() && r!=Role.SPINNER,"practice prepare");
    }
    @Override public void motor(Role r,double value,boolean velocity) {
        check(!velocity && r.motor() && r!=Role.SPINNER && Math.abs(value)<=1,"practice power");
        if (value!=0) {
            check(allowed() && !input.driver.b && !input.observer.b,"practice permission");
            if (r.wheel()) check(setup.keys().drive.held(input.driver) && !input.driver.a,"wheel consent");
            if (r.roller()) check(input.driver.a && setup.keys().spin.held(input.observer),"roller consent");
            if (r==Role.INTAKE) check(value==Profile.MANUAL_IN?setup.keys().collect.held(input.observer):
                    setup.keys().reverse.held(input.observer),"intake consent");
        }
        power[r.ordinal()]=value;
    }
    @Override public void position(double value) {
        check(allowed(),"practice gate");
        if (value==Profile.MANUAL_HOME) { homes++; return; }
        check(value==Profile.MANUAL_OPEN && input.driver.a && setup.keys().spin.held(input.observer)
                && setup.keys().feed.held(input.observer) && power[5]==Profile.MANUAL_LEFT
                && power[6]==Profile.MANUAL_RIGHT && power[4]==0,"feed consent");
        for (int k=0;k<4;k++) check(power[k]==0,"practice feeding in motion");
        opened=true;
        opens++;
    }
    boolean off() {
        for (double p:power) if (p!=0) return false;
        return true;
    }
    private void tick(int dt,String fault) {
        time+=dt;
        input=new Inputs(); input.stop="STOP".equals(fault); input.link=!"LINK".equals(fault);
        pad(input.driver,"PAD1".equals(fault)?-1:10,one,x,y);
        if (liveLt>=0) { input.driver.lt=liveLt/100.; input.driver.rt=liveRt/100.; }
        pad(input.observer,"PAD2".equals(fault)?-1:20,two,0,0);
        input.assignedPadLost=!setup.owners(input.driver.id,input.observer.id);
        opened=false;
        last=loop.tick(time);
        stopped=last.halt;
        if (stopped || !last.authorized || input.driver.b || input.observer.b) check(off(),"practice stop vector");
        if (!stopped && dt>0) bench.advance(power,opened);
        if (last.manualDisarm || last.manualVeto || "COUNT_CONFIRMED".equals(last.reason)
                || "DOWN_TO_CONFIRM".equals(last.reason) || "WAIT_RELEASE_COUNT".equals(last.reason)
                || "GATE_HOME_COMMAND".equals(last.reason) || "GATE_COMMAND".equals(last.reason)
                || last.reason.endsWith("_LIMIT") || "GATE_LOCKED".equals(last.reason)
                || "BUMPERS_CONFLICT".equals(last.reason) || "SPIN_OFF".equals(last.reason)
                || "RELEASE_BUMPERS".equals(last.reason)) event=last.reason;
        if (log!=null) log.record(run,profile.version,PHASE,time,dt,input,last,controller.lastStatus(),"");
    }

    private void step(String line) {
        require(!stopped && !line.isEmpty() && line.length()<=40);
        String[] t=line.split(" ",-1);
        event="";
        if (t[0].equals("I")) {
            require(loop==null && t.length==3);
            init(number(t[1],0,4095),number(t[2],0,4095));
        } else if (line.equals("S")) begin();
        else {
            require(loop!=null);
            if (t[0].equals("T")) {
                require(t.length==6);
                int ticks=number(t[1],20,120000);
                require(ticks%20==0);
                one=number(t[2],0,4095); two=number(t[3],0,4095);
                x=number(t[4],-100,100); y=number(t[5],-100,100);
                for (int left=ticks;left>0 && !stopped;left-=20) tick(20,"");
            } else if (line.equals("USB")) {
                require(setup.camera()!=null);
                bench.usb=!bench.usb;
                tick(20,line);
            } else {
                require(line.equals("STOP") || line.equals("PAD1") || line.equals("PAD2")
                        || line.equals("LINK") || line.equals("GAP"));
                tick(line.equals("GAP")?160:20,line);
            }
        }
        frames.add(snapshot());
    }
    private static String ident(String s) {
        check(s.isEmpty() || IDENT.matcher(s).matches(),"invalid practice text");
        return "\""+s+"\"";
    }
    String snapshot() {
        boolean running=last!=null;
        Mechanisms.Output m=running?controller.lastStatus():null;
        StringBuilder out=new StringBuilder(800);
        out.append("{\"time\":").append(time).append(",\"started\":").append(running)
            .append(",\"locked\":").append(setup.locked()).append(",\"stopped\":").append(stopped)
            .append(",\"mirror\":").append(setup.keys()==CrewMap.MIRROR)
            .append(",\"mode\":").append(ident(setup.camera()==null?"OFF":setup.camera().name()))
            .append(",\"state\":").append(ident(!running?"INIT":stopped?"STOP":last.state))
            .append(",\"reason\":").append(ident(running?last.reason:setup.message()))
            .append(",\"event\":").append(ident(event))
            .append(",\"pads\":[").append(one).append(',').append(two).append(',').append(x).append(',').append(y)
            .append("],\"drive\":").append(running && !stopped && controller.crew().canDrive())
            .append(",\"consent\":").append(running && !stopped && controller.crew().mentorHold())
            .append(",\"gate\":").append(running && !stopped && controller.manualGateEnabled())
            .append(",\"manual\":").append(ident(running?last.manual.name():"NONE"))
            .append(",\"power\":[");
        for (int i=0;i<7;i++) {
            if (i>0) out.append(',');
            out.append((int)Math.round(power[i]*1000));
        }
        out.append("],\"pose\":[").append(mm(bench.center.x)).append(',').append(mm(bench.center.y))
            .append(',').append(mm(Math.toDegrees(bench.center.heading))).append(']')
            .append(",\"inside\":").append(bench.cargo).append(",\"tray\":").append(bench.tray)
            .append(",\"bumps\":").append(bench.bumps).append(",\"overflow\":").append(bench.overfills)
            .append(",\"misses\":").append(bench.misses).append(",\"inZone\":").append(bench.inZone())
            .append(",\"opens\":").append(opens).append(",\"homes\":").append(homes)
            .append(",\"proposed\":").append(running?controller.crew().proposedTotal():0)
            .append(",\"known\":").append(running && m.exact)
            .append(",\"source\":").append(ident(running?m.source:"UNKNOWN"))
            .append(",\"count\":").append(running && m.exact?m.low:-1)
            .append(",\"attempts\":").append(running?m.attempts:0).append(",\"feeds\":").append(running?m.feedAttempts:0)
            .append(",\"usb\":").append(bench.usb)
            .append(",\"camera\":").append(ident(stopped?"CLOSED":bench.camera))
            .append(",\"age\":").append(stopped?-1:input.cameraAgeMs)
            .append(",\"seen\":").append(stopped || input.cameraAgeMs<0?-1:input.colors==null?input.tagCount:input.colors.total)
            .append(",\"sticker\":").append(ident(!stopped && input.sticker!=null?input.sticker.state.name():"NONE"))
            .append(",\"targets\":");
        if (stopped) out.append("[]"); else bench.targets(out);
        out.append(",\"objects\":");
        bench.objects(out);
        return out.append('}').toString();
    }

    private static CrewLab evaluate(String code,boolean export) {
        require(code!=null && code.length()<=BYTES);
        String[] lines=code.split("\n",-1);
        require(lines.length<=STEPS+1 && lines[0].equals("CL1"));
        CrewLab lab=new CrewLab(code,export);
        try {
            lab.frames.add(lab.snapshot());
            for (int j=1;j<lines.length;j++) lab.step(lines[j]);
            require(!export || lab.stopped);
            return lab;
        } finally { lab.finish(); }
    }
    void finish() {
        try {
            if (loop!=null && !released) loop.close();
            if (log!=null && stopped)
                log.finish(run,profile.version,PHASE,time,controller.lastStatus(),last.reason,guard.zeroFailures);
        } finally {
            if (log!=null) log.close();
        }
    }
    static CrewLab simulate(String code) { return evaluate(code,false); }
    static String render(String code) {
        CrewLab lab=simulate(code);
        return "{\"format\":\"CL1\",\"frames\":["+String.join(",",lab.frames)+"]}";
    }
    static String export(String code) {
        return evaluate(code,true).csvText();
    }
    String csvText() {
        try {
            check(released && log.await(2000) && !log.failed() && log.dropped==0,"practice CSV");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted",error);
        }
        return csv.toString();
    }
}

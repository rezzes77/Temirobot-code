package org.firstinspires.ftc.teamcode;

import java.util.Random;
import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;
import static org.firstinspires.ftc.teamcode.BlackBallTracker.*;
import static org.firstinspires.ftc.teamcode.BlackBallController.*;
import static org.firstinspires.ftc.teamcode.BlackBallController.State.*;

public final class BlackBallTest {
    static int checks;
    static void check(boolean value,String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    static final Ball N=new Ball(.01,.78,.18), F=new Ball(-.18,.39,.08),
            R=new Ball(.25,.71,.16), D=new Ball(.61,.41,.09);
    static final Profile PICK=new Profile(false,false,1,0,0,0,0,0);
    static final Profile MOCK=new Profile(true,true,1,160,90,110,60,65);
    static double[] packet(int n,Ball... balls) {
        double[] v={PROTOCOL,n,0,0,0,0,0,0};
        for(int i=0;i<balls.length;i++) {
            Ball b=balls[i]; int j=2+i*3;
            v[j]=b.x; v[j+1]=b.y; v[j+2]=b.d;
        }
        return v;
    }
    static class Mock {
        final Stream camera=new Stream();
        final BlackBallController c;
        long time;
        int seq;
        boolean held,beam,hot,y,stop;
        Mock(Profile profile) { c=new BlackBallController(profile); }
        void input(Frame f) {
            c.tick(time,f,held,stop,y,beam,hot);
            Commands o=c.out;
            check(!o.push || (o.gate && o.spin && y && held),"feed interlock");
            check(!(o.spin || o.gate) || (o.drive==0 && o.turn==0),"stationary during ejection");
            check(!c.terminal() || o.idle(),"nonzero terminal output");
            check(c.cfg.eject || !(o.spin || o.push || o.gate),"collect-only interlock");
            double[] w=new double[4]; wheels(w,o.drive,o.turn);
            for(double v:w) check(Math.abs(v)<=WHEEL_MAX+1e-8,"invalid wheel power");
        }
        void send(int ms,Ball... balls) {
            time+=ms;
            double[] data=packet(++seq,balls);
            input(camera.receive(time,time,Frame.decode(time,20,PIPELINE,balls.length>0,data)));
        }
        void run(int frames,Ball... balls) { for(int i=0;i<frames;i++) send(50,balls); }
        void arm() {
            run(4); held=true; run(1);
            check(c.state==SEARCH,"arm "+c.reason);
        }
        void intake(Ball... balls) {
            arm(); run(4,balls); check(c.state==State.INTAKE,"intake");
            run(1,balls); check(c.out.intake>0 && c.out.drive>0,"intake power");
        }
        void capture() { beam=true; run(3); }
        void authorize() {
            run(1); y=true; run(1);
            check(c.state==PREP_AND_UNBLOCK && c.out.spin && !c.out.gate,"spin first");
        }
    }
    static void packets() {
        check(Frame.decode(0,0,PIPELINE,false,packet(1))!=null,"empty signal");
        check(Frame.decode(0,0,PIPELINE,true,null)==null,"no payload");
        check(Frame.decode(0,0,PIPELINE,true,new double[8])==null,"wrong signature");
        check(Frame.decode(0,0,PIPELINE,false,packet(1,N))==null,"invalid flag");
        check(Frame.decode(0,0,PIPELINE+1,true,packet(1,N))==null,"wrong pipeline");
        check(Frame.decode(0,FRAME_MS+1,PIPELINE,true,packet(1,N))==null,"stale LL");
        check(Frame.decode(0,Double.NaN,PIPELINE,true,packet(1,N))==null,"latency");
        for(int j=0;j<8;j++) {
            double[] bad=packet(1,N,R); bad[j]=Double.NaN;
            check(Frame.decode(0,0,PIPELINE,true,bad)==null,"NaN slot");
        }
        Stream s=new Stream();
        Frame a=Frame.decode(1,0,PIPELINE,true,packet(2,N));
        check(s.receive(1,2,a)==a && s.receive(5,1,a)==null,"LL clock reset");
        check(s.receive(9,4,Frame.decode(9,0,PIPELINE,true,packet(1,N)))==null,"seq reset");
        Mock m=new Mock(PICK); m.arm(); m.run(1,N);
        for(int i=0;i<5;i++) {
            m.time+=50;
            m.input(m.camera.receive(m.time,m.time,Frame.decode(m.time,0,PIPELINE,true,packet(m.seq,N))));
            check(!m.c.tracker.locked,"duplicate confirmed");
        }
        check(m.c.state==FAILSAFE,"frozen camera");
    }
    static void vision() {
        Mock m=new Mock(PICK); m.arm();
        m.run(8); check(m.c.out.turn>0 && m.c.out.drive==0,"scan in place");
        m.run(15); check(m.c.out.turn<0,"alternating scan");
        m.run(2,D,F); check(m.c.state==SEARCH,"debounce");
        m.run(1,F,D); check(m.c.state==APPROACH && m.c.tracker.target.x<0,"turn penalty");
        m.run(1,F,R); check(m.c.out.turn<0 && m.c.tracker.target.x<0,"lock over bigger distractor");
        m.run(1,R); check(m.c.state==APPROACH && m.c.out.idle(),"short drop stops");
        m.run(1,F); check(m.c.state==APPROACH && m.c.out.turn<0,"reacquired");
        m.run(4); check(m.c.state==SEARCH,"loss");
        m.run(3,D); m.run(1,D);
        check(m.c.out.turn>0 && m.c.out.drive==0,"turn only");
        m.held=false; m.run(1); check(m.c.state==FAILSAFE,"release");
        m.held=true; m.run(2); check(m.c.state==FAILSAFE,"latched");
        Mock a=new Mock(PICK); a.arm(); a.run(3,F,N);
        check(a.c.tracker.target!=null && a.c.tracker.target.x>0,"closer candidate");
        Steering k=new Steering();
        check(k.step(.02,1,true,.01)==0,"deadband");
        check(k.step(.9,20,true,.01)<=TURN_SLEW*.01+.0001,"slew");
        double[] w=new double[4]; wheels(w,.2,0);
        check(w[0]>.19 && w[1]<-.19 && w[0]==w[2] && w[1]==w[3],"forward signs");
        wheels(w,0,.2); for(double p:w) check(p>.19,"clockwise signs");
    }
    static void collecting() {
        Mock m=new Mock(PICK); m.intake(N);
        m.run(1); check(m.c.count==0 && m.c.out.drive==0,"no blind creep");
        m.run(11); check(m.c.estimated && m.c.count==1 && m.c.state==DONE,"estimate only");
        m=new Mock(PICK); m.intake(N); m.run(24,N);
        check(m.c.state==JAM_REVERSE && m.c.out.intake<0,"timeout reverse");
        m.run(5); check(m.c.state==SEARCH,"retry");
        m.run(32,N); check(m.c.state==FAILSAFE,"bounded jam retries");
        m=new Mock(MOCK); m.intake(N); m.hot=true; m.run(6,N);
        check(m.c.out.intake<0,"current reverse");
        m=new Mock(MOCK); m.intake(N); m.run(5);
        check(m.c.count==0,"disappearance cannot replace beam");
        m.beam=true; m.run(1); m.beam=false; m.run(2); check(m.c.count==0,"beam bounce");
        m=new Mock(new Profile(true,false,2,0,0,0,0,0)); m.intake(N,R);
        m.capture(); check(m.c.state==OPTIONAL_BATCH,"batch window");
        m.beam=false; m.run(4,R);
        check(m.c.state==APPROACH,"neighbor");
        m.run(3,new Ball(.08,.74,.16)); m.capture();
        check(m.c.count==2 && m.c.state==DONE,"capacity");
        m=new Mock(new Profile(true,false,2,0,0,0,0,0)); m.intake(N,R);
        m.capture(); m.beam=false; m.run(14,D);
        check(m.c.count==1 && m.c.state==DONE,"no neighbor");
        m=new Mock(PICK); m.arm(); m.run(26,F);
        check(m.c.state==BACK_OFF && m.c.out.idle(),"brake before reversing");
        m.run(1);
        check(m.c.state==BACK_OFF && m.c.out.drive<0,"stuck backup");
        m.run(5); check(m.c.state==TURN_AWAY && m.c.out.turn>0,"escape turn");
        m.run(8); check(m.c.state==SEARCH,"bounded escape");
    }
    static void ejection() {
        Mock m=new Mock(MOCK); m.intake(N); m.y=true; m.capture(); m.run(2);
        check(m.c.state==WAIT_CLEAR && m.c.out.idle(),"reject held confirmation");
        m.y=false; m.authorize();
        m.send(150); check(!m.c.out.gate,"gate closed during spin");
        m.send(130); check(m.c.out.gate && !m.c.out.push,"delayed tick cannot skip dwell");
        m.send(60); check(!m.c.out.push,"gate opening");
        m.send(40); check(m.c.out.push && m.c.state==PUSH_AND_SHOOT,"push after gate");
        m.send(120); check(!m.c.out.push && m.c.out.gate && !m.c.out.spin,"retract first");
        m.send(70); check(!m.c.out.gate && m.c.state==RECOVER,"gate closes");
        m.send(70); check(m.c.state==DONE && m.c.count==0,"done");
        for(int i=0;i<4;i++) {
            m=new Mock(MOCK); m.intake(N); m.capture(); m.authorize(); m.send(170);
            if(i==0) m.y=false;
            if(i==1) m.stop=true;
            if(i==2) m.hot=true;
            if(i==3) {m.time+=30; m.input(null);} else m.run(1);
            check(m.c.state==FAILSAFE && m.c.out.idle(),"abort open gate "+i);
        }
        m=new Mock(MOCK); m.intake(N); m.capture(); m.authorize(); m.send(170); m.send(100);
        m.held=false; m.run(1);
        check(m.c.state==FAILSAFE && m.c.out.idle(),"abort while extended");
        m=new Mock(PICK); m.arm(); m.send(250); check(m.c.state==FAILSAFE,"loop watchdog");
        m=new Mock(PICK); m.arm(); m.run(125); check(m.c.state==FAILSAFE,"search watchdog");
    }
    static void stress() {
        Random r=new Random(7301);
        for(int i=0;i<300;i++) {
            Mock m=new Mock(i%2==0 ? PICK : MOCK); m.arm();
            for(int j=0;j<150 && !m.c.terminal();j++) {
                m.y=r.nextBoolean(); m.hot=r.nextInt(10)==0; m.beam=r.nextInt(7)==0;
                m.stop=r.nextInt(140)==0;
                int ms=10+r.nextInt(83), choice=r.nextInt(10);
                if(choice<2) m.send(ms);
                else if(choice<6) m.send(ms,N,R);
                else if(choice<9) m.send(ms,F);
                else m.send(ms,D);
            }
            m.time+=30; m.input(null);
            check(m.c.terminal() && m.c.out.idle(),"stress stop "+i);
        }
    }
    static void replay(String path) throws Exception {
        Mock m=new Mock(PICK);
        int n=0;
        boolean approach=false, intake=false;
        try (java.io.BufferedReader f=new java.io.BufferedReader(new java.io.FileReader(path))) {
            String line;
            while ((line=f.readLine())!=null) {
                String[] values=line.split(",");
                double[] v=new double[values.length];
                for(int j=0;j<v.length;j++) v[j]=Double.parseDouble(values[j]);
                m.held=n++>=4; m.time+=50;
                Frame decoded=Frame.decode(m.time,25,PIPELINE,v[4]>0,v);
                check(decoded!=null,"incompatible SnapScript packet");
                m.input(m.camera.receive(m.time,m.time,decoded));
                approach|=m.c.state==APPROACH && m.c.out.drive>0;
                intake|=m.c.state==State.INTAKE && m.c.out.intake>0;
            }
        }
        check(approach && intake && m.c.estimated && m.c.count==1 && m.c.state==DONE,
                "end-to-end "+m.c.state+" "+m.c.reason);
        System.out.println("SnapScript -> Java PASS: "+n+" frames");
    }
    public static void main(String[] args) throws Exception {
        packets(); vision(); collecting(); ejection(); stress();
        if (args.length==1) replay(args[0]);
        System.out.println("BlackBallTest PASS: 300 stress runs, "+checks+" assertions including loop invariants");
    }
}

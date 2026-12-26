package org.firstinspires.ftc.teamcode;

import static org.firstinspires.ftc.teamcode.BasketTagAssist.*;

public class BasketTagAssistTest {
    static final Pose REF=new Pose(9,188,16,1);
    static int checks;
    static void check(boolean ok,String why) {
        checks++;
        if(!ok) throw new AssertionError(why);
    }
    static Control armed(Pose p) {
        Control c=new Control(REF);
        for(long t=0;t<250;t+=50) c.tick(t,c.accept(t,t,p),false,false,false);
        return c;
    }
    static void step(Control c,long time,Pose p,boolean y) {
        c.tick(time,c.accept(time,time,p),true,y,false);
    }
    static Control ready() {
        Control c=armed(REF);
        for(long t=250;t<=850;t+=50) step(c,t,REF,false);
        check(c.state==State.READY,"settled");
        return c;
    }
    static void off(Control c,String why) {
        check(c.f==0 && c.s==0 && c.t==0 && !c.cycling(),why);
        profile(c,0,0,0.75,why);
    }
    static void profile(Control c,double shooters,double feed,double gate,String why) {
        check(c.leftCommand()==shooters && c.rightCommand()==shooters,why+" flywheels");
        check(c.feedCommand()==feed && c.gateCommand()==gate,why+" feed and gate");
    }
    static void wheels(double f,double s,double t,double fl,double fr,double bl,double br) {
        double[] w=new double[4], expected={fl,fr,bl,br};
        mix(w,f,s,t);
        for(int i=0;i<4;i++) check(Math.abs(w[i]-expected[i])<1e-9,"TeleOp wheel "+i);
    }
    static final Pose PHOTO_REF=new Pose(11.60,139.32,15.99,1.47);
    static final Pose PHOTO=new Pose(6.50,159.37,-1.14,1.93);
    static void driverStation() {
        Control c=new Control(PHOTO_REF);
        Hold h=new Hold();
        for(long time=0;time<=210;time+=10) {
            boolean fresh=time%50==0 && c.accept(1000+time,910+time,PHOTO);
            c.tick(1000+time,fresh,h.read(0,false),false,false);
        }
        check(c.state==State.WAIT && c.released,"photo waiting");
        check(Math.abs(c.dx+5.10)<0.01 && Math.abs(c.depth-19.14)<0.01 &&
                Math.abs(c.angle-0.46)<0.01,"photo errors visible in WAIT");
        check(!h.read(.12,false),"rest noise");
        c.tick(1220,false,h.read(.40,false),false,false);
        check(c.f>=.25 && c.s==0 && c.t==0,"breakaway on partial RT");
        check(h.read(.27,false),"stable near threshold");
        for(long time=1230;time<=1320;time+=10) {
            boolean fresh=time%50==0 && c.accept(time,time-90,PHOTO);
            c.tick(time,fresh,h.read(.4,false),false,false);
        }
        check(c.f>.39 && c.f<=.60,"photo acceleration");
        System.out.printf("Photo at +100 ms: F %.3f R %.3f CCW %.3f%n",c.f,c.s,c.t);
        c.tick(1330,false,h.read(.12,false),false,false);
        off(c,"analog released");
        check(h.peak==.4,"peak trigger");
        c.tick(1340,false,h.read(0,true),false,false);
        check(c.f>0 && !h.down && h.up,"dry alternate button");
        c.tick(1350,false,h.read(0,false),false,false);
        off(c,"dpad released");
        c.tick(1360,true,h.read(0,true),false,false);
        c.lost("NO TAG");
        for(long time=1400;time<=1750;time+=50) {
            c.tick(time,c.accept(time,time-60,PHOTO),h.read(0,true),false,false);
        }
        off(c,"dpad rearm after loss");
        check("NO TAG".equals(c.lastLoss),"visible reason after recovery");
        c.tick(1760,false,h.read(0,false),false,false);
        c.tick(1770,false,h.read(0,true),false,false);
        check(c.f>0 && c.lastLoss.isEmpty(),"dpad rearmed");
        Pose near=new Pose(REF.x+5,REF.y,REF.z,REF.yaw);
        c=armed(near);
        for(long time=250;time<=2250;time+=50) step(c,time,near,false);
        check(c.state==State.ABORT && c.reason.contains("TRACTION"),"stuck near target");
        off(c,"small corrections must not hide a stall");
    }

    static void delayed(String label,double dx,double dy,double yaw,int delay,
                        double friction,double speed,boolean jitter) {
        Control c=new Control(PHOTO_REF);
        double slope=Math.atan2(17.13,20.05), co=Math.cos(slope), si=Math.sin(slope);
        double refY=PHOTO_REF.y*co-PHOTO_REF.z*si, height=PHOTO_REF.y*si+PHOTO_REF.z*co;
        double x=PHOTO_REF.x+dx, y=refY+dy, heading=yaw;
        double f=0,s=0,t=0, peak=0;
        double[] w=new double[4];
        Pose[] history=new Pose[13000];
        long sent=-1;
        double[] a=new double[4];
        for(int now=0;now<history.length;now++) {
            double noise=jitter ? Math.sin(now*.042) : 0;
            history[now]=new Pose(x+noise*.35,y*co+height*si+noise*.45,
                                  height*co-y*si-noise*.25,PHOTO_REF.yaw+heading+noise*.9);
            if(now%10==0) {
                long capture=now<delay ? -1 : ((now-delay)/53)*53;
                boolean fresh=capture>sent && c.accept(now,capture,history[(int)capture]);
                sent=capture;
                c.tick(now,fresh,now>=500,false,false);
                if(c.state==State.READY) {
                    if (!label.startsWith("sweep")) System.out.printf("%s READY %d ms, final dx=%.2f dy=%.2f yaw=%.2f, peak=%.2f%n",
                            label,now-500,x-PHOTO_REF.x,y-refY,heading,peak);
                    check(Math.abs(x-PHOTO_REF.x)<3.6 && Math.abs(y-refY)<5.6 &&
                          Math.abs(heading)<4.5,label+" residual");
                    return;
                }
                if(c.terminal()) break;
                mix(w,c.f,c.s,c.t);
            }
            for(int i=0;i<4;i++) {
                peak=Math.max(peak,Math.abs(w[i]));
                a[i]=Math.abs(w[i])<friction ? 0 : w[i]-Math.copySign(friction*.5,w[i]);
            }
            f+=((a[0]-a[1]+a[2]-a[3])/4-f)/42;
            s+=((a[0]-a[1]-a[2]+a[3])/4-s)/42;
            t+=(-(a[0]+a[1]+a[2]+a[3])/4-t)/42;
            double delta=t*speed*1.3/1000, rad=Math.toRadians(delta);
            double rx=x-s*speed/1000, ry=y-f*speed/1000;
            x=rx*Math.cos(rad)+ry*Math.sin(rad);
            y=ry*Math.cos(rad)-rx*Math.sin(rad);
            heading-=delta;
        }
        throw new AssertionError(label+" failed "+c.state+" "+c.reason+" dx="+
                (x-PHOTO_REF.x)+" dy="+(y-refY)+" yaw="+heading);
    }
    static void sweep() {
        int[][] offsets={{5,0,0},{0,10,0},{-40,12,0},{0,0,5},{0,0,-10},{16,35,7},
                {-10,-12,8},{5,26,1},{-20,48,13},{5,40,0},{4,0,0},{0,-6,0},{0,70,0}};
        int runs=0;
        for(int speed:new int[]{95,145,180}) for(int delay:new int[]{60,90,105})
            for(double friction:new double[]{.10,.18}) for(int[] p:offsets) {
                String label="sweep "+java.util.Arrays.toString(p)+" speed="+speed
                        +" lag="+delay+" friction="+friction;
                delayed(label,p[0],p[1],p[2],delay,friction,speed,true);
                runs++;
            }
        System.out.println("Delayed sweep PASS "+runs+" runs");
    }
    static void simulate(double x,double depth,double yaw) {
        double initialX=x, initialDepth=depth, initialYaw=yaw;
        Control c=new Control(REF);
        for(long time=0;time<10500;time+=50) {
            Pose p=new Pose(REF.x+x,REF.y+depth,REF.z,REF.yaw+yaw);
            c.tick(time,c.accept(time,time,p),time>=300,false,false);
            double[] w=new double[4];
            mix(w,c.f,c.s,c.t);
            double forward=(w[0]-w[1]+w[2]-w[3])/4;
            double strafe=(w[0]-w[1]-w[2]+w[3])/4;
            double ccw=-(w[0]+w[1]+w[2]+w[3])/4;
            double a=Math.toRadians(ccw*140*0.05);
            double rx=REF.x+x-strafe*110*0.05, ry=REF.y+depth-forward*110*0.05;
            x=rx*Math.cos(a)+ry*Math.sin(a)-REF.x;
            depth=ry*Math.cos(a)-rx*Math.sin(a)-REF.y;
            yaw-=Math.toDegrees(a);
            if(c.state==State.READY) {
                check(c.inWindow(p),"ready outside bounds");
                System.out.printf("READY from dx=%.0f d=%.0f yaw=%.0f in %.2f s%n",
                                  initialX,initialDepth,initialYaw,time/1000.0);
                return;
            }
        }
        throw new AssertionError("no convergence "+x+" "+depth+" "+yaw+" "+c.reason);
    }
    public static void main(String[] args) {
        Control c=new Control(null);
        for(long t=0;t<1000;t+=50) c.teach(t,true,c.accept(t,t,REF));
        check(c.ref!=null && c.ref.near(REF,0.01,0.01),"teach");
        check(Math.abs(wrap(-358)-2)<0.01,"angle wrap");
        check(!new Pose(Double.NaN,10,0,0).valid(),"bad pose");
        check(!c.accept(1100,950,REF),"duplicate");
        check(!c.accept(1300,1050,REF),"stale");
        check(!c.accept(1300,1350,REF),"future");
        check(c.accept(1400,1400,REF) && !c.accept(1450,1450,new Pose(40,188,16,1)),"jump");
        Pose far=new Pose(9,215,16,1);
        c=new Control(REF);
        for(long t=0;t<500;t+=50) step(c,t,far,true);
        off(c,"RT already held");
        c=armed(far); step(c,250,far,false);
        check(c.f>0 && c.s==0 && c.t==0,"forward");
        c.tick(300,false,false,false,false); off(c,"release");
        c=armed(far); step(c,250,far,false);
        for(long t=300;t<=500;t+=50)c.tick(t,false,true,false,false);
        off(c,"frozen frame");
        for(long t=550;t<=1000;t+=50) step(c,t,far,false);
        off(c,"no automatic restart");
        c=armed(far); step(c,250,far,false);
        c.lost("NO TAG"); off(c,"empty frame");
        c=armed(REF);
        for(long t=250;t<1500;t+=50) step(c,t,REF,true);
        check(c.state==State.READY,"early Y");
        c=ready(); step(c,900,REF,true); check(c.state==State.SPIN,"spin");
        c.lost("wrong ID"); check(c.state==State.ABORT,"loss in spin");
        c=ready(); step(c,900,REF,true); step(c,950,REF,false);
        check(c.state==State.ABORT,"Y released");
        c=ready(); step(c,900,REF,true); step(c,950,new Pose(14,188,16,1),true);
        check(c.state==State.ABORT,"raw drift");
        c=ready(); step(c,900,REF,true); c.tick(950,false,false,true,false);
        check(c.state==State.ABORT,"RT released");
        c=ready();
        profile(c,0,0,0.75,"ready");
        for(long t=900;t<=3200;t+=50) {
            step(c,t,REF,true);
            if(t==900) profile(c,-1,0,0.75,"spin");
            if(t==1900) profile(c,-1,0,0.26,"gate");
            if(t==2200) profile(c,-1,1,0.26,"feed");
            if(t==2650) profile(c,0,0,0.75,"done");
            if(t==1900) check(c.state==State.OPEN_GATE,"gate");
            if(t==2200) check(c.state==State.FEED,"feed");
            if(t==2650) check(c.state==State.DONE,"done");
        }
        check(c.state==State.DONE,"no repeat");
        c=ready();
        for(long t=900;t<=2300;t+=50) step(c,t,REF,true);
        c.lost("no camera"); check(c.state==State.ABORT,"loss in feed"); off(c,"feed cut");
        c=armed(far); step(c,250,far,false); c.tick(300,false,true,false,true);
        check(c.state==State.ABORT,"B"); off(c,"B stop");
        c=armed(far); for(long t=250;t<=2200;t+=50) step(c,t,far,false);
        check(c.state==State.ABORT && c.reason.contains("TRACTION"),"stalled drive");
        c=armed(far);
        for(int i=0;i<6;i++) step(c,250+i*50,new Pose(9,215+4*i,16,1),false);
        check(c.state==State.ABORT && c.reason.contains("SIGNS"),"reversed drive"); off(c,"reverse cut");
        c=armed(new Pose(9,188,16,-4));
        for(int i=0;i<6;i++) step(c,250+i*50,new Pose(9,188,16,-4-i*3),false);
        check(c.state==State.ABORT && c.reason.contains("TURN"),"reversed turn");
        c=armed(REF); for(long t=250;t<=12500;t+=50) step(c,t,REF,false);
        check(c.state==State.ABORT,"timeout"); off(c,"timeout stop");
        c=armed(far); step(c,250,far,false); step(c,600,far,false);
        check(c.state==State.ABORT,"stalled loop");
        c=ready();
        for(long t=900;t<1900;t+=50) step(c,t,REF,true);
        c.tick(1900,false,true,true,false);
        check(c.state==State.SPIN,"gate needs fresh frame");
        step(c,1950,REF,true);
        check(c.state==State.OPEN_GATE,"fresh gate");
        c.tick(2000,false,true,true,true);
        check(c.state==State.ABORT,"cancel gate");
        double[] w=new double[4];
        wheels(0,0,0,0,0,0,0);
        wheels(1,0,0,.60,-.60,.60,-.60);
        wheels(-1,0,0,-.60,.60,-.60,.60);
        wheels(0,1,0,.60,-.60,-.60,.60);
        wheels(0,-1,0,-.60,.60,.60,-.60);
        wheels(0,0,1,-.60,-.60,-.60,-.60);
        wheels(0,0,-1,.60,.60,.60,.60);
        wheels(.1,.05,.02,.13,-.17,.03,-.07);
        wheels(.2,.2,.2,.20,-.60,-.20,-.20);
        mix(w,1,1,1); for(double v:w)check(Math.abs(v)<=.600001,"bounded");
        driverStation();
        delayed("photo", -5.10,Math.hypot(20.05,17.13),.46,90,.19,115,false);
        delayed("photo jitter", -5.10,Math.hypot(20.05,17.13),.46,90,.19,115,true);
        delayed("reverse",0,-20,0,60,.16,135,true);
        delayed("side",22,0,0,90,.19,125,true);
        delayed("diagonal",17,50,-8,90,.15,130,true);
        delayed("turn",-12,28,10,60,.15,150,true);
        delayed("fast surface",-9,55,0,90,.08,175,true);
        simulate(25,45,0); simulate(-18,-20,0);
        simulate(15,20,-8); simulate(-10,15,9); simulate(0,0,0);
        sweep();
        System.out.println("BasketTagAssistTest PASS "+checks+" checks");
    }
}

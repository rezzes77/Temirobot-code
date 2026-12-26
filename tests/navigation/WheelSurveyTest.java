package tests;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Random;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.drive.WheelJournal;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey.Action;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey.State;
import org.firstinspires.ftc.teamcode.drive.WheelSurvey.Frame;

/** Same state machine as WheelCheck. Never runs any driver or hardware code. */
public final class WheelSurveyTest {
    private static int checks;
    private static final int[] DRIVE={-1,1,1,-1};
    private static void check(boolean ok,String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }
    private static final class Rig {
        final WheelSurvey s=new WheelSurvey();
        final Frame f=new Frame();
        final Pad pad=new Pad();
        long time;
        Rig(int mask) {
            pad.id=2; pad.linked=true;
            f.issue="";
            for (int i=0;i<4;i++) {
                f.direction[i]=(mask&(1<<i))==0?1:-1;
                f.ticks[i]=i%2==0?Integer.MAX_VALUE-7:Integer.MIN_VALUE+8;
                f.mode[i]=1+(i%2);
            }
        }
        Action tick(String press) {
            pad.a=press.contains("A");pad.x=press.contains("X");pad.y=press.contains("Y");
            pad.b=press.contains("B");pad.down=press.contains("D");pad.lb=press.contains("L");
            f.startMs=time;f.endMs=time+4;
            time+=70;
            return s.sample(f,pad);
        }
        void waitForStill() {
            for (int i=0;i<7;i++) check(tick("")==Action.NONE,"idle action");
            check(s.stable(),"stable");
        }
        void start() {
            waitForStill(); tick("A");
            check(s.state()==State.RECORDING && s.frames()==1,"start");
        }
        void motion(int... movement) {
            int[] prior=new int[4];
            for (int j=1;j<=20;j++) {
                for (int i=0;i<4;i++) {
                    int target=(int)Math.round(movement[i]*j/20.0);
                    f.ticks[i]+=(target-prior[i])*DRIVE[i]*f.direction[i];
                    prior[i]=target;
                }
                tick("");
            }
        }
        void freeze(int... movement) {
            start();motion(movement);waitForStill();tick("X");
            check(s.state()==State.FROZEN,"X "+s.reason());
            check(s.frames()==29 && s.measuredMs()==1960 && s.maximumGap()==70 && s.maximumSpan()==4,"timing");
            check(tick("Y")==Action.NONE,"no neutral before Y");
            tick("");
            check(tick("Y")==Action.SAVE,"save");
        }
    }

    private static void fuzz() {
        Random r=new Random(51607);
        for (int n=0;n<2048;n++) {
            Rig rig=new Rig(n&15);
            int[] sample=new int[4];
            for (int i=0;i<4;i++) sample[i]=r.nextInt(30001)-15000;
            rig.freeze(sample);
            for (int i=0;i<4;i++) {
                check(rig.s.delta(i)==sample[i],"rollover with SDK direction");
                check(rig.s.total(i)==Math.abs(sample[i]),"absolute path");
                rig.f.ticks[i]+=100;
            }
            String row=rig.s.row("SYNTHETIC","SIM_WHEEL_SMOKE");
            rig.tick("");
            check(row.equals(rig.s.row("SYNTHETIC","SIM_WHEEL_SMOKE")),"freeze");
            String[] v=row.split(",",-1);
            check(v.length==34,"columns");
            for (int i=0;i<4;i++) {
                int raw=Integer.parseInt(v[14+i])-Integer.parseInt(v[10+i]);
                check(raw*Integer.parseInt(v[18+i])*Integer.parseInt(v[22+i])==sample[i],"raw reconstruction");
            }
            rig.s.savedRow();
            check(rig.tick("Y")==Action.NONE,"save at most once");
            check(rig.s.saved()==1,"one row");
        }
    }
    private static void refusals() {
        for (int test=0;test<15;test++) {
            Rig r=new Rig(10);
            r.start();
            String press="";
            switch(test) {
                case 0: r.f.direction[3]*=-1;break;
                case 1: r.f.mode[2]=2;break;
                case 2: r.f.issue="READ_ERROR";break;
                case 3: r.time+=300;break;
                case 4: r.time-=70;break;
                case 5: r.f.ticks[1]+=Integer.MIN_VALUE;break;
                case 6: r.pad.id++;break;
                case 7: r.pad.linked=false;break;
                case 8: r.pad.system=true;break;
                case 9: r.pad.forward=Double.NaN;break;
                case 10: press="B";break;
                case 11: r.f.direction[0]=0;break;
                case 12: r.pad.id=-1;break;
                case 13: r.f.mode[3]=4;break;
                case 14: r.f.ticks[2]+=55000;break;
                default: throw new AssertionError(test);
            }
            check(r.tick(press)==Action.NONE && r.s.state()==State.WAIT && r.s.frames()==0 &&
                    !r.s.observed() && !r.s.stable() && r.s.saved()==0,"discard "+test);
            check(r.tick("X")==Action.NONE && r.tick("Y")==Action.NONE,"no save after fault");
        }
        Rig r=new Rig(0);
        r.f.endMs=121;
        r.s.sample(r.f,r.pad);check(!r.s.observed(),"slow snapshot");
        for (int n=0;n<7;n++) r.tick("A");
        check(r.s.state()==State.WAIT,"held through START");
        for (String keys:new String[]{"AX","AY","AL","XY","AD","YX","D"}) {
            r.tick("");
            check(r.tick(keys)==Action.NONE && r.s.state()==State.READY,"chord "+keys);
        }
        r.f.ticks[0]++;r.tick("");r.tick("A");check(r.s.reason().equals("WAIT_STILL"),"moving before");
        r.start();r.tick("");r.tick("X");check(r.s.state()==State.RECORDING,"short");
        r.motion(100,100,100,100);r.tick("X");check(r.s.state()==State.RECORDING,"moving");
        r.motion(-100,-100,-100,-100);
        r.waitForStill();r.tick("X");
        check(r.s.reason().equals("CHECK_REVERSAL") && r.s.delta(0)==0 && r.s.total(0)==200,"reversal");
        r.tick("B");r.freeze(0,0,0,0);check(r.s.reason().equals("NO_CHANGE"),"frozen");
        r.tick("B");r.freeze(500,0,0,0);check(r.s.reason().equals("PARTIAL"),"isolated");
        r.s.savedRow();r.tick("");
        check(r.tick("D")==Action.CLOSE,"close");
        r.s.close("END");r.tick("B");r.tick("");r.tick("A");check(r.s.state()==State.CLOSED,"ended");
    }

    private static void save(Path out,String name,String text) throws Exception {
        byte[] data=text.getBytes(StandardCharsets.US_ASCII);
        if (out==null) check(Arrays.equals(Files.readAllBytes(Paths.get("data/demo",name)),data),"fixture mismatch "+name);
        else Files.write(out.resolve(name),data,StandardOpenOption.CREATE_NEW);
    }
    private static void fixture(Path out,boolean heldOut) throws Exception {
        String split=heldOut?"test":"tune";
        String run=heldOut?"SIM_WHEEL_TEST":"SIM_WHEEL_TUNE";
        Rig r=new Rig(heldOut?10:3);
        StringWriter data=new StringWriter();
        StringBuilder refs=new StringBuilder("run,source,seq,split,kind,reference\n");
        WheelJournal log=new WheelJournal(()->data,run,true);
        int[] cm=heldOut ? new int[]{85,-110,165,-155} : new int[]{55,-60,105,-95,155,-165,195,-210};
        int[] angle=heldOut ? new int[]{110,-120,170,-165} : new int[]{90,-90,135,-140,180,-180};
        double[] scale={17.3,17.48,17.35,17.56};
        int checks=heldOut?0:5;
        for (int n=0;n<checks+cm.length+angle.length;n++) {
            int[] move=new int[4];
            boolean turn=n>=checks+cm.length;
            int value=n<checks?0:turn?angle[n-checks-cm.length]:cm[n-checks];
            String kind=n<checks?new String[]{"STILL","FL","FR","BL","BR"}[n]:turn?"TURN":"LINE";
            for (int k=0;k<4;k++) {
                if (n<checks) move[k]=n==k+1?450:0;
                else {
                    double d=turn ? (k%2==0?-1:1)*Math.toRadians(value)*18.8 : value;
                    double noise=((n*7+3*k)%9-4)*.001;
                    move[k]=(int)Math.round(d*scale[k]*(1+noise));
                }
            }
            r.freeze(move);check(log.save(r.s),"save row");
            refs.append(run).append(",SYNTHETIC,").append(n+1).append(',').append(split).append(',')
                    .append(kind).append(',').append(value).append('\n');
        }
        log.close();log.close();
        check(log.await(2000) && log.status().equals("SAVED"),"drained");
        save(out,"wheels-"+split+".csv",data.toString().replace("\r\n","\n"));
        save(out,"wheels-"+split+"-reference.csv",refs.toString());
    }
    private static void errors() throws Exception {
        WheelJournal log=new WheelJournal(()->{throw new IOException("simulated");},"SIM_WHEEL_BAD",true);
        check(log.await(1000) && log.failed() && log.status().equals("WRITE_ERROR"),"failed disk");
        Rig r=new Rig(0);
        r.freeze(22,0,0,0);
        check(!log.save(r.s) && r.s.saved()==0,"no phantom writes");
        StringWriter data=new StringWriter();
        WheelJournal good=new WheelJournal(()->data,"SIM_WHEEL_MANY",true);
        for (int n=0;n<WheelSurvey.LIMIT;n++) {
            r.tick("B");r.freeze(n,2,3,4);
            check(good.save(r.s) && !good.save(r.s),"exactly once");
        }
        r.waitForStill();r.tick("A");check(r.s.reason().equals("FILE_LIMIT"),"limited");
        good.close();check(good.await(1000) && data.toString().contains(",END,32,"),"terminal");
    }
    public static void main(String[] args) throws Exception {
        Path out=args.length==1?Paths.get(args[0]):null;
        fuzz();refusals();errors();fixture(out,false);fixture(out,true);
        System.out.println("WheelSurveyTest PASS checks="+checks+" directions=16 rollover=2048 samples=27 writer faults");
    }
}

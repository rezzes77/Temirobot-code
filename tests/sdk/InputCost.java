package tests.sdk;

import com.qualcomm.robotcore.hardware.Gamepad;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import org.firstinspires.ftc.teamcode.core.Inputs.Pad;
import org.firstinspires.ftc.teamcode.hardware.Pads;

/** JDK only. Includes SDK serialization for both candidates. Timing is informational. */
public final class InputCost {
    static final int N=30_000, ROUNDS=5;
    static final long SEED=716023L;
    final ThreadMXBean cpu=ManagementFactory.getThreadMXBean();
    final long tid=Thread.currentThread().getId();
    final Gamepad a=new Gamepad(),b=new Gamepad();
    final Pads.Reader first=new Pads.Reader(),second=new Pads.Reader();
    final Pad d=new Pad(),o=new Pad();
    final long[] samples=new long[N];
    static volatile int sink;

    private long bytes() {
        if (!(cpu instanceof com.sun.management.ThreadMXBean)) return -1;
        com.sun.management.ThreadMXBean monitor=(com.sun.management.ThreadMXBean)cpu;
        return monitor.isThreadAllocatedMemorySupported() && monitor.isThreadAllocatedMemoryEnabled() ?
                monitor.getThreadAllocatedBytes(tid):-1;
    }
    private long thread() {
        return cpu.isCurrentThreadCpuTimeSupported() && cpu.isThreadCpuTimeEnabled()?cpu.getCurrentThreadCpuTime():-1;
    }
    private void read(boolean reuse) {
        if (reuse) {
            first.read(a,d); second.read(b,o);
        } else {
            Pads.read(a,d); Pads.read(b,o);
        }
    }
    private static void check(Pad x,Pad y) {
        if (!(x.id==y.id && x.linked==y.linked && x.system==y.system && x.a==y.a && x.b==y.b
            && x.x==y.x && x.y==y.y && x.up==y.up && x.down==y.down && x.left==y.left && x.right==y.right
            && x.rb==y.rb && x.lb==y.lb && x.stickPress==y.stickPress && x.touchPress==y.touchPress
            && x.forward==y.forward && x.strafe==y.strafe && x.turn==y.turn && x.rightY==y.rightY
            && x.lt==y.lt && x.rt==y.rt)) throw new AssertionError("SDK frame mismatch");
    }
    private static void drive(Gamepad g,Random r,int id) {
        g.setGamepadId(id);
        g.left_stick_x=r.nextFloat()*2-1;g.left_stick_y=r.nextFloat()*2-1;
        g.right_stick_x=r.nextFloat()*2-1;g.right_stick_y=r.nextFloat()*2-1;
        g.left_trigger=r.nextFloat();g.right_trigger=r.nextFloat();
        g.a=r.nextBoolean();g.b=r.nextBoolean();g.x=r.nextBoolean();g.y=r.nextBoolean();
        g.left_stick_button=r.nextBoolean();g.right_stick_button=r.nextBoolean();g.touchpad=r.nextBoolean();
        g.dpad_left=r.nextBoolean();g.dpad_right=r.nextBoolean();
        g.dpad_up=r.nextBoolean();g.dpad_down=r.nextBoolean();
        g.guide=r.nextBoolean();g.start=r.nextBoolean();g.back=r.nextBoolean();
        g.left_bumper=r.nextBoolean();g.right_bumper=r.nextBoolean();
    }
    private void parity() {
        Pad refA=new Pad(),refB=new Pad();
        Random gen=new Random(SEED);
        for (int j=0;j<12_000;j++) {
            drive(a,gen,j%37==0?-1:2);
            drive(b,gen,j%19==0?-1:5);
            if (j%13==0) {a.reset();b.reset();}
            Pads.read(a,refA);Pads.read(b,refB);
            read(true);
            check(refA,d);check(refB,o);
        }
    }
    private int pass(boolean reuse,boolean show) {
        int sum=0;
        long before=bytes(),start=thread();
        for (int i=0;i<N;i++) {
            a.left_stick_x=(i%100-50)*.019f;
            a.a=i%2==0;b.left_bumper=i%7==0;
            b.y=i%13==0;b.right_trigger=(i%50)*.02f;
            long t=System.nanoTime();
            read(reuse);
            samples[i]=System.nanoTime()-t;
            sum+=d.id+o.id+(d.a?1:0)+(o.lb?7:0)+(int)(d.strafe*6+o.rt*12);
        }
        long spent=thread()-start,delta=bytes()-before;
        sink=sum;
        if (show) {
            Arrays.sort(samples);
            System.out.printf(Locale.US,"%s pair_n=%d allocated_B=%.1f cpu_ns=%.1f read_ns_p50_95_99=%d/%d/%d sum=%d%n",
                    reuse?"reuse":"fresh",N,before<0?-1:delta/(double)N,start<0?-1:spent/(double)N,
                    samples[N/2-1],samples[N*95/100-1],samples[N*99/100-1],sum);
        }
        return sum;
    }
    public static void main(String[] args) {
        InputCost test=new InputCost();
        test.parity();
        test.a.reset();test.b.reset();
        test.a.setGamepadId(2);test.b.setGamepadId(5);
        int check=test.pass(false,false);
        test.pass(true,false);
        for (int i=0;i<ROUNDS;i++) for (int k=0;k<2;k++)
            if (test.pass((i+k)%2==0,true)!=check) throw new AssertionError("bad stream");
        System.out.println("InputCost PASS snapshots=24000 seed="+SEED+" no Android runtime");
    }
}

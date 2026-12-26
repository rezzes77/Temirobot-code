package tests.sim;

import org.firstinspires.ftc.teamcode.config.Profile;
import org.firstinspires.ftc.teamcode.rules.MatchTimer;
import static tests.sim.Arena.check;
import static tests.sim.CrewLab.number;

/**
 * Deterministic 20 ms practice in the same Java lane as CL1. Each request describes the entire
 * elapsed history. A single prefix can be reused, but no simulation runs between requests.
 * The history has no external identifiers, file paths, sensors or output destinations.
 */
final class LiveLab {
    static final int BYTES=220000, TICK=20;
    static final int LIMIT=MatchTimer.TELEOP_MS-Profile.namedDuo().stopMarginMs;

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid DL1 recording");
    }

    private static final class End {
        final int mark,through;
        final String reason;
        End(String body) {
            require(body!=null && body.length()<=BYTES);
            mark=body.lastIndexOf('\n')+1;
            require(mark>0 && body.length()-mark<=22);
            String[] fields=body.substring(mark).split(" ",-1);
            require((fields.length==2 || fields.length==3) && fields[0].equals("@"));
            through=number(fields[1],0,LIMIT);
            require(through%TICK==0);
            reason=fields.length==2?"":fields[2];
            if (fields.length==3) require(through<LIMIT && (reason.equals("STOP") || reason.equals("PAD1")
                || reason.equals("PAD2") || reason.equals("GAP") || reason.equals("LINK")));
        }
    }

    private static final class Sample {
        final int t,a,b,x,y,lt,rt;
        Sample(String body,int start,int stop) {
            require(stop-start<=35 && stop>start);
            String[] fields=body.substring(start,stop).split(" ",-1);
            require(fields.length==7);
            t=number(fields[0],TICK,LIMIT);
            a=number(fields[1],0,16383);
            b=number(fields[2],0,8191);
            x=number(fields[3],-100,100);
            y=number(fields[4],-100,100);
            lt=number(fields[5],0,100);
            rt=number(fields[6],0,100);
            require(t%TICK==0 && (a&3072)==0);
        }
    }

    private static final class Run implements AutoCloseable {
        final CrewLab lab;
        final StringBuilder replay;
        int consumed;
        Sample current;
        int work;
        private int cancellations,conflicts,recounts;
        private double pathCm;
        private int mismatchMs,wrongChecks;

        Run(String code,boolean trace,boolean csv) {
            int first=code.indexOf('\n');
            require(first>0 && first<28);
            String[] h=code.substring(0,first).split(" ",-1);
            require(h.length==3 && h[0].equals("DL1") && (h[1].equals("STD") || h[1].equals("MIRROR")) &&
                    (h[2].equals("COLORS") || h[2].equals("APRILTAG") || h[2].equals("OFF")));
            consumed=first+1;
            replay=trace ? new StringBuilder(65536) : null;
            lab=new CrewLab(code,csv);
            lab.liveStart(h[1].equals("MIRROR"),h[2]);
            if (trace) replay.append(lab.snapshot());
        }
        private void advance(int through) {
            require(through>=lab.time);
            while (lab.time<through) {
                require(!lab.stopped && current!=null);
                double x=lab.bench.center.x,y=lab.bench.center.y;
                String before=lab.last.reason;
                lab.liveTick(current.a,current.b,current.x,current.y,current.lt,current.rt,"");
                work++;
                pathCm+=lab.bench.center.to(x,y);
                String reason=lab.last.reason;
                if (!reason.equals(before)) {
                    if ("CANCEL_BOTH".equals(reason)) cancellations++;
                    if ("INPUT_CONFLICT".equals(reason) || "COUNT_AT_REST".equals(reason)
                            || "MECHANISM_CONFLICT".equals(reason) || "RELEASE_STICKS_TOUCH".equals(reason))
                        conflicts++;
                    if ("COUNT_CONFIRMED".equals(reason)) {
                        recounts++;
                        if (lab.last.mech.low!=lab.bench.cargo) wrongChecks++;
                    }
                }
                if (!lab.stopped && lab.last.mech.exact && lab.last.mech.low!=lab.bench.cargo) mismatchMs+=TICK;
                if (replay!=null && (lab.time%100==0 || lab.stopped)) replay.append(',').append(lab.snapshot());
            }
        }
        void apply(String body,End end) {
            while (consumed<end.mark) {
                int nl=body.indexOf('\n',consumed);
                require(nl>=0 && nl<end.mark);
                Sample next=new Sample(body,consumed,nl);
                require(next.t>lab.time && (current==null?next.t==TICK:next.t>current.t) && next.t<=end.through);
                advance(next.t-TICK);
                current=next;
                consumed=nl+1;
            }
            require(consumed==end.mark);
            advance(end.through);
            if (!end.reason.isEmpty()) {
                require(!lab.stopped);
                lab.liveTick(0,0,0,0,0,0,end.reason);
                if (replay!=null) replay.append(',').append(lab.snapshot());
            }
            require(lab.stopped==(!end.reason.isEmpty() || end.through==LIMIT));
            if (lab.stopped) check(lab.off(),"nonzero terminal vector");
        }
        String response() {
            return "{\"format\":\"DL1\",\"limit\":"+LIMIT+",\"pathMm\":"+Math.round(pathCm*10)+
                ",\"checks\":"+recounts+",\"wrong\":"+wrongChecks+",\"mismatchMs\":"+mismatchMs+
                ",\"cancels\":"+cancellations+",\"conflicts\":"+conflicts+
                (replay==null?",\"frame\":"+lab.snapshot():",\"frames\":["+replay+"]")+"}";
        }
        @Override public void close() {
            lab.finish();
            check(lab.released && lab.off(),"DL1 disposal");
        }
    }

    /** One bounded, purely virtual cursor for the most recent uninterrupted input. */
    static final class Cursor implements AutoCloseable {
        private String prior;
        private Run run;
        long ticks;
        private boolean extendsPrior(String code,End end) {
            if (run==null || run.lab.stopped || run.lab.time>end.through ||
                end.mark<run.consumed || !code.regionMatches(0,prior,0,run.consumed)) return false;
            if (end.mark==run.consumed) return true;
            return new Sample(code,run.consumed,code.indexOf('\n',run.consumed)).t>run.lab.time;
        }
        synchronized String frame(String code) {
            boolean keep=false;
            try {
                End end=new End(code);
                if (!extendsPrior(code,end)) {
                    close();
                    run=new Run(code,false,false);
                }
                int before=run.work;
                run.apply(code,end);
                ticks+=run.work-before;
                String result=run.response();
                prior=code;
                keep=!run.lab.stopped;
                return result;
            } finally { if (!keep) close(); }
        }
        @Override public synchronized void close() {
            if (run!=null) run.close();
            run=null; prior=null;
        }
    }

    static String review(String code,boolean csv) {
        End end=new End(code);
        require(end.through==LIMIT || !end.reason.isEmpty());
        Run run=new Run(code,!csv,csv);
        try { run.apply(code,end); }
        finally { run.close(); }
        return csv?run.lab.csvText():run.response();
    }

    private LiveLab() {}
}

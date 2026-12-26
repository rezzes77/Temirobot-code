package org.firstinspires.ftc.teamcode;

import static org.firstinspires.ftc.teamcode.BlackBallConfig.*;

public final class BlackBallTracker {
    static final class Ball {
        final double x,y,d;
        Ball(double x,double y,double d) { this.x=x; this.y=y; this.d=d; }
        double score() { return WEIGHT_SIZE*d+WEIGHT_LOW*y-TURN_COST*Math.abs(x-CENTER_X); }
        double progress() { return y+1.6*d; }
        boolean near() { return y>=NEAR_Y && d>=NEAR_D && Math.abs(x-CENTER_X)<=NEAR_X; }
        boolean matches(Ball b) {
            return Math.abs(x-b.x)<=MATCH_X && Math.abs(y-b.y)<=MATCH_Y &&
                    Math.max(d,b.d)<=MATCH_RATIO*Math.min(d,b.d);
        }
        Ball smooth(Ball b) {
            return new Ball(x+ALPHA*(b.x-x),y+ALPHA*(b.y-y),d+ALPHA*(b.d-d));
        }
    }
    static final class Frame {
        final long sequence, received;
        final int age;
        final Ball[] balls;
        Frame(long seq,long now,int latency,Ball[] candidates) {
            sequence=seq; received=now; age=latency; balls=candidates;
        }
        long ageAt(long now) { return age+(now-received); }
        static Frame decode(long now, double stale, int pipeline, boolean valid, double[] v) {
            if (pipeline!=PIPELINE || !(stale>=0 && stale<=FRAME_MS) || v==null ||
                    v.length!=8 || v[0]!=PROTOCOL || !(v[1]>=1 && v[1]<=1000000 && v[1]==(int)v[1]))
                return null;
            Ball[] result=new Ball[v[7]!=0 ? 2 : v[4]!=0 ? 1 : 0];
            for (int i=0;i<2;i++) {
                int j=2+3*i;
                double x=v[j],y=v[j+1],d=v[j+2];
                if (i>=result.length) {
                    if (x!=0 || y!=0 || d!=0) return null;
                } else {
                    if (!valid || !(x>=-1 && x<=1 && y>0 && y<=1 && d>0 && d<=.5)) return null;
                    result[i]=new Ball(x,y,d);
                }
            }
            return new Frame((long)v[1],now,(int)Math.ceil(stale),result);
        }
    }
    static final class Stream {
        Frame last;
        double lastStamp;
        Frame receive(long now,double ts,Frame frame) {
            if (frame==null || !(ts>=0 && ts<Double.POSITIVE_INFINITY)) return null;
            if (last!=null) {
                if (ts<lastStamp) return null;
                if (frame.sequence==last.sequence || ts==lastStamp) return last;
                if (frame.sequence<last.sequence && !(last.sequence>999000 && frame.sequence<1000))
                    return null;
            }
            lastStamp=ts;
            last=frame;
            return frame;
        }
    }
    Ball target, neighbor;
    int hits, closeHits;
    long seen=-1;
    boolean visible, locked;
    void reset() { target=neighbor=null; hits=closeHits=0; visible=locked=false; seen=-1; }
    void update(Frame frame,long now) {
        if (seen>=0 && now-seen>HOLD_MS) reset();
        Ball best=null;
        double high=-Double.MAX_VALUE;
        for (Ball ball:frame.balls) {
            boolean match=target!=null && target.matches(ball);
            if (locked && !match) continue;
            double score=ball.score();
            if (match) {
                double cost=Math.abs(target.x-ball.x)+Math.abs(target.y-ball.y)+Math.abs(target.d-ball.d);
                score=locked ? -cost : score+TRACK_BONUS-cost*.35;
            }
            if (score>high) { best=ball; high=score; }
        }
        visible=best!=null;
        if (!visible) {
            hits=closeHits=0;
            if (!locked) reset();
            return;
        }
        boolean same=target!=null && target.matches(best);
        hits=same ? hits+1 : 1;
        target=same ? target.smooth(best) : best;
        locked=locked || hits>=CONFIRM;
        closeHits=best.near() && target.near() ? closeHits+1 : 0;
        seen=now;
        neighbor=null;
        for (Ball other:frame.balls) {
            if (other!=best && Math.abs(other.x-best.x)<NEIGHBOR_X &&
                    Math.abs(other.y-best.y)<NEIGHBOR_Y &&
                    Math.hypot(other.x-best.x,other.y-best.y)>Math.max(other.d,best.d))
                neighbor=other;
        }
    }
}

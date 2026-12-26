package tests.sim;

import java.util.Arrays;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import static tests.sim.Arena.*;

/** Visibility graph for the three support scripts and simulated human planning.
 * The main autonomous controller follows its own fixed course, without these shortcuts. */
final class LanePlanner {
    private static final double[][] NODES={
        {20,21},{59,26},{97,37},{154,53},{96,109},{125,94},{35,82},
        {43,122},{25,162},{66,172},{94,173},{22,217},{94,215},{60,230},
        {29,249},{93,255},{143,266},{60,277},{95,292},{25,303},{70,330},
        {139,314},{32,342},{92,333},{152,339}
    };
    private static final int FIXED=NODES.length, N=FIXED+10, START=N-2, END=N-1;
    private static final double[][] EDGES=edges();
    private final double[] x=new double[N],y=new double[N],cost=new double[N];
    private final boolean[] done=new boolean[N];
    private final int[] first=new int[N];
    private final Robot bot,ally;
    private int refresh;
    private double destX=-1,destY=-1,targetX,targetY,allyX,allyY;
    private boolean available;
    LanePlanner(Field f,Robot bot) {
        this.bot=bot; ally=f.robots[bot.id^1];
        for (int i=0;i<FIXED;i++) { x[i]=NODES[i][0]; y[i]=NODES[i][1]; }
    }

    private static double[][] edges() {
        double[][] d=new double[FIXED][FIXED];
        for (int i=0;i<FIXED;i++) {
            double x=NODES[i][0],y=NODES[i][1];
            check(safeCenter(x,y) && x<=MID-ROBOT_R,"lane anchor");
            for (int j=0;j<i;j++) {
                double u=NODES[j][0],v=NODES[j][1];
                if (straight(x,y,u,v)) d[i][j]=d[j][i]=Math.hypot(x-u,y-v);
            }
        }
        return d;
    }
    /** Left half only. Reject segments that enter the buffered central rectangle. */
    private static boolean straight(double a,double b,double c,double d) {
        if (segmentSq(FX[0],FY[0],a,b,c,d)<sq(ROBOT_R+FLOWER_R+.2)
            || segmentSq(FX[1],FY[1],a,b,c,d)<sq(ROBOT_R+FLOWER_R+.2)) return false;
        double wall=FRAME_X-ROBOT_R-.25,low=FRAME_Y-ROBOT_R-.25,high=SIZE-low;
        if (Math.max(a,c)<wall || Math.max(b,d)<low || Math.min(b,d)>high) return true;
        if (a>=wall && c>=wall) return false;
        double crossing=b+(d-b)*(wall-a)/(c-a);
        double other=a>=wall?b:d;
        return (crossing<low && other<low) || (crossing>high && other>high);
    }
    static boolean inside(double u,double v) {
        return u>=ROBOT_R+.5 && u<=MID-ROBOT_R-1 && v>=ROBOT_R+.5 && v<=SIZE-ROBOT_R-.5
            && (u<FRAME_X-ROBOT_R-1 || v<FRAME_Y-ROBOT_R-1 || v>SIZE-FRAME_Y+ROBOT_R+1)
            && sq(u-FX[0])+sq(v-FY[0])>sq(ROBOT_R+FLOWER_R+1)
            && sq(u-FX[1])+sq(v-FY[1])>sq(ROBOT_R+FLOWER_R+1);
    }
    private double edge(int a,int b) {
        double len;
        if (a<FIXED && b<FIXED) len=EDGES[a][b];
        else if (!straight(x[a],y[a],x[b],y[b])) return 0;
        else len=Math.hypot(x[a]-x[b],y[a]-y[b]);
        if (len<=.01) return 0;
        double gap=2*ROBOT_R+2;
        double clear=segmentSq(allyX,allyY,x[a],y[a],x[b],y[b]);
        if (clear>=sq(gap)) return len;
        if (a==START && clear>=sq(2*ROBOT_R+.24)
                && clear+1e-5>=sq(x[a]-allyX)+sq(y[a]-allyY)) return len;
        return 0;
    }
    private void route(int t,double u,double v) {
        destX=u; destY=v; refresh=t+600; available=false;
        allyX=ally.localX(); allyY=ally.localY();
        x[START]=bot.localX(); y[START]=bot.localY();
        x[END]=u; y[END]=v;
        if (edge(START,END)>0) {
            targetX=u; targetY=v; available=true; return;
        }
        Arrays.fill(done,false); Arrays.fill(cost,Double.POSITIVE_INFINITY);
        for (int j=0;j<8;j++) {
            int i=FIXED+j;
            x[i]=allyX+50*Math.cos(j*Math.PI*.25); y[i]=allyY+50*Math.sin(j*Math.PI*.25);
            done[i]=!inside(x[i],y[i]);
        }
        cost[START]=0;
        for (int k=0;k<N;k++) {
            int a=-1;
            double best=Double.POSITIVE_INFINITY;
            for (int j=0;j<N;j++) if (!done[j] && cost[j]<best) { best=cost[j]; a=j; }
            if (a<0) return;
            if (a==END) {
                int next=first[END];
                targetX=x[next]; targetY=y[next]; available=true; return;
            }
            done[a]=true;
            for (int j=0;j<N;j++) if (!done[j] && cost[j]>best) {
                double d=edge(a,j);
                if (d>0 && best+d<cost[j]) {
                    cost[j]=best+d;
                    first[j]=(a==START || cost[a]<3.5)?j:first[a];
                }
            }
        }
    }
    void reset() { refresh=0; }
    boolean drive(int t,double u,double v,double tolerance) {
        double a=bot.localX(),b=bot.localY();
        if (sq(u-a)+sq(v-b)<=sq(tolerance)) { bot.command(0,0); return bot.stationary(); }
        if (t>=refresh || destX!=u || destY!=v || bot.blocked || (available && sq(targetX-a)+sq(targetY-b)<=9))
            route(t,u,v);
        if (!available) {
            bot.command(0,0); bot.yieldTicks++;
            return false;
        }
        double dest=bot.pose.bearing(flip(bot.side,targetX),flip(bot.side,targetY));
        double dist=Math.hypot(targetX-a,targetY-b);
        double speed=Math.min(bot.speed,Math.min(3.2*dist,Math.sqrt(310*dist)));
        bot.command(Math.abs(dest)>.7?0:speed*Math.max(0,Math.cos(2*dest)),5.2*dest);
        return false;
    }
    boolean face(double x,double y) {
        double e=bot.pose.bearing(x,y);
        if (Math.abs(e)<=.14 || bot.pose.to(x,y)<1) { bot.command(0,0); return bot.stationary(); }
        bot.command(0,Pose2.wrap(e)*5.2); return false;
    }
}

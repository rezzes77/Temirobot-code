package tests.sim;

import org.firstinspires.ftc.teamcode.config.Profile.Alliance;
import org.firstinspires.ftc.teamcode.navigation.Pose2;
import org.firstinspires.ftc.teamcode.navigation.WaypointFollower.Point;
import org.firstinspires.ftc.teamcode.rules.BioBuzz;

/** Nominal cm in the audience frame, +Y away. Local side 1 uses a half turn, never a reflection. */
final class Arena {
    static final double SIZE=365.75, MID=SIZE/2, TILE=SIZE/6;
    static final double LZ_CENTER=4.5*TILE, LZ_HALF=29.2, LZ_DEPTH=27.95;
    static final double GARDEN_WIDTH=58.4, GARDEN_DEPTH=5.1;
    static final double FRAME_X=MID-125.65/2, FRAME_Y=MID-98.95/2;
    static final double HIVE_X=MID-64.75/2;
    // Simplified synthetic plan footprint, not measured robot geometry or a field survey.
    static final double ROBOT_R=18, FLOWER_R=6.3, CELL_DY=31;
    static final double[] FX={2*TILE,7.6,4*TILE,SIZE-7.6};
    static final double[] FY={SIZE-7.6,2*TILE,7.6,4*TILE};
    static final int TOTAL=BioBuzz.POLLEN+2*BioBuzz.NECTAR_PER_SIDE;
    static final int MS=100;
    static final double DT=MS/1000.0;

    private Arena() {}
    static double sq(double x) { return x*x; }
    static double clamp(double x,double low,double high) { return Math.min(high,Math.max(low,x)); }
    static Alliance team(int side) {
        if (side<0 || side>1) throw new IllegalArgumentException("team");
        return side==0 ? Alliance.RED : Alliance.BLUE;
    }
    static double flip(int side,double coordinate) { return side==0 ? coordinate : SIZE-coordinate; }
    static Pose2 pose(int side,double x,double y,double heading) {
        return new Pose2(flip(side,x),flip(side,y),heading+(side==0?0:Math.PI));
    }
    static Point point(int side,double x,double y,double radius) {
        return new Point(flip(side,x),flip(side,y),radius);
    }
    static Point park(int id) {
        return point(id/2,30,(id&1)==0 ? LZ_CENTER+24 : LZ_CENTER-24,3.5);
    }
    static double hiveX(int side) { return flip(side,HIVE_X); }
    static double hiveY(int side,int tips) { return flip(side,MID+((tips&1)==0 ? -CELL_DY : CELL_DY)); }
    static int cluster(int side,int tips) {
        if (side==0) return (tips&1)==0 ? 34 : 30;
        return (tips&1)==0 ? 42 : 38;
    }
    static boolean touches(double x,double y,double r,double x0,double x1,double y0,double y1) {
        return sq(x-clamp(x,x0,x1))+sq(y-clamp(y,y0,y1))<=sq(r);
    }
    static boolean lz(int side,double x,double y,double r) {
        return touches(flip(side,x),flip(side,y),r,0,LZ_DEPTH,LZ_CENTER-LZ_HALF,LZ_CENTER+LZ_HALF);
    }
    static boolean garden(int side,double x,double y,double r) {
        return touches(flip(side,x),flip(side,y),r,0,GARDEN_WIDTH,0,GARDEN_DEPTH);
    }
    static boolean wall(Pose2 p) {
        return Math.min(Math.min(p.x,p.y),SIZE-Math.max(p.x,p.y))<=ROBOT_R+1e-7;
    }
    static boolean safeCenter(double x,double y) {
        if (!(x>=ROBOT_R && y>=ROBOT_R && x<=SIZE-ROBOT_R && y<=SIZE-ROBOT_R)
                || touches(x,y,ROBOT_R,FRAME_X,SIZE-FRAME_X,FRAME_Y,SIZE-FRAME_Y)) return false;
        for (int i=0;i<FX.length;i++) if (sq(x-FX[i])+sq(y-FY[i])<=sq(ROBOT_R+FLOWER_R)) return false;
        return true;
    }
    static boolean safeStart(int id,Pose2 p) {
        int side=id/2;
        return BioBuzz.start(team(side),flip(side,p.x)+ROBOT_R<=MID ? team(side):Alliance.UNKNOWN,
            BioBuzz.PRELOAD,0,safeCenter(p.x,p.y),wall(p),false,lz(side,p.x,p.y,ROBOT_R),false,false,true);
    }
    static double segmentSq(double x,double y,double a,double b,double c,double d) {
        double dx=c-a,dy=d-b,dd=dx*dx+dy*dy;
        double t=dd==0 ? 0 : clamp(((x-a)*dx+(y-b)*dy)/dd,0,1);
        return sq(a+t*dx-x)+sq(b+t*dy-y);
    }
    static void check(boolean valid,String label) {
        if (!valid) throw new IllegalStateException(label);
    }
}

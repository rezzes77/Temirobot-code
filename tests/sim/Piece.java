package tests.sim;

import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import static tests.sim.Arena.*;

/** Identity is stable even when a piece leaves a tipped CELL, rolls and is picked up again. */
final class Piece {
    enum Place { CARGO, FLOWER, CELL, RESERVE, FLOOR, TRANSIT, FALL, ROLL }
    final int id;
    final Element type;
    final double r;
    Place place;
    int owner, layer;
    double x,y,z;
    private double vx,vy,vz;
    int start,duration,cellAtStart,fromRobot;
    double x0,y0,tx,ty;
    boolean inside;
    Piece(int id) {
        this.id=id;
        type=id<40?Element.POLLEN:id<48?Element.RED_NECTAR:Element.BLUE_NECTAR;
        r=type==Element.POLLEN?3.55:4.55;
    }
    void set(Place next,int index,double a,double b,double h) {
        place=next; owner=index; x=a; y=b; z=h;
        layer=0; vx=vy=vz=0;
    }
    void loose(double a,double b) { set(Place.FLOOR,-1,a,b,r); }
    boolean moving() { return place==Place.FALL || place==Place.ROLL || place==Place.TRANSIT; }
    void fall(int t,double a,double b,double h,double dx,double dy) {
        set(Place.FALL,-1,clamp(a,r,SIZE-r),clamp(b,r,SIZE-r),h);
        start=t; vx=dx; vy=dy;
    }
    /** Contact model after leaving the scoring mechanism. CGS units.
     * Horizontal terminal error/transfer time in Field are separate statistical assumptions. */
    void settle(double braking) {
        if (place==Place.FALL) {
            z+=vz*DT-.5*981*DT*DT; vz-=981*DT;
            if (z<=r) {
                z=r;
                vz=Math.max(0,-vz*.19);
                vx*=.78; vy*=.78;
                if (vz<65) { vz=0; place=Place.ROLL; }
            }
        }
        if (place==Place.ROLL) {
            double speed=Math.sqrt(vx*vx+vy*vy);
            if (speed<=braking*DT) { loose(x,y); return; }
            double f=1-braking*DT/speed;
            vx*=f; vy*=f;
        }
        x+=vx*DT; y+=vy*DT;
        if (x<r || x>SIZE-r) { x=clamp(x,r,SIZE-r); vx*=-.43; }
        if (y<r || y>SIZE-r) { y=clamp(y,r,SIZE-r); vy*=-.43; }
    }
    void repulse(Piece b) {
        // Project equal-mass floor contacts along the normal, no tangential impulse.
        double dx=b.x-x,dy=b.y-y,sum=r+b.r;
        if (Math.abs(dx)>=sum || Math.abs(dy)>=sum || dx*dx+dy*dy>=sum*sum) return;
        double length=Math.sqrt(dx*dx+dy*dy);
        double nx=length<1e-8?1:dx/length,ny=length<1e-8?0:dy/length;
        double push=(sum-length)*.501;
        x=clamp(x-push*nx,r,SIZE-r); y=clamp(y-push*ny,r,SIZE-r);
        b.x=clamp(b.x+push*nx,b.r,SIZE-b.r); b.y=clamp(b.y+push*ny,b.r,SIZE-b.r);
        double rel=(vx-b.vx)*nx+(vy-b.vy)*ny;
        if (rel<=0) return;
        double impulse=rel*.66;
        vx-=impulse*nx; vy-=impulse*ny;
        b.vx+=impulse*nx; b.vy+=impulse*ny;
        if (b.place==Place.FLOOR) b.place=Place.ROLL;
    }
}

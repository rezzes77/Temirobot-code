package org.firstinspires.ftc.teamcode.vision;

/** Pixel centres use (0,0) at upper left. Camera +right,+down,+forward.
 * Body +forward,+left,+up. Yaw left positive, pitch down positive, roll about forward.
 * Full-frame resize only. Unknown crop, zoom or orientation invalidates this lens.
 */
public final class CameraGeometry {
    public static final class Ray {
        public final double right, down, leftDeg, upDeg;
        private Ray(double x,double y) {
            right=x; down=y;
            leftDeg=-Math.toDegrees(Math.atan(x));
            upDeg=-Math.toDegrees(Math.atan2(y,Math.hypot(1,x)));
        }
    }

    public static final class Lens {
        public final int width, height;
        public final double fx,fy,cx,cy;
        private final double k1,k2,p1,p2,k3;
        public Lens(int width,int height,double fx,double fy,double cx,double cy,
                    double k1,double k2,double p1,double p2,double k3) {
            if (width<80 || width>4096 || height<60 || height>4096
                    || !(fx > width*.1 && fy > height*.1 && fx < width*8 && fy < height*8
                    && cx>=0 && cx<width && cy>=0 && cy<height && Math.abs(k1)<=4
                    && Math.abs(k2)<=4 && Math.abs(k3)<=4 && Math.abs(p1)<=.25 && Math.abs(p2)<=.25))
                throw new IllegalArgumentException("intrinsics");
            this.width=width; this.height=height;
            this.fx=fx; this.fy=fy; this.cx=cx; this.cy=cy;
            this.k1=k1; this.k2=k2; this.p1=p1; this.p2=p2; this.k3=k3;
        }
        public Ray ray(double u,double v,int w,int h) {
            if (w<80 || h<60 || w>4096 || h>4096 || w*height!=h*width
                    || !(u>=0 && u<w && v>=0 && v<h)) return null;
            double xd=((u+.5)*width/w-.5-cx)/fx, yd=((v+.5)*height/h-.5-cy)/fy;
            double x=xd, y=yd;
            for (int i=0;i<10;i++) {
                double r2=x*x+y*y, radial=1+r2*(k1+r2*(k2+r2*k3));
                if (!(radial>.2 && radial<5)) return null;
                double dx=2*p1*x*y+p2*(r2+2*x*x), dy=2*p2*x*y+p1*(r2+2*y*y);
                double nx=(xd-dx)/radial, ny=(yd-dy)/radial;
                if (Math.abs(nx-x)+Math.abs(ny-y)<1e-7) return new Ray(nx,ny);
                x=nx; y=ny;
            }
            return null;
        }
    }

    public static final class BodyPoint {
        public final double forwardCm,leftCm,upCm;
        private BodyPoint(double forward,double left,double up) {
            forwardCm=forward; leftCm=left; upCm=up;
        }
        public double rangeCm() { return Math.hypot(forwardCm,leftCm); }
        public double bearingDeg() { return Math.toDegrees(Math.atan2(leftCm,forwardCm)); }
    }

    /** A mount can only be constructed from explicitly supplied measurements. */
    public static final class Mount {
        private final double x,y,z,cy,sy,cp,sp,cr,sr;
        public Mount(double forwardCm,double leftCm,double heightCm,
                     double yawLeftDeg,double pitchDownDeg,double rollDeg) {
            if (!(Math.abs(forwardCm)<100 && Math.abs(leftCm)<100 && heightCm>0 && heightCm<100
                  && Math.abs(yawLeftDeg)<=180 && Math.abs(pitchDownDeg)<=90 && Math.abs(rollDeg)<=180))
                throw new IllegalArgumentException("camera mount");
            x=forwardCm; y=leftCm; z=heightCm;
            cy=Math.cos(Math.toRadians(yawLeftDeg)); sy=Math.sin(Math.toRadians(yawLeftDeg));
            cp=Math.cos(Math.toRadians(pitchDownDeg)); sp=Math.sin(Math.toRadians(pitchDownDeg));
            cr=Math.cos(Math.toRadians(rollDeg)); sr=Math.sin(Math.toRadians(rollDeg));
        }

        public BodyPoint fromCamera(double rightCm,double downCm,double forwardCm) {
            if (!(Math.abs(rightCm)<=1000 && Math.abs(downCm)<=1000 && forwardCm>0 && forwardCm<=1000))
                return null;
            double left=-rightCm*cr+downCm*sr, up=-rightCm*sr-downCm*cr;
            double f=forwardCm*cp+up*sp, u=up*cp-forwardCm*sp;
            return new BodyPoint(x+f*cy-left*sy, y+f*sy+left*cy, z+u);
        }

        /** Only applicable to an object known independently to rest on a level floor. */
        public BodyPoint floor(Ray ray,double centerHeightCm) {
            if (ray==null || !(centerHeightCm>=0 && centerHeightCm<z)) return null;
            BodyPoint p=fromCamera(ray.right,ray.down,1);
            if (p==null || !(p.upCm<z-.04)) return null; // too close to horizon
            double scale=(z-centerHeightCm)/(z-p.upCm);
            if (!(scale>0 && scale<=500)) return null;
            return fromCamera(ray.right*scale,ray.down*scale,scale);
        }
    }

    private CameraGeometry() {}
    /** Prior LL3A /cal-default from the team's BB9.5 setup. For display, not a mounting calibration. */
    public static final Lens LL3A_REFERENCE = new Lens(1280,960,1221.445,1223.398,637.226,502.549,
        .17716814022120847,-.4573406421907695,.002752733239126054,.00036002841308005,.17825941966394934);
}

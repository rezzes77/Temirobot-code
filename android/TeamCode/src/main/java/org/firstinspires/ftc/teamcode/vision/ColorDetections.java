package org.firstinspires.ftc.teamcode.vision;

import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;

/** Decode only complete BB26.2 frames. Compact output is a preview, never a control input. */
public final class ColorDetections {
    public static final int SIGNATURE = 7602, MAX_SEQUENCE = 1_000_000, LIMIT = 4;
    public static final int OVERLOAD = 1, FORMAT = 2, BLUE_UNCERTAIN = 4;
    private static final Element[] TYPES = {Element.UNKNOWN,Element.POLLEN,Element.RED_NECTAR,Element.BLUE_NECTAR};

    public static final class Detection {
        public final Element type;
        public final long captureMs;
        public final double u,v,diameterFraction,confidence;
        public final double xPx,yPx,diameterPx;
        public final CameraGeometry.Ray ray;
        private Detection(double[] d,int offset,int w,int h,long at,CameraGeometry.Lens lens) {
            type=TYPES[(int)d[offset]];
            captureMs=at;
            u=d[offset+1]; v=d[offset+2];
            diameterFraction=d[offset+3]; confidence=d[offset+4];
            xPx=w==0 ? Double.NaN : u*w-.5;
            yPx=h==0 ? Double.NaN : v*h-.5;
            diameterPx=w==0 ? Double.NaN : diameterFraction*w;
            ray=lens==null || w==0 ? null : lens.ray(xPx,yPx,w,h);
        }
    }

    public final int sequence,total,width,height,flags,overlay;
    public final boolean compact;
    private final Detection[] detections;
    private final int[] counts;

    private ColorDetections(double[] data, int w,int h,boolean compact,long captureMs,CameraGeometry.Lens lens) {
        this.compact=compact;
        sequence=(int)data[1]; total=(int)data[2]; width=w; height=h;
        flags=compact ? 0 : (int)data[14];
        overlay=compact ? -1 : (int)data[15];
        counts=compact ? new int[]{0,-1,-1,-1} : new int[]{0,(int)data[10],(int)data[11],(int)data[12]};
        detections=new Detection[compact ? Math.min(total,1) : Math.min(total,LIMIT)];
        for (int i=0;i<detections.length;i++)
            detections[i]=new Detection(data,start(i),w,h,captureMs,lens);
    }

    public int visible() { return detections.length; }
    public Detection at(int i) { return detections[i]; }
    public int count(Element type) {
        for (int i=1;i<TYPES.length;i++) if (TYPES[i]==type) return counts[i];
        return -1;
    }
    public boolean complete() { return !compact && flags==0 && total==visible(); }

    public Detection best(Element type) {
        Detection best=null;
        for (Detection d : detections) {
            if (d.type!=type) continue;
            if (best==null || d.confidence*d.diameterFraction > best.confidence*best.diameterFraction) best=d;
        }
        return best;
    }

    private static boolean integer(double v,int lo,int hi) {
        return v>=lo && v<=hi && v==(int)v;
    }
    private static int start(int i) { return i==0 ? 3 : 16+(i-1)*5; }
    private static boolean empty(double[] d,int from,int end) {
        for (int i=from;i<end;i++) if (d[i]!=0) return false;
        return true;
    }

    /** Malformed objects reject the entire snapshot, including valid-looking first objects. */
    public static ColorDetections decode(double[] d,long at,CameraGeometry.Lens lens) {
        if (at<0 || d==null || (d.length!=8 && d.length!=32) || d[0]!=SIGNATURE
             || !integer(d[1],1,MAX_SEQUENCE) || !integer(d[2],0,12)) return null;
        for (double v:d) if (!Double.isFinite(v)) return null;
        boolean compact=d.length==8 || empty(d,8,32);
        int total=(int)d[2], width=0, height=0;
        if (!compact) {
            if (!integer(d[8],80,4096) || !integer(d[9],60,4096)
                    || !integer(d[10],0,12) || !integer(d[11],0,12) || !integer(d[12],0,12)
                    || d[10]+d[11]+d[12]!=total || d[13]!=Math.min(total,LIMIT)
                    || !integer(d[14],0,7) || !integer(d[15],0,3) || d[31]!=-d[1]) return null;
            width=(int)d[8]; height=(int)d[9];
        }
        int p=0,r=0,b=0;
        for (int i=0;i<(compact?1:LIMIT);i++) {
            int j=start(i);
            if (i>=total) {
                if (!empty(d,j,j+5)) return null;
                continue;
            }
            double u=d[j+1],v=d[j+2],size=d[j+3],q=d[j+4];
            if (!integer(d[j],1,3) || !(u>0 && u<1 && v>0 && v<1
                    && size>0 && size<=.561 && q>=.50 && q<=1)) return null;
            if (!compact && !(u*width>=.5 && u*width<=width-.5 && v*height>=.5
                    && v*height<=height-.5 && size*width>=5.5)) return null;
            if (d[j]==1) p++; else if (d[j]==2) r++; else b++;
            for (int k=0;k<i;k++) {
                int prev=start(k);
                if (d[prev+1]==u && d[prev+2]==v) return null;
            }
        }
        if (!compact && (p>d[10] || r>d[11] || b>d[12])) return null;
        return new ColorDetections(d,width,height,compact,at,lens);
    }
}

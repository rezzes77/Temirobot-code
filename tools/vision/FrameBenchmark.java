package org.firstinspires.ftc.teamcode.vision;

import java.io.*;
import java.util.List;
import java.util.Locale;

import org.firstinspires.ftc.teamcode.camera.PollenDetector;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Desktop OpenCV/JNI replay of the original and production Java paths on identical bytes. */
public final class FrameBenchmark {
    public static void main(String[] args) throws Exception {
        String nativePath = System.getProperty("vision.native");
        if (nativePath == null) nu.pattern.OpenCV.loadLocally();
        else System.load(nativePath);
        if (!Core.VERSION.equals(Core.getVersionString())) throw new IOException("JNI version mismatch");
        System.err.println("OpenCV Java=" + Core.VERSION + " JNI=" + Core.getVersionString());
        Core.setNumThreads(1);
        System.out.println("scene,step,color,legacy,current,id,angle,range,status,color_us,legacy_us,current_us");
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(new FileInputStream(args[0])))) {
            int n = input.readInt();
            for (int scene=0; scene<n; scene++) replay(input,scene);
            if (input.read() != -1) throw new IOException("trailing data");
        }
        inputChecks();
    }

    private static void requireHazard(PollenDetector detector, Mat image, BallObservation.Kind expected) {
        List<BallObservation> detections = detector.detect(image);
        if (detections.size() != 1 || detections.get(0).kind != expected) {
            throw new AssertionError("Expected a single " + expected + " veto");
        }
    }

    /** Camera owns the image. Detector must not draw on it, release it, or trust malformed bytes. */
    private static void inputChecks() {
        CameraConfig cfg = new CameraConfig();
        Mat rgb = new Mat(480,640,CvType.CV_8UC3,new Scalar(255,0,0));
        Mat rgba = new Mat(480,640,CvType.CV_8UC4,new Scalar(0,0,255,123));
        Mat gray = new Mat(480,640,CvType.CV_8UC1);
        Mat rotated = new Mat(640,480,CvType.CV_8UC3);
        Mat wrongDepth = new Mat(480,640,CvType.CV_16UC3);
        Mat empty = new Mat();
        Mat original = new Mat();
        try (PollenDetector detector = new PollenDetector(cfg)) {
            for (Mat bad : new Mat[]{null,empty,rotated,gray,wrongDepth}) {
                requireHazard(detector,bad,BallObservation.Kind.UNCERTAIN);
            }
            requireHazard(detector,rgb,BallObservation.Kind.RED_NECTAR);
            rgba.copyTo(original);
            requireHazard(detector,rgba,BallObservation.Kind.BLUE_NECTAR);
            if (rgba.empty() || Core.norm(original,rgba,Core.NORM_INF)!=0) {
                throw new AssertionError("SDK frame modified");
            }
            rgb.setTo(new Scalar(127,127,127));
            for (int y=140;y<=420;y+=40) {
                for (int x=100;x<=460;x+=40) {
                    Imgproc.circle(rgb,new Point(x,y),10,new Scalar(245,215,12),-1);
                }
            }
            requireHazard(detector,rgb,BallObservation.Kind.UNCERTAIN);
            rgb.setTo(new Scalar(127,127,127));
            if (!detector.detect(rgb).isEmpty()) throw new AssertionError("stale contour");
        } finally {
            rgb.release(); rgba.release(); gray.release(); rotated.release();
            wrongDepth.release(); empty.release(); original.release();
        }
        System.err.println("PollenDetector PASS malformed inputs, RGB/RGBA, ownership, contour limit, recovery");
    }

    private static void replay(DataInputStream input, int scene) throws Exception {
        int width = input.readInt(), channels = input.readInt(), steps = input.readInt();
        if ((width != 640 && width != 320) || (channels != 3 && channels != 4)
                || steps < 1 || steps > 1000) throw new IOException("invalid geometry");
        int height = width * 3 / 4;
        CameraConfig cfg = new CameraConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.calibrated = cfg.pollenCalibrated = true;
        cfg.fx = cfg.fy = width * .78125;
        cfg.cx = width * .5;
        cfg.cy = height * .5;
        cfg.heightCm = 20;
        cfg.pitchDownDeg = cfg.rollDeg = cfg.cameraLeftCm = cfg.cameraForwardCm = cfg.yawDeg = 0;
        cfg.stopCm = 50;
        cfg.reachCm = 55;
        cfg.intakeHalfWidthCm = 4;
        cfg.maxRangeCm = 200;
        BallChaseController tracker = new BallChaseController(cfg);
        BallDetectionConfig old = BallDetectionConfig.yellowTest();
        BallDetector baseline = new BallDetector(old);
        Mat image = new Mat(height,width,channels==4 ? CvType.CV_8UC4 : CvType.CV_8UC3);
        Mat hsv = new Mat(), mask = new Mat();
        byte[] bytes = new byte[width * height * channels];
        try (PollenDetector seasonal = new PollenDetector(cfg)) {
            for (int step=0;step<steps;step++) {
                input.readFully(bytes);
                image.put(0,0,bytes);
                long a = System.nanoTime();
                Imgproc.cvtColor(image,hsv,Imgproc.COLOR_RGB2HSV);
                Core.inRange(hsv,new Scalar(18,110,55),new Scalar(36,255,255),mask);
                boolean color = Core.countNonZero(mask)>=90.0*width*width/(640*640);
                long b = System.nanoTime();
                boolean original = false;
                for (BallDetection d : baseline.detect(image)) {
                    if (d.centerY + d.radiusPx >= old.floorTop * height) original = true;
                }
                long c = System.nanoTime();
                List<BallObservation> obs = seasonal.detect(image);
                long now = 40L * (step+1);
                VisionSample result = tracker.observe(now, scene+1, step+1, now, obs);
                long d = System.nanoTime();
                System.out.printf(Locale.ROOT,"%d,%d,%d,%d,%d,%d,%.5f,%.5f,%s,%.1f,%.1f,%.1f%n",
                        scene,step,color?1:0,original?1:0,result.pollenStable?1:0,result.trackId,
                        result.bearingDeg,result.rangeCm,result.status,(b-a)*.001,(c-b)*.001,(d-c)*.001);
            }
        } finally {
            baseline.release();
            image.release(); hsv.release(); mask.release();
        }
    }
}

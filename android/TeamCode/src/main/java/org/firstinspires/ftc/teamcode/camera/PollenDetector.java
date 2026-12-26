package org.firstinspires.ftc.teamcode.camera;

import java.util.ArrayList;
import java.util.List;

import org.firstinspires.ftc.teamcode.vision.BallObservation;
import org.firstinspires.ftc.teamcode.vision.BallObservation.Kind;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** RGB(A) only. Compact yellowTest path, plus explicit colour vetoes.
 * One camera thread owns this instance and all its scratch Mats. Never release the SDK frame. */
public final class PollenDetector implements AutoCloseable {
    private final CameraConfig config;
    private final Mat hsv = new Mat(), mask = new Mat(), hierarchy = new Mat();
    private final MatOfPoint2f points = new MatOfPoint2f();
    private final Point center = new Point();
    private final float[] radius = new float[1];
    private final Mat open = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(3, 3));
    private final Mat close;
    private final List<MatOfPoint> contours = new ArrayList<>();
    private final Scalar yellowLow, yellowHigh;

    public PollenDetector(CameraConfig c) {
        config = c;
        int side = c.width == 640 ? 7 : 3;
        close = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(side, side));
        yellowLow = new Scalar(c.yellowHMin, c.yellowSMin, c.yellowVMin);
        yellowHigh = new Scalar(c.yellowHMax, 255, 255);
    }

    private boolean hazard(int lo, int hi) {
        Core.inRange(hsv, new Scalar(lo, 75, 40), new Scalar(hi, 255, 255), mask);
        return Core.countNonZero(mask) >= config.width / 8;
    }

    public List<BallObservation> detect(Mat rgb) {
        List<BallObservation> result = new ArrayList<>();
        if (!config.colorOk() || !config.dimensionsOk() || rgb == null || rgb.empty()
                || rgb.rows() != config.height || rgb.cols() != config.width
                || (rgb.channels() != 3 && rgb.channels() != 4) || rgb.depth() != CvType.CV_8U) {
            result.add(BallObservation.hazard(Kind.UNCERTAIN));
            return result;
        }
        int top = (int) (config.floorTop * rgb.rows());
        Mat roi = rgb.submat(top, rgb.rows(), 0, rgb.cols());
        try {
            Imgproc.cvtColor(roi, hsv, Imgproc.COLOR_RGB2HSV);
            // Treat any sizeable red/blue region as uncertainty. Never select NECTAR.
            if (hazard(0, 12) || hazard(165, 179)) result.add(BallObservation.hazard(Kind.RED_NECTAR));
            if (hazard(90, 140)) result.add(BallObservation.hazard(Kind.BLUE_NECTAR));
            if (!result.isEmpty()) return result;
            Core.inRange(hsv, yellowLow, yellowHigh, mask);
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, open);
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, close);
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
            if (contours.size() > 48) {
                result.add(BallObservation.hazard(Kind.UNCERTAIN));
                return result;
            }
            for (MatOfPoint contour : contours) {
                double area = Imgproc.contourArea(contour);
                if (area < 90.0 * config.width * config.width / (640.0 * 640.0)) continue;
                contour.convertTo(points, CvType.CV_32F);
                Imgproc.minEnclosingCircle(points, center, radius);
                double r = radius[0];
                if (!(r >= config.width / 80.0 && r <= config.width / 4.0)) continue;
                double perimeter = Imgproc.arcLength(points, true);
                double circularity = 4 * Math.PI * area / (perimeter * perimeter);
                double fill = area / (Math.PI * r * r);
                Rect box = Imgproc.boundingRect(contour);
                double aspect = (double) Math.min(box.width, box.height) / Math.max(box.width, box.height);
                boolean clipped = box.x <= 1 || box.y <= 1 || box.x + box.width >= roi.cols() - 1
                        || box.y + box.height >= roi.rows() - 1;
                if (!(aspect > .78 && circularity > .72 && fill > .76)) {
                    if (center.y + top > .65 * config.height && Math.abs(center.x - config.width / 2.) < .2 * config.width) {
                        result.add(BallObservation.hazard(Kind.UNCERTAIN));
                    }
                    continue;
                }
                result.add(new BallObservation(Kind.POLLEN, center.x, top + center.y, r,
                        Math.min(1, (circularity + fill + aspect) / 3), clipped));
            }
            return result;
        } finally {
            roi.release();
            for (MatOfPoint contour : contours) contour.release();
            contours.clear();
        }
    }

    @Override public void close() {
        hsv.release();
        mask.release();
        hierarchy.release();
        points.release();
        open.release();
        close.release();
    }
}

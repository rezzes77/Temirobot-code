package org.firstinspires.ftc.teamcode.vision;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.Size;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.hardware.camera.controls.ExposureControl;
import org.firstinspires.ftc.robotcore.external.hardware.camera.controls.GainControl;
import org.firstinspires.ftc.robotcore.external.hardware.camera.controls.WhiteBalanceControl;
import org.firstinspires.ftc.robotcore.internal.camera.calibration.CameraCalibration;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.VisionProcessor;
import org.opencv.core.Mat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class BallVisionProcessor implements VisionProcessor {

    public static final String[] STAGE_NAMES = {"convert", "mask", "contours", "fit", "outline", "track", "total"};

    private final BallDetectionConfig cfg;
    private final BallDetector detector;
    private final BallTracker tracker;
    private final Object frameLock = new Object();
    private boolean closed;

    private volatile List<TrackedBall> latest = Collections.emptyList();
    private volatile int errorCount;
    private volatile String lastError = "";
    public static final class Frame {
        public final long captureNanos;
        public final List<TrackedBall> tracks;
        public final int detectionCount;

        private Frame(long captureNanos, List<TrackedBall> tracks, int detectionCount) {
            this.captureNanos = captureNanos;
            this.tracks = tracks;
            this.detectionCount = detectionCount;
        }
    }

    private volatile Frame frameResult;

    public Frame getFrameResult() {
        return frameResult;
    }

    private volatile long frameCount;
    private volatile double[] stageMs = new double[STAGE_NAMES.length];
    private volatile String calibrationNote = "config intrinsics";

    private volatile boolean tunerOverlay;
    private volatile boolean sampleRequested;
    private volatile double[] lastSample;
    private volatile int sampleCount;

    private final Paint circlePaint = new Paint();
    private final Paint textPaint = new Paint();
    private final Paint textBackPaint = new Paint();
    private final Paint crossPaint = new Paint();

    public BallVisionProcessor(BallDetectionConfig cfg) {
        this.cfg = cfg;
        this.detector = new BallDetector(cfg);
        this.tracker = new BallTracker(cfg);

        circlePaint.setStyle(Paint.Style.STROKE);
        circlePaint.setAntiAlias(true);
        textPaint.setAntiAlias(true);
        textPaint.setColor(Color.WHITE);
        textBackPaint.setStyle(Paint.Style.FILL);
        textBackPaint.setColor(Color.argb(160, 0, 0, 0));
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setColor(Color.MAGENTA);
    }

    public BallDetectionConfig getConfig() {
        return cfg;
    }


    @Override
    public void init(int width, int height, CameraCalibration calibration) {
        try {
            if (cfg.useSdkCalibration && calibration != null
                    && calibration.focalLengthX > 0 && calibration.focalLengthY > 0) {
                cfg.fx = calibration.focalLengthX;
                cfg.fy = calibration.focalLengthY;
                cfg.cx = calibration.principalPointX;
                cfg.cy = calibration.principalPointY;
                cfg.width = width;
                cfg.height = height;
                calibrationNote = "SDK calibration";
            }
        } catch (Throwable t) {
            recordError(t);
        }
    }

    @Override
    public Object processFrame(Mat frame, long captureTimeNanos) {
        try {
            synchronized (frameLock) {
                if (closed) {
                    return latest;
                }
                long t0 = System.nanoTime();

                if (sampleRequested) {
                    sampleRequested = false;
                    double[] s = detector.samplePatch(frame, frame.cols() / 2, frame.rows() / 2, cfg.tunerPatchHalfPx);
                    if (s != null) {
                        lastSample = s;
                        sampleCount++;
                    }
                }

                List<BallDetection> detections = detector.detect(frame);
                if (cfg.floorTop > 0) {
                    double floorLine = cfg.floorTop * frame.rows();
                    for (int i = detections.size() - 1; i >= 0; i--) {
                        BallDetection d = detections.get(i);
                        if (d.centerY + d.radiusPx < floorLine) detections.remove(i);
                    }
                }
                long t1 = System.nanoTime();
                List<TrackedBall> balls = tracker.update(detections, captureTimeNanos / 1e9);
                long t2 = System.nanoTime();

                latest = Collections.unmodifiableList(balls);
                frameResult = new Frame(captureTimeNanos, latest, detections.size());
                frameCount++;

                double[] now = {
                        detector.getConvertMs(), detector.getMaskMs(), detector.getContourMs(), detector.getFitMs(),
                        detector.getOutlineMs(), (t2 - t1) / 1e6, (t2 - t0) / 1e6};
                double[] old = stageMs;
                double[] smooth = new double[now.length];
                for (int i = 0; i < now.length; i++) {
                    smooth[i] = frameCount <= 1 ? now[i] : 0.8 * old[i] + 0.2 * now[i];
                }
                stageMs = smooth;
            }
        } catch (Throwable t) {
            recordError(t);
        }
        return latest;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onDrawFrame(Canvas canvas, int onscreenWidth, int onscreenHeight,
                            float scaleBmpPxToCanvasPx, float scaleCanvasDensity, Object userContext) {
        try {
            float s = scaleBmpPxToCanvasPx;
            circlePaint.setStrokeWidth(3 * scaleCanvasDensity);
            crossPaint.setStrokeWidth(2 * scaleCanvasDensity);
            textPaint.setTextSize(14 * scaleCanvasDensity);

            if (userContext instanceof List) {
                for (TrackedBall b : (List<TrackedBall>) userContext) {
                    circlePaint.setColor(drawColor(b.color));
                    circlePaint.setAlpha(b.predicted ? 110 : 255);
                    float x = (float) b.centerX * s, y = (float) b.centerY * s, r = (float) b.radiusPx * s;
                    canvas.drawCircle(x, y, r, circlePaint);

                    String label = String.format(Locale.US, "#%d %s %.0fcm%s%s", b.id, b.color, b.rangeCm,
                            b.partial ? " PARTIAL" : "", b.predicted ? " PRED" : "");
                    float textW = textPaint.measureText(label);
                    float textH = textPaint.getTextSize();
                    float tx = Math.max(0, Math.min(onscreenWidth - textW, x - textW / 2));
                    float ty = Math.max(textH, Math.min(onscreenHeight - 4, y - r - 6 * scaleCanvasDensity));
                    canvas.drawRect(tx - 3, ty - textH, tx + textW + 3, ty + 4, textBackPaint);
                    canvas.drawText(label, tx, ty, textPaint);
                }
            }

            if (tunerOverlay) {
                float cx = onscreenWidth / 2f, cy = onscreenHeight / 2f;
                float half = (cfg.tunerPatchHalfPx + 0.5f) * s;
                canvas.drawRect(cx - half, cy - half, cx + half, cy + half, crossPaint);
                canvas.drawLine(cx - 3 * half, cy, cx + 3 * half, cy, crossPaint);
                canvas.drawLine(cx, cy - 3 * half, cx, cy + 3 * half, crossPaint);
            }
        } catch (Throwable t) {
            recordError(t);
        }
    }

    private static int drawColor(BallColor c) {
        switch (c) {
            case BLUE:
                return Color.rgb(70, 150, 255);
            case YELLOW:
                return Color.YELLOW;
            default:
                return Color.WHITE;
        }
    }

    private void recordError(Throwable t) {
        frameResult = null;
        errorCount++;
        lastError = String.valueOf(t);
    }


    public List<TrackedBall> getBalls() {
        return latest;
    }

    public TrackedBall getBestTarget() {
        for (TrackedBall b : latest) {
            if (!b.predicted && b.confidence >= cfg.targetMinConfidence) {
                return b;
            }
        }
        return null;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public String getLastError() {
        return lastError;
    }

    public long getFrameCount() {
        return frameCount;
    }

    public double[] getStageMs() {
        return stageMs;
    }

    public String getCalibrationNote() {
        return calibrationNote;
    }

    public double[] getRangeLimit() {
        return detector.getRangeLimit();
    }

    public double[] getOutlineRangeLimit() {
        return detector.getOutlineRangeLimit();
    }


    public void setTunerOverlay(boolean on) {
        tunerOverlay = on;
    }

    public void requestSample() {
        sampleRequested = true;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public double[] getLastSample() {
        return lastSample;
    }


    public void close() {
        synchronized (frameLock) {
            closed = true;
            detector.release();
        }
    }

    public static VisionPortal buildPortal(HardwareMap hardwareMap, BallDetectionConfig cfg, BallVisionProcessor processor) {
        return new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, cfg.webcamName))
                .setCameraResolution(new Size(cfg.width, cfg.height))
                .enableLiveView(cfg.liveView)
                .addProcessor(processor)
                .build();
    }

    public static List<String> applyCameraSettings(VisionPortal portal, BallDetectionConfig cfg, LinearOpMode opMode) {
        List<String> status = new ArrayList<>();
        try {
            long deadline = System.currentTimeMillis() + 5000;
            while (portal.getCameraState() != VisionPortal.CameraState.STREAMING
                    && !opMode.isStopRequested() && System.currentTimeMillis() < deadline) {
                opMode.sleep(20);
            }
            if (portal.getCameraState() != VisionPortal.CameraState.STREAMING) {
                status.add("camera: not streaming (" + portal.getCameraState() + "), controls not set");
                return status;
            }
        } catch (Throwable t) {
            status.add("camera: error " + t);
            return status;
        }

        try {
            ExposureControl exposure = portal.getCameraControl(ExposureControl.class);
            if (exposure == null) {
                status.add("exposure: no control on this camera");
            } else {
                boolean manual = exposure.getMode() == ExposureControl.Mode.Manual
                        || exposure.setMode(ExposureControl.Mode.Manual);
                opMode.sleep(50);
                long min = exposure.getMinExposure(TimeUnit.MILLISECONDS);
                long max = exposure.getMaxExposure(TimeUnit.MILLISECONDS);
                long want = cfg.exposureMs;
                if (max > min) {
                    want = Math.max(min + 1, Math.min(max, want));
                }
                boolean ok = manual && exposure.setExposure(want, TimeUnit.MILLISECONDS);
                opMode.sleep(20);
                status.add(String.format(Locale.US, "exposure: %s %d ms (camera range %d-%d)",
                        ok ? "set" : "REJECTED", want, min, max));
            }
        } catch (Throwable t) {
            status.add("exposure: error " + t);
        }

        try {
            GainControl gain = portal.getCameraControl(GainControl.class);
            if (gain == null) {
                status.add("gain: no control on this camera");
            } else {
                int min = gain.getMinGain(), max = gain.getMaxGain();
                int want = cfg.gain;
                if (max > min) {
                    want = Math.max(min, Math.min(max, want));
                }
                boolean ok = gain.setGain(want);
                opMode.sleep(20);
                status.add(String.format(Locale.US, "gain: %s %d (camera range %d-%d)",
                        ok ? "set" : "REJECTED", want, min, max));
            }
        } catch (Throwable t) {
            status.add("gain: error " + t);
        }

        try {
            WhiteBalanceControl wb = portal.getCameraControl(WhiteBalanceControl.class);
            if (wb == null) {
                status.add("white balance: no control on this camera");
            } else {
                boolean manual = wb.getMode() == WhiteBalanceControl.Mode.MANUAL
                        || wb.setMode(WhiteBalanceControl.Mode.MANUAL);
                opMode.sleep(50);
                int min = wb.getMinWhiteBalanceTemperature(), max = wb.getMaxWhiteBalanceTemperature();
                int want = cfg.whiteBalanceKelvin;
                if (max > min) {
                    want = Math.max(min, Math.min(max, want));
                }
                boolean ok = manual && wb.setWhiteBalanceTemperature(want);
                status.add(String.format(Locale.US, "white balance: %s %d K (camera range %d-%d)",
                        ok ? "set" : "REJECTED", want, min, max));
            }
        } catch (Throwable t) {
            status.add("white balance: error " + t);
        }
        return status;
    }
}


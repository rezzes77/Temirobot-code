package org.firstinspires.ftc.teamcode.camera;

import android.graphics.Canvas;
import android.util.Size;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.AngleUnit;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.robotcore.internal.camera.calibration.CameraCalibration;
import org.firstinspires.ftc.teamcode.vision.*;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.VisionProcessor;
import org.firstinspires.ftc.vision.apriltag.*;
import org.opencv.core.Mat;

/** No motor or HardwareMap access. Open in INIT, close after the outputs have been stopped. */
public final class FtcCamera implements AutoCloseable {
    private static final AtomicLong SESSIONS = new AtomicLong();
    private final VisionPortal portal;
    private final CameraConfig config;
    private final Cells cells;
    private final Pollen pollen;
    private final CellSelector selector;
    private final BallChaseController chase;
    private final boolean lab;
    private long epoch, switchedAt, dropped, lastSeen;
    private boolean streaming, pollenMode, closed, fault;

    public FtcCamera(WebcamName webcam, CameraConfig c, String alliance) {
        this(webcam, c, alliance, false);
    }

    /** Isolated single-tag diagnostic. Even a good measurement cannot authorize an action. */
    public static FtcCamera lab(WebcamName webcam, CameraConfig c) {
        return new FtcCamera(webcam, c, "LAB", true);
    }

    private FtcCamera(WebcamName webcam, CameraConfig c, String alliance, boolean lab) {
        if (webcam == null || !c.dimensionsOk() || (lab && !c.labOk())) {
            throw new IllegalArgumentException("CAMERA_PROFILE");
        }
        this.lab = lab;
        config = c;
        selector = new CellSelector(c, alliance);
        chase = new BallChaseController(c);
        cells = new Cells(c, lab);
        pollen = new Pollen(c);
        VisionPortal opened = null;
        try {
            opened = new VisionPortal.Builder().setCamera(webcam)
                    .setCameraResolution(new Size(c.width, c.height))
                    .enableLiveView(false).setAutoStopLiveView(false)
                    .addProcessor(cells).addProcessor(pollen).build();
            opened.setProcessorEnabled(pollen, false);
            portal = opened;
        } catch (RuntimeException | Error ex) {
            try { if (opened != null) opened.close(); }
            finally { pollen.close(); }
            throw ex;
        }
    }

    public String state() {
        if (closed || fault) return "CAMERA_OFF";
        try { return portal.getCameraState().name(); }
        catch (RuntimeException ex) { return "UNAVAILABLE"; }
    }
    public double fps() {
        if (closed || fault) return 0;
        try { return portal.getFps(); }
        catch (RuntimeException ex) { return 0; }
    }

    public long droppedFrames() { return dropped; }

    /** Call once at the end of a stroke, in the OpMode thread. Require a new capture window. */
    public void afterFeed() {
        streaming = false;
        selector.invalidate();
        chase.invalidate();
    }

    private Frame<?> snapshot;
    /** Freeze one image before waiting for IMU or other Hub data. Only the OpMode thread calls this. */
    public void snapshot(boolean wantPollen) {
        snapshot = wantPollen ? pollen.latest : cells.latest;
    }

    /** Nonblocking read on the OpMode thread. nowMs must come from System.nanoTime()/1_000_000. */
    public VisionSample poll(long nowMs, double yawRateDegSec, boolean wantPollen) {
        if (closed || fault) return VisionSample.blocked("CAMERA_OFF");
        try {
            VisionPortal.CameraState state = portal.getCameraState();
            if (state != VisionPortal.CameraState.STREAMING) {
                streaming = false;
                if (state == VisionPortal.CameraState.ERROR) {
                    fault = true;
                    return VisionSample.blocked("CAMERA_FAULT");
                }
                return VisionSample.blocked("WAIT_CAMERA");
            }
            if (!streaming || pollenMode != wantPollen) {
                pollenMode = wantPollen;
                epoch = SESSIONS.incrementAndGet();
                streaming = true;
                selector.invalidate();
                chase.invalidate();
                lastSeen = 0;
                portal.setProcessorEnabled(pollen, wantPollen && !lab);
                portal.setProcessorEnabled(cells, !wantPollen);
                switchedAt = nowMs;
                return VisionSample.blocked("SWITCH");
            }
            if (lab && wantPollen) return VisionSample.blocked("LAB_ONLY");
            Frame<?> frame = snapshot;
            snapshot = null;
            if (frame == null || frame.time <= switchedAt) {
                selector.invalidate();
                chase.invalidate();
                return VisionSample.blocked("WAIT_FRAME");
            }
            if (lastSeen > 0 && frame.seq > lastSeen + 1) dropped += frame.seq - lastSeen - 1;
            lastSeen = frame.seq;
            if (frame.observations == null) {
                selector.invalidate();
                chase.invalidate();
                return VisionSample.blocked("FRAME_ERROR");
            }
            if (wantPollen) return usePollen(nowMs, frame);
            return useTags(nowMs, yawRateDegSec, frame);
        } catch (RuntimeException ex) {
            fault = true;
            return VisionSample.blocked("CAMERA_FAULT");
        }
    }

    // A single volatile read in snapshot preserves the pairing of capture time and observations.
    @SuppressWarnings("unchecked")
    private VisionSample usePollen(long now, Frame<?> f) {
        return chase.observe(now, epoch, f.seq, f.time, (List<BallObservation>) f.observations);
    }

    @SuppressWarnings("unchecked")
    private VisionSample useTags(long now, double yawRate, Frame<?> f) {
        List<TagPose> poses = (List<TagPose>) f.observations;
        if (!lab) return selector.observe(now, epoch, f.seq, f.time, yawRate, poses);
        if (poses.size() != 1 || now < f.time || now - f.time >= config.maxAgeMs) {
            return VisionSample.blocked("NO_LAB_TAG");
        }
        TagPose p = poses.get(0);
        return new VisionSample(f.time, f.seq, epoch, false, false, true,
                Math.toDegrees(Math.atan2(-p.rightCm, p.forwardCm)), Math.hypot(p.rightCm, p.forwardCm),
                -1, -1, "LAB_TAG_" + p.id, 0, 0, false);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try { portal.close(); }
        finally { pollen.close(); }
    }

    private static final class Frame<T> {
        final long time, seq;
        final List<T> observations;
        Frame(long time, long seq, List<T> observations) {
            this.time = time;
            this.seq = seq;
            this.observations = observations;
        }
    }

    private abstract static class Processor<T> implements VisionProcessor {
        final CameraConfig c;
        volatile Frame<T> latest;
        private long seq;
        Processor(CameraConfig c) { this.c = c; }
        @Override public void init(int w, int h, CameraCalibration calibration) {}
        @Override public void onDrawFrame(Canvas canvas, int w, int h, float s, float d, Object ctx) {}
        abstract List<T> detect(Mat image, long captureNs);

        @Override public final Object processFrame(Mat image, long captureNs) {
            List<T> result = null;
            try {
                if (captureNs > 0 && captureNs <= System.nanoTime()
                        && image.cols() == c.width && image.rows() == c.height) {
                    result = detect(image, captureNs);
                }
            } catch (RuntimeException ignored) {
                // Invalidate the previous frame even if an OpenCV call failed.
            }
            latest = new Frame<>(captureNs / 1_000_000L, ++seq, result);
            return null;
        }
    }

    private static final class Cells extends Processor<TagPose> {
        private final AprilTagProcessor tags;
        private final boolean lab;

        Cells(CameraConfig c, boolean lab) {
            super(c);
            this.lab = lab;
            AprilTagLibrary library = lab
                    ? new AprilTagLibrary.Builder().addTag(c.labTagId, "LAB", c.labTagSideCm, DistanceUnit.CM).build()
                    : AprilTagGameDatabase.getBioBuzzTagLibrary();
            AprilTagProcessor.Builder b = new AprilTagProcessor.Builder()
                    .setTagLibrary(library).setOutputUnits(DistanceUnit.CM, AngleUnit.DEGREES);
            if (c.lensOk()) b.setLensIntrinsics(c.fx, c.fy, c.cx, c.cy);
            tags = b.build();
        }

        @Override public void init(int w, int h, CameraCalibration cal) { tags.init(w, h, cal); }

        @Override List<TagPose> detect(Mat image, long captureNs) {
            tags.processFrame(image, captureNs);
            return TagAdapter.read(tags.getFreshDetections(), captureNs, c, lab);
        }
    }

    private static final class Pollen extends Processor<BallObservation> {
        private final PollenDetector detector;
        private boolean closed;
        Pollen(CameraConfig c) {
            super(c);
            detector = new PollenDetector(c);
        }
        @Override synchronized List<BallObservation> detect(Mat image, long captureNs) {
            return closed ? null : detector.detect(image);
        }
        synchronized void close() {
            closed = true;
            detector.close();
        }
    }
}

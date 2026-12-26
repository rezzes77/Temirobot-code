package org.firstinspires.ftc.teamcode.vision;

import java.util.ArrayList;
import org.firstinspires.ftc.robotcore.external.navigation.Axis;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

public class BallTracker {

    private static final class Axis {
        double p, v;
        double paa, pab, pbb;

        void init(double pos, double posVar, double velVar) {
            p = pos;
            v = 0;
            paa = posVar;
            pab = 0;
            pbb = velVar;
        }

        void predict(double dt, double accelSigma) {
            p += v * dt;
            double q = accelSigma * accelSigma;
            double dt2 = dt * dt;
            paa += dt * (2 * pab + dt * pbb) + q * dt2 * dt2 / 4;
            pab += dt * pbb + q * dt2 * dt / 2;
            pbb += q * dt2;
        }

        void update(double z, double measVar) {
            double s = paa + measVar;
            double k0 = paa / s, k1 = pab / s;
            double innovation = z - p;
            p += k0 * innovation;
            v += k1 * innovation;
            double a = paa, b = pab;
            paa = (1 - k0) * a;
            pab = (1 - k0) * b;
            pbb -= k1 * b;
        }
    }

    private static final class Track {
        int id;
        BallColor color;
        final Axis u = new Axis(), v = new Axis(), gx = new Axis(), gy = new Axis();
        double radius;
        int framesSeen;
        int missed;
        int history;
        boolean confirmed;
        BallDetection last;
    }

    private final BallDetectionConfig cfg;
    private final List<Track> tracks = new ArrayList<>();
    private int nextId = 1;
    private double lastTime = Double.NaN;

    public BallTracker(BallDetectionConfig cfg) {
        this.cfg = cfg;
    }

    public void reset() {
        tracks.clear();
        lastTime = Double.NaN;
    }

    public List<TrackedBall> update(List<BallDetection> detections, double timeSeconds) {
        double dt = Double.isNaN(lastTime) ? 1.0 / 30.0 : timeSeconds - lastTime;
        dt = Math.max(1.0 / 240.0, Math.min(0.5, dt));
        lastTime = timeSeconds;

        for (Track t : tracks) {
            t.u.predict(dt, cfg.pixelAccelSigma);
            t.v.predict(dt, cfg.pixelAccelSigma);
            t.gx.predict(dt, cfg.groundAccelSigma);
            t.gy.predict(dt, cfg.groundAccelSigma);
        }

        int nT = tracks.size(), nD = detections.size();
        List<double[]> pairs = new ArrayList<>();
        for (int i = 0; i < nT; i++) {
            Track t = tracks.get(i);
            for (int j = 0; j < nD; j++) {
                BallDetection d = detections.get(j);
                if (d.color != t.color) {
                    continue;
                }
                double dist = Math.hypot(d.centerX - t.u.p, d.centerY - t.v.p);
                double gate = Math.max(cfg.gateMinPx, cfg.gateRadiusFactor * Math.max(t.radius, d.radiusPx));
                if (dist <= gate) {
                    pairs.add(new double[]{dist, i, j});
                }
            }
        }
        Collections.sort(pairs, new Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                return Double.compare(a[0], b[0]);
            }
        });
        boolean[] trackUsed = new boolean[nT];
        boolean[] detUsed = new boolean[nD];
        for (double[] p : pairs) {
            int i = (int) p[1], j = (int) p[2];
            if (trackUsed[i] || detUsed[j]) {
                continue;
            }
            trackUsed[i] = true;
            detUsed[j] = true;
            correct(tracks.get(i), detections.get(j));
        }

        int windowMask = (1 << Math.max(1, Math.min(30, cfg.confirmWindow))) - 1;
        for (int i = 0; i < nT; i++) {
            Track t = tracks.get(i);
            if (!trackUsed[i]) {
                t.missed++;
                t.history = (t.history << 1) & windowMask;
            }
        }
        for (Iterator<Track> it = tracks.iterator(); it.hasNext(); ) {
            Track t = it.next();
            boolean dead = t.confirmed ? t.missed > cfg.maxPredictedFrames : t.history == 0;
            if (dead) {
                it.remove();
            }
        }

        for (int j = 0; j < nD && tracks.size() < cfg.maxTracks; j++) {
            if (!detUsed[j]) {
                tracks.add(start(detections.get(j)));
            }
        }

        List<TrackedBall> out = new ArrayList<>();
        for (Track t : tracks) {
            if (!t.confirmed && Integer.bitCount(t.history & windowMask) >= cfg.confirmHits) {
                t.confirmed = true;
            }
            if (t.confirmed) {
                out.add(snapshot(t));
            }
        }
        Collections.sort(out, new Comparator<TrackedBall>() {
            @Override
            public int compare(TrackedBall a, TrackedBall b) {
                return Double.compare(a.rangeCm, b.rangeCm);
            }
        });
        return out;
    }

    private Track start(BallDetection d) {
        Track t = new Track();
        t.id = nextId++;
        t.color = d.color;
        double pixelVar = cfg.pixelMeasSigma * cfg.pixelMeasSigma;
        double groundVar = groundMeasVar(d);
        t.u.init(d.centerX, pixelVar, 400.0 * 400.0);
        t.v.init(d.centerY, pixelVar, 400.0 * 400.0);
        t.gx.init(d.groundXCm, groundVar, 150.0 * 150.0);
        t.gy.init(d.groundYCm, groundVar, 150.0 * 150.0);
        t.radius = d.radiusPx;
        t.framesSeen = 1;
        t.history = 1;
        t.last = d;
        return t;
    }

    private void correct(Track t, BallDetection d) {
        double pixelVar = cfg.pixelMeasSigma * cfg.pixelMeasSigma;
        if (d.partial) {
            pixelVar *= 4;
        }
        double groundVar = groundMeasVar(d);
        t.u.update(d.centerX, pixelVar);
        t.v.update(d.centerY, pixelVar);
        t.gx.update(d.groundXCm, groundVar);
        t.gy.update(d.groundYCm, groundVar);
        double alpha = Math.max(0.05, Math.min(1.0, cfg.radiusSmoothing));
        t.radius += alpha * (d.radiusPx - t.radius);
        t.framesSeen++;
        t.missed = 0;
        int windowMask = (1 << Math.max(1, Math.min(30, cfg.confirmWindow))) - 1;
        t.history = ((t.history << 1) | 1) & windowMask;
        t.last = d;
    }

    private double groundMeasVar(BallDetection d) {
        double sigma = Math.max(cfg.groundMeasSigmaMinCm, cfg.groundMeasSigmaFrac * d.rangeCm);
        if (d.partial) {
            sigma *= 2;
        }
        return sigma * sigma;
    }

    private TrackedBall snapshot(Track t) {
        boolean predicted = t.missed > 0;
        double age = 0.7 + 0.3 * Math.min(1.0, t.framesSeen / 6.0);
        double confidence = t.last.confidence * age * Math.pow(0.8, t.missed);
        double range = Math.hypot(t.gx.p, t.gy.p);
        double bearing = Math.toDegrees(Math.atan2(t.gx.p, t.gy.p));
        return new TrackedBall(t.id, t.color, t.u.p, t.v.p, t.radius,
                t.last.partial, t.last.visibleFraction, Math.max(0, Math.min(1, confidence)),
                range, bearing, t.gx.p, t.gy.p, t.gx.v, t.gy.v, t.framesSeen, predicted);
    }
}

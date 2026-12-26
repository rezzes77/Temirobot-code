package org.firstinspires.ftc.teamcode.vision;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class BallDetector {

    private static final int MAX_BINS = 120;
    private static final int MIN_FIT_POINTS = 5;
    private static final int TOP_HYPOTHESES = 3;

    private final BallDetectionConfig cfg;

    private Mat hsv;
    private Mat mask;
    private Mat mask2;
    private Mat small;
    private Mat hierarchy;
    private final Map<Integer, Mat> kernels = new HashMap<>();

    private byte[] maskBuf = new byte[0];
    private byte[] roiBuf = new byte[0];
    private final double[] profile = new double[3 * 64];
    private final double[] grad = new double[64];
    private final double[] harm = new double[8];
    private int[] contourBuf = new int[8192];
    private final List<MatOfPoint> contours = new ArrayList<>();
    private double[] px = new double[0];
    private double[] py = new double[0];
    private boolean[] active = new boolean[0];
    private boolean[] border = new boolean[0];
    private int[] idx = new int[0];
    private int[] hullIdx = new int[0];
    private int[] sortIdx = new int[0];
    private final boolean[] binSup = new boolean[MAX_BINS];
    private final boolean[] binUsable = new boolean[MAX_BINS];
    private final double[] binSum = new double[MAX_BINS];
    private final int[] binCount = new int[MAX_BINS];
    private final double[] fit = new double[3];
    private final double[][] top = new double[TOP_HYPOTHESES][3];
    private final long[] topScore = new long[TOP_HYPOTHESES];
    private final List<Cand> blob = new ArrayList<>();
    private OutlineBallFinder outlines;
    private final List<OutlineBallFinder.Found> outlineFound = new ArrayList<>();
    private long outlineFrame;
    private final List<List<double[]>> outlineHistory = new ArrayList<>();

    private int fullW;
    private int fullH;

    private long nsConvert;
    private long nsMask;
    private long nsContours;
    private long nsFit;
    private long nsOutline;

    private static final class Cand {
        BallColor color;
        double cx, cy, r;
        int sup, inImage, merged;
        double[] mergedXY;
        double fill, visible, rms, tol;
        double coverage, rawCoverage, shape, ripple;
        boolean[] supBins;
    }

    public BallDetector(BallDetectionConfig cfg) {
        this.cfg = cfg;
    }


    public List<BallDetection> detect(Mat rgb) {
        List<BallDetection> out = new ArrayList<>();
        nsConvert = nsMask = nsContours = nsFit = nsOutline = 0;
        if (rgb == null || rgb.empty()) {
            return out;
        }
        fullW = rgb.cols();
        fullH = rgb.rows();
        ensureMats(fullW, fullH);

        boolean outlineColors = false;
        for (BallDetectionConfig.HsvRange c : cfg.colors) {
            outlineColors |= c.enabled && c.findByOutline;
        }
        if (outlineColors) {
            if (outlines == null) {
                outlines = new OutlineBallFinder(cfg);
            }
            List<double[]> recheck = null;
            if (outlineFrame++ % Math.max(1, cfg.outlineFullSearchEvery) != 0) {
                recheck = recheckList();
            }
            outlines.startPrepare(rgb, cfg.outlineFullResSearch ? 0 : 1, recheck);
        }
        List<Cand> cands = new ArrayList<>();
        try {
            int ds = Math.max(1, cfg.searchDownscale);
            if (ds == 1) {
                runRegion(rgb, 0, 0, 1, null, cands);
            } else {
                long t = System.nanoTime();
                Imgproc.resize(rgb, small, new Size(fullW / ds, fullH / ds), 0, 0, Imgproc.INTER_AREA);
                nsConvert += System.nanoTime() - t;
                List<Cand> coarse = new ArrayList<>();
                runRegion(small, 0, 0, fullW / (double) (fullW / ds), null, coarse);
                for (Cand c : coarse) {
                    cands.add(refineAtFullResolution(rgb, c));
                }
            }
        } finally {
            if (outlineColors) {
                outlines.finishPrepare();
            }
        }
        if (outlineColors) {
            findByOutline(cands);
        }

        Collections.sort(cands, new Comparator<Cand>() {
            @Override
            public int compare(Cand a, Cand b) {
                return Double.compare(b.r, a.r);
            }
        });
        List<Cand> seen = new ArrayList<>();
        List<BallDetection> seenDet = new ArrayList<>();
        for (Cand c : cands) {
            boolean drop = false;
            int duplicateOf = -1;
            for (int i = 0; i < seen.size(); i++) {
                Cand k = seen.get(i);
                double dist = Math.hypot(c.cx - k.cx, c.cy - k.cy);
                if (c.r >= 0.7 * k.r && dist < cfg.duplicateCenterFrac * k.r) {
                    duplicateOf = i;
                    break;
                }
                if (dist + c.r < 1.1 * k.r) {
                    boolean kAccepted = seenDet.get(i) != null;
                    if (kAccepted || (c.color != k.color && isAchromatic(c.color))) {
                        drop = true;
                        break;
                    }
                }
            }
            if (drop) {
                continue;
            }
            refineEdge(rgb, c);
            BallDetection d = toDetection(c);
            if (duplicateOf >= 0) {
                BallDetection other = seenDet.get(duplicateOf);
                if (d != null && (other == null || d.confidence > other.confidence)) {
                    seen.set(duplicateOf, c);
                    seenDet.set(duplicateOf, d);
                }
                continue;
            }
            seen.add(c);
            seenDet.add(d);
        }
        List<BallDetection> kept = new ArrayList<>();
        for (BallDetection d : seenDet) {
            if (d != null) {
                kept.add(d);
            }
        }
        Collections.sort(kept, new Comparator<BallDetection>() {
            @Override
            public int compare(BallDetection a, BallDetection b) {
                return Double.compare(a.rangeCm, b.rangeCm);
            }
        });
        return kept;
    }

    private List<double[]> recheckList() {
        List<double[]> out = new ArrayList<>();
        if (outlineHistory.isEmpty()) {
            return out;
        }
        for (double[] b : outlineHistory.get(0)) {
            out.add(b);
            for (int back = 1; back < outlineHistory.size(); back++) {
                double[] prev = null;
                double best = 6 * back * b[2];
                for (double[] p : outlineHistory.get(back)) {
                    double d = Math.hypot(b[0] - p[0], b[1] - p[1]);
                    if (d < best && p[2] > 0.7 * b[2] && p[2] < 1.43 * b[2]) {
                        best = d;
                        prev = p;
                    }
                }
                if (prev != null) {
                    if (best > 0.15 * b[2]) {
                        out.add(new double[]{b[0] + (b[0] - prev[0]) / back, b[1] + (b[1] - prev[1]) / back, b[2], b[3]});
                    }
                    break;
                }
            }
        }
        return out;
    }

    private void findByOutline(List<Cand> cands) {
        long t = System.nanoTime();
        List<double[]> outlineBalls = outlineHistory.size() == 3 ? outlineHistory.remove(2) : new ArrayList<double[]>();
        outlineBalls.clear();
        outlineHistory.add(0, outlineBalls);
        List<double[]> others = new ArrayList<>();
        for (Cand c : cands) {
            others.add(new double[]{c.cx, c.cy, c.r});
        }
        for (BallDetectionConfig.HsvRange range : cfg.colors) {
            if (!range.enabled || !range.findByOutline) {
                continue;
            }
            outlineFound.clear();
            outlines.find(range, others, outlineFound);
            for (OutlineBallFinder.Found f : outlineFound) {
                outlineBalls.add(new double[]{f.cx, f.cy, f.r, f.holes});
                Cand c = new Cand();
                c.color = range.color;
                c.cx = f.cx;
                c.cy = f.cy;
                c.r = f.r + cfg.outlineRadiusBiasPx;
                c.sup = f.sup;
                c.inImage = f.inImage;
                c.fill = f.fill;
                c.visible = f.fill * f.visible;
                c.rms = f.rms;
                c.tol = f.tol;
                c.ripple = f.ripple;
                c.rawCoverage = f.rawCoverage;
                c.coverage = f.coverage;
                c.shape = f.coverage;
                c.supBins = f.supBins;
                cands.add(c);
                others.add(new double[]{c.cx, c.cy, c.r});
            }
        }
        nsOutline += System.nanoTime() - t + (long) (outlines.getPrepareMs() * 1e6);
    }

    private boolean isAchromatic(BallColor color) {
        for (BallDetectionConfig.HsvRange r : cfg.colors) {
            if (r.color == color) {
                return r.sMin < 50;
            }
        }
        return false;
    }

    public double getConvertMs() {
        return nsConvert / 1e6;
    }

    public double getMaskMs() {
        return nsMask / 1e6;
    }

    public double getContourMs() {
        return nsContours / 1e6;
    }

    public double getFitMs() {
        return nsFit / 1e6;
    }

    public double getOutlineMs() {
        return nsOutline / 1e6;
    }

    public double[] getRangeLimit() {
        double f = 0.5 * (cfg.fx + cfg.fy);
        double r = cfg.minRadiusPx + cfg.radiusBiasPx;
        return new double[]{cfg.minRadiusPx, f * (cfg.ballDiameterCm / 2.0) / r};
    }

    public double[] getOutlineRangeLimit() {
        boolean any = false;
        for (BallDetectionConfig.HsvRange c : cfg.colors) {
            any |= c.enabled && c.findByOutline;
        }
        if (!any) {
            return null;
        }
        double f = 0.5 * (cfg.fx + cfg.fy);
        double r = Math.max(cfg.minRadiusPx, cfg.outlineFullResSearch ? 5 : 10);
        return new double[]{r, f * (cfg.ballDiameterCm / 2.0) / r};
    }

    public void release() {
        Mat[] all = {hsv, mask, mask2, small, hierarchy};
        for (Mat m : all) {
            if (m != null) {
                m.release();
            }
        }
        hsv = mask = mask2 = small = hierarchy = null;
        for (Mat k : kernels.values()) {
            k.release();
        }
        kernels.clear();
        if (outlines != null) {
            outlines.release();
        }
        outlineFrame = 0;
        outlineHistory.clear();
    }


    public double[] samplePatch(Mat rgb, int centerX, int centerY, int half) {
        if (rgb == null || rgb.empty()) {
            return null;
        }
        int x0 = Math.max(0, centerX - half);
        int y0 = Math.max(0, centerY - half);
        int x1 = Math.min(rgb.cols(), centerX + half + 1);
        int y1 = Math.min(rgb.rows(), centerY + half + 1);
        if (x1 - x0 < 2 || y1 - y0 < 2) {
            return null;
        }
        Mat src = rgb.submat(y0, y1, x0, x1);
        Mat dst = new Mat();
        try {
            Imgproc.cvtColor(src, dst, Imgproc.COLOR_RGB2HSV);
            int n = dst.rows() * dst.cols();
            byte[] buf = new byte[n * 3];
            dst.get(0, 0, buf);
            double[] s = new double[n];
            double[] v = new double[n];
            double sumSin = 0;
            double sumCos = 0;
            for (int i = 0; i < n; i++) {
                double a = (buf[3 * i] & 0xFF) * Math.PI / 90.0;
                sumSin += Math.sin(a);
                sumCos += Math.cos(a);
                s[i] = buf[3 * i + 1] & 0xFF;
                v[i] = buf[3 * i + 2] & 0xFF;
            }
            double mean = Math.atan2(sumSin, sumCos) * 90.0 / Math.PI;
            if (mean < 0) {
                mean += 180;
            }
            double[] dev = new double[n];
            for (int i = 0; i < n; i++) {
                double d = (buf[3 * i] & 0xFF) - mean;
                if (d > 90) {
                    d -= 180;
                } else if (d < -90) {
                    d += 180;
                }
                dev[i] = d;
            }
            Arrays.sort(dev);
            Arrays.sort(s);
            Arrays.sort(v);
            return new double[]{
                    mean, pct(dev, 0.05), pct(dev, 0.95),
                    pct(s, 0.05), pct(s, 0.50), pct(s, 0.95),
                    pct(v, 0.05), pct(v, 0.50), pct(v, 0.95)};
        } finally {
            src.release();
            dst.release();
        }
    }

    public static BallDetectionConfig.HsvRange suggestRange(BallColor color, double[] stats) {
        double sMedian = stats[4];
        int vMin = (int) Math.max(0, stats[6] - 60);
        if (sMedian < 60) {
            int sMax = (int) Math.min(255, stats[5] + 30);
            return new BallDetectionConfig.HsvRange(color, 0, 179, 0, sMax, vMin, 255);
        }
        int hMin = (int) Math.floor(stats[0] + stats[1] - 8);
        int hMax = (int) Math.ceil(stats[0] + stats[2] + 8);
        hMin = ((hMin % 180) + 180) % 180;
        hMax = ((hMax % 180) + 180) % 180;
        int sMin = (int) Math.max(0, stats[3] - 50);
        return new BallDetectionConfig.HsvRange(color, hMin, hMax, sMin, 255, vMin, 255);
    }

    private static double pct(double[] sorted, double p) {
        int i = (int) Math.round(p * (sorted.length - 1));
        return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
    }


    private void ensureMats(int w, int h) {
        if (hsv == null || hsv.cols() != w || hsv.rows() != h) {
            release();
            hsv = new Mat(h, w, CvType.CV_8UC3);
            mask = new Mat(h, w, CvType.CV_8UC1);
            mask2 = new Mat(h, w, CvType.CV_8UC1);
            small = new Mat();
            hierarchy = new Mat();
        }
        if (maskBuf.length < w * h) {
            maskBuf = new byte[w * h];
        }
        int m = Math.max(16, cfg.maxContourPoints);
        if (px.length < m) {
            px = new double[m];
            py = new double[m];
            active = new boolean[m];
            border = new boolean[m];
            idx = new int[m];
            hullIdx = new int[2 * m];
            sortIdx = new int[m];
        }
    }

    private Mat kernel(int size) {
        Mat k = kernels.get(size);
        if (k == null) {
            k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(size, size));
            kernels.put(size, k);
        }
        return k;
    }

    private static int oddKernel(double px) {
        int k = (int) Math.round(px);
        if (k % 2 == 0) {
            k++;
        }
        return Math.max(3, k);
    }

    private void runRegion(Mat src, int offX, int offY, double scale, BallColor only, List<Cand> out) {
        int w = src.cols();
        int h = src.rows();
        double resScale = 1.0 / scale;
        boolean sub = (w != hsv.cols() || h != hsv.rows());
        Mat hsvR = sub ? hsv.submat(0, h, 0, w) : hsv;
        Mat maskR = sub ? mask.submat(0, h, 0, w) : mask;
        Mat mask2R = sub ? mask2.submat(0, h, 0, w) : mask2;
        try {
            long t = System.nanoTime();
            Imgproc.cvtColor(src, hsvR, Imgproc.COLOR_RGB2HSV);
            nsConvert += System.nanoTime() - t;

            Mat open = kernel(oddKernel(cfg.openKernelPx * resScale));
            Mat close = kernel(oddKernel(cfg.closeKernelPx * resScale));

            for (BallDetectionConfig.HsvRange c : cfg.colors) {
                if (!c.enabled || c.findByOutline || (only != null && c.color != only)) {
                    continue;
                }
                t = System.nanoTime();
                if (c.hMin <= c.hMax) {
                    Core.inRange(hsvR, new Scalar(c.hMin, c.sMin, c.vMin), new Scalar(c.hMax, c.sMax, c.vMax), maskR);
                } else {
                    Core.inRange(hsvR, new Scalar(c.hMin, c.sMin, c.vMin), new Scalar(179, c.sMax, c.vMax), maskR);
                    Core.inRange(hsvR, new Scalar(0, c.sMin, c.vMin), new Scalar(c.hMax, c.sMax, c.vMax), mask2R);
                    Core.bitwise_or(maskR, mask2R, maskR);
                }
                Imgproc.morphologyEx(maskR, maskR, Imgproc.MORPH_OPEN, open);
                Imgproc.morphologyEx(maskR, maskR, Imgproc.MORPH_CLOSE, close);
                maskR.get(0, 0, maskBuf);
                nsMask += System.nanoTime() - t;

                t = System.nanoTime();
                contours.clear();
                Imgproc.findContours(maskR, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_NONE);
                nsContours += System.nanoTime() - t;

                t = System.nanoTime();
                try {
                    for (MatOfPoint m : contours) {
                        int n = m.rows();
                        if (n < 6) {
                            continue;
                        }
                        if (contourBuf.length < 2 * n) {
                            contourBuf = new int[2 * n + 1024];
                        }
                        m.get(0, 0, contourBuf);
                        int before = out.size();
                        processBlob(n, w, h, resScale, out);
                        for (int i = before; i < out.size(); i++) {
                            Cand cand = out.get(i);
                            cand.color = c.color;
                            cand.cx = offX + (cand.cx + 0.5) * scale - 0.5;
                            cand.cy = offY + (cand.cy + 0.5) * scale - 0.5;
                            cand.rms *= scale;
                            cand.ripple *= scale;
                            cand.tol *= scale;
                            cand.r = (cand.r + cfg.radiusBiasPx) * scale;
                        }
                    }
                } finally {
                    for (MatOfPoint m : contours) {
                        m.release();
                    }
                    contours.clear();
                }
                nsFit += System.nanoTime() - t;
            }
        } finally {
            if (sub) {
                hsvR.release();
                maskR.release();
                mask2R.release();
            }
        }
    }

    private Cand refineAtFullResolution(Mat rgb, Cand coarse) {
        double pad = 1.4 * coarse.r + 8;
        int x0 = (int) Math.max(0, Math.floor(coarse.cx - pad));
        int y0 = (int) Math.max(0, Math.floor(coarse.cy - pad));
        int x1 = (int) Math.min(fullW, Math.ceil(coarse.cx + pad) + 1);
        int y1 = (int) Math.min(fullH, Math.ceil(coarse.cy + pad) + 1);
        if (x1 - x0 < 8 || y1 - y0 < 8) {
            return coarse;
        }
        List<Cand> fine = new ArrayList<>();
        Mat sub = rgb.submat(y0, y1, x0, x1);
        try {
            runRegion(sub, x0, y0, 1, coarse.color, fine);
        } finally {
            sub.release();
        }
        Cand best = null;
        double bestDist = coarse.r;
        for (Cand f : fine) {
            double ratio = f.r / coarse.r;
            double dist = Math.hypot(f.cx - coarse.cx, f.cy - coarse.cy);
            if (ratio > 0.5 && ratio < 2.0 && dist < bestDist) {
                best = f;
                bestDist = dist;
            }
        }
        return best != null ? best : coarse;
    }


    private void processBlob(int n, int w, int h, double resScale, List<Cand> out) {
        long twiceArea = 0;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        for (int i = 0; i < n; i++) {
            int x0 = contourBuf[2 * i], y0 = contourBuf[2 * i + 1];
            int j = (i + 1 == n) ? 0 : i + 1;
            twiceArea += (long) x0 * contourBuf[2 * j + 1] - (long) contourBuf[2 * j] * y0;
            if (x0 < minX) minX = x0;
            if (x0 > maxX) maxX = x0;
            if (y0 < minY) minY = y0;
            if (y0 > maxY) maxY = y0;
        }
        double area = Math.abs(twiceArea) / 2.0 + n / 2.0 + 1;
        if (area < cfg.minBlobAreaPx * resScale * resScale) {
            return;
        }

        int m = Math.min(n, cfg.maxContourPoints);
        double spacing = n / (double) m;
        int nActive = 0;
        for (int k = 0; k < m; k++) {
            int i = (int) ((long) k * n / m);
            int x = contourBuf[2 * i], y = contourBuf[2 * i + 1];
            px[k] = x;
            py[k] = y;
            border[k] = x <= 1 || y <= 1 || x >= w - 2 || y >= h - 2;
            active[k] = !border[k];
            if (active[k]) {
                nActive++;
            }
        }
        if (nActive < MIN_FIT_POINTS) {
            return;
        }
        boolean touchesBorder = nActive < m;

        double perimeter = 0;
        for (int k = 0; k < m; k++) {
            int j = (k + 1 == m) ? 0 : k + 1;
            perimeter += Math.hypot(px[j] - px[k], py[j] - py[k]);
        }
        double circularity = perimeter > 0 ? Math.min(1.0, 4 * Math.PI * area / (perimeter * perimeter)) : 0;
        double hullArea = hullPixelArea(m);
        double solidity = hullArea > 0 ? Math.min(1.0, area / hullArea) : 0;

        double diag = Math.hypot(maxX - minX + 1, maxY - minY + 1);
        double minR = Math.max(2.5, cfg.minRadiusPx * resScale);
        double maxR = Math.min(cfg.maxRadiusPx * resScale * fullW / 640.0, 0.8 * diag + 2);

        blob.clear();
        for (int iter = 0; iter < cfg.maxBallsPerBlob && nActive >= MIN_FIT_POINTS; iter++) {
            Cand c = findCircle(m, iter == 0, nActive, minR, maxR, w, h, spacing);
            if (c == null) {
                break;
            }
            blob.add(c);
            double reach = c.r + 1.5 * c.tol;
            nActive = 0;
            for (int k = 0; k < m; k++) {
                if (active[k]) {
                    if (Math.hypot(px[k] - c.cx, py[k] - c.cy) < reach) {
                        active[k] = false;
                    } else {
                        nActive++;
                    }
                }
            }
        }
        if (blob.isEmpty()) {
            return;
        }

        boolean simple = blob.size() == 1 && !touchesBorder;
        if (simple && (circularity < cfg.minCircularity || solidity < cfg.minSolidity)) {
            return;
        }

        int firstNew = out.size();
        for (int pass = 0; pass < 2; pass++) {
            for (Cand c : blob) {
                double raw = c.sup / (double) c.inImage;
                boolean strong = raw >= cfg.strongArcCoverage;
                if (strong != (pass == 0)) {
                    continue;
                }
                boolean contained = false;
                for (Cand s : blob) {
                    if (s != c && s.r > c.r && Math.hypot(c.cx - s.cx, c.cy - s.cy) + c.r < 1.1 * s.r) {
                        contained = true;
                        break;
                    }
                }
                if (contained) {
                    continue;
                }
                int explained = 0;
                for (int i = 0; i < c.merged; i++) {
                    double mx = c.mergedXY[2 * i], my = c.mergedXY[2 * i + 1];
                    for (int j = firstNew; j < out.size(); j++) {
                        Cand s = out.get(j);
                        if (s != c && s.rawCoverage >= cfg.strongArcCoverage
                                && Math.hypot(c.cx - s.cx, c.cy - s.cy) >= 0.75 * Math.max(c.r, s.r)
                                && Math.hypot(mx - s.cx, my - s.cy) < 1.05 * s.r) {
                            explained++;
                            break;
                        }
                    }
                }
                int denom = c.inImage - explained + (c.merged - explained);
                c.coverage = denom > 0 ? Math.min(1.0, c.sup / (double) denom) : 0;
                if (c.coverage < cfg.minArcCoverage) {
                    continue;
                }
                if (c.r < cfg.smallRadiusPx * resScale
                        && (raw < cfg.smallMinCoverage || c.visible < cfg.smallMinVisibleFraction)) {
                    continue;
                }
                c.rawCoverage = raw;
                c.shape = simple
                        ? 0.5 * c.coverage + 0.25 * Math.min(1.0, circularity / 0.85) + 0.25 * solidity
                        : c.coverage;
                out.add(c);
            }
        }
        for (int i = firstNew; i < out.size(); i++) {
            Cand c = out.get(i);
            if (c.merged == 0 || c.rawCoverage < cfg.strongArcCoverage) {
                continue;
            }
            int explained = 0;
            for (int k = 0; k < c.merged; k++) {
                double mx = c.mergedXY[2 * k], my = c.mergedXY[2 * k + 1];
                for (int j = firstNew; j < out.size(); j++) {
                    Cand s = out.get(j);
                    if (s != c && s.rawCoverage >= cfg.strongArcCoverage
                            && Math.hypot(c.cx - s.cx, c.cy - s.cy) >= 0.75 * Math.max(c.r, s.r)
                            && Math.hypot(mx - s.cx, my - s.cy) < 1.05 * s.r) {
                        explained++;
                        break;
                    }
                }
            }
            int denom = c.inImage - explained + (c.merged - explained);
            c.coverage = denom > 0 ? Math.min(1.0, c.sup / (double) denom) : 0;
            if (!simple) {
                c.shape = c.coverage;
            }
        }
    }

    private double hullPixelArea(int m) {
        for (int i = 0; i < m; i++) {
            int j = i;
            while (j > 0 && less(i, sortIdx[j - 1])) {
                sortIdx[j] = sortIdx[j - 1];
                j--;
            }
            sortIdx[j] = i;
        }
        int k = 0;
        for (int i = 0; i < m; i++) {
            while (k >= 2 && cross(hullIdx[k - 2], hullIdx[k - 1], sortIdx[i]) <= 0) {
                k--;
            }
            hullIdx[k++] = sortIdx[i];
        }
        int lower = k + 1;
        for (int i = m - 2; i >= 0; i--) {
            while (k >= lower && cross(hullIdx[k - 2], hullIdx[k - 1], sortIdx[i]) <= 0) {
                k--;
            }
            hullIdx[k++] = sortIdx[i];
        }
        int count = k - 1;
        if (count < 3) {
            return 0;
        }
        double twice = 0;
        double perim = 0;
        for (int i = 0; i < count; i++) {
            int a = hullIdx[i], b = hullIdx[(i + 1) % count];
            twice += px[a] * py[b] - px[b] * py[a];
            perim += Math.hypot(px[b] - px[a], py[b] - py[a]);
        }
        return Math.abs(twice) / 2.0 + perim / 2.0 + 1;
    }

    private boolean less(int a, int b) {
        return px[a] < px[b] || (px[a] == px[b] && py[a] < py[b]);
    }

    private double cross(int o, int a, int b) {
        return (px[a] - px[o]) * (py[b] - py[o]) - (py[a] - py[o]) * (px[b] - px[o]);
    }


    private double tol(double r) {
        return Math.min(cfg.inlierTolMaxPx, Math.max(cfg.inlierTolPx, cfg.inlierTolFrac * r));
    }

    private Cand findCircle(int m, boolean first, int nActive, double minR, double maxR, int w, int h, double spacing) {
        Arrays.fill(topScore, -1);

        if (first) {
            int cnt = 0;
            for (int k = 0; k < m; k++) {
                if (active[k]) {
                    idx[cnt++] = k;
                }
            }
            if (fitCircle(cnt, false) && fit[2] >= 0.7 * minR && fit[2] <= 1.2 * maxR) {
                long score = score(m, fit[0], fit[1], fit[2]);
                if (score % 1000 >= 0.9 * nActive) {
                    Cand c = refineAndEvaluate(m, fit[0], fit[1], fit[2], minR, maxR, w, h, spacing);
                    if (c != null) {
                        return c;
                    }
                }
                offer(fit[0], fit[1], fit[2], score);
            }
        }

        int[] spans = {m / 3, m / 5, m / 8, m / 12, m / 20};
        int lastSpan = -1;
        for (int s : spans) {
            if (s < 2 || s == lastSpan) {
                continue;
            }
            lastSpan = s;
            int step = Math.max(1, s / 2);
            for (int i = 0; i < m; i += step) {
                int a = i, b = (i + s) % m, c = (i + 2 * s) % m;
                if (!active[a] || !active[b] || !active[c]) {
                    continue;
                }
                if (!circleFrom3(px[a], py[a], px[b], py[b], px[c], py[c])) {
                    continue;
                }
                if (fit[2] < 0.7 * minR || fit[2] > 1.2 * maxR) {
                    continue;
                }
                offer(fit[0], fit[1], fit[2], score(m, fit[0], fit[1], fit[2]));
            }
        }

        for (int t = 0; t < TOP_HYPOTHESES; t++) {
            if (topScore[t] < 0) {
                break;
            }
            Cand c = refineAndEvaluate(m, top[t][0], top[t][1], top[t][2], minR, maxR, w, h, spacing);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    private void offer(double cx, double cy, double r, long score) {
        for (int t = 0; t < TOP_HYPOTHESES; t++) {
            if (topScore[t] >= 0 && Math.hypot(cx - top[t][0], cy - top[t][1]) < 0.25 * r
                    && Math.abs(r - top[t][2]) < 0.25 * r) {
                if (score <= topScore[t]) {
                    return;
                }
                for (int u = t; u < TOP_HYPOTHESES - 1; u++) {
                    topScore[u] = topScore[u + 1];
                    System.arraycopy(top[u + 1], 0, top[u], 0, 3);
                }
                topScore[TOP_HYPOTHESES - 1] = -1;
                break;
            }
        }
        for (int t = 0; t < TOP_HYPOTHESES; t++) {
            if (score > topScore[t]) {
                for (int u = TOP_HYPOTHESES - 1; u > t; u--) {
                    topScore[u] = topScore[u - 1];
                    System.arraycopy(top[u - 1], 0, top[u], 0, 3);
                }
                topScore[t] = score;
                top[t][0] = cx;
                top[t][1] = cy;
                top[t][2] = r;
                return;
            }
        }
    }

    private long score(int m, double cx, double cy, double r) {
        double tol = tol(r);
        double lo = Math.max(0, r - tol);
        double lo2 = lo * lo;
        double hi2 = (r + tol) * (r + tol);
        long bits = 0;
        int cnt = 0;
        for (int k = 0; k < m; k++) {
            if (!active[k]) {
                continue;
            }
            double dx = px[k] - cx, dy = py[k] - cy;
            double d2 = dx * dx + dy * dy;
            if (d2 >= lo2 && d2 <= hi2) {
                cnt++;
                bits |= 1L << sector(dx, dy);
            }
        }
        return Long.bitCount(bits) * 1000L + Math.min(cnt, 999);
    }

    private static int sector(double dx, double dy) {
        double ax = Math.abs(dx), ay = Math.abs(dy);
        double s = ax + ay;
        if (s == 0) {
            return 0;
        }
        double t = ay / s;
        double a;
        if (dx >= 0) {
            a = dy >= 0 ? t : 4 - t;
        } else {
            a = dy >= 0 ? 2 - t : 2 + t;
        }
        int b = (int) (a * 9);
        return b >= 36 ? 35 : b;
    }

    private Cand refineAndEvaluate(int m, double cx, double cy, double r, double minR, double maxR, int w, int h, double spacing) {
        int lastCnt = -1;
        for (int it = 0; it < 5; it++) {
            double tol = tol(r) * (it < 2 ? 1.5 : 1.0);
            int cnt = 0;
            for (int k = 0; k < m; k++) {
                if (active[k] && Math.abs(Math.hypot(px[k] - cx, py[k] - cy) - r) <= tol) {
                    idx[cnt++] = k;
                }
            }
            if (cnt < MIN_FIT_POINTS) {
                return null;
            }
            if (it >= 3 && cnt == lastCnt) {
                break;
            }
            lastCnt = cnt;
            fit[0] = cx;
            fit[1] = cy;
            fit[2] = r;
            if (!fitCircle(cnt, true)) {
                break;
            }
            cx = fit[0];
            cy = fit[1];
            r = fit[2];
        }
        return evaluate(m, cx, cy, r, minR, maxR, w, h, spacing);
    }

    private Cand evaluate(int m, double cx, double cy, double r, double minR, double maxR, int w, int h, double spacing) {
        if (!(r >= minR && r <= maxR)) {
            return null;
        }
        double tol = tol(r);
        int nb = (int) Math.round(2 * Math.PI * r / Math.max(2.0, 1.5 * spacing));
        nb = Math.max(12, Math.min(MAX_BINS, nb));
        Arrays.fill(binSup, 0, nb, false);
        int cnt = 0;
        double ss = 0;
        double scc = 0, sss = 0, scs = 0, sec = 0, ses = 0;
        for (int k = 0; k < m; k++) {
            if (!active[k]) {
                continue;
            }
            double dx = px[k] - cx, dy = py[k] - cy;
            double d2 = dx * dx + dy * dy;
            double e = Math.sqrt(d2) - r;
            if (Math.abs(e) <= tol) {
                int b = (int) ((Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI) * nb);
                binSup[b >= nb ? nb - 1 : b] = true;
                cnt++;
                ss += e * e;
                double c2 = (dx * dx - dy * dy) / d2, s2 = 2 * dx * dy / d2;
                scc += c2 * c2;
                sss += s2 * s2;
                scs += c2 * s2;
                sec += e * c2;
                ses += e * s2;
            }
        }
        if (cnt < MIN_FIT_POINTS) {
            return null;
        }
        double ssRough = ss;
        double stretchA = 0, stretchB = 0;
        double det = scc * sss - scs * scs;
        if (det > 1e-6 * cnt * cnt) {
            stretchA = (sec * sss - ses * scs) / det;
            stretchB = (ses * scc - sec * scs) / det;
            ssRough = Math.max(0, ss - stretchA * sec - stretchB * ses);
        }
        double roughness = Math.sqrt(ssRough / cnt);

        Cand c = new Cand();
        double[] mergedXY = new double[2 * nb];
        double delta = Math.max(2.0, 0.15 * r);
        double edge = 1.5;
        for (int b = 0; b < nb; b++) {
            double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
            double ux = Math.cos(ang), uy = Math.sin(ang);
            double x = cx + r * ux, y = cy + r * uy;
            binUsable[b] = false;
            if (x < edge || y < edge || x > w - 1 - edge || y > h - 1 - edge) {
                continue;
            }
            c.inImage++;
            if (binSup[b]) {
                c.sup++;
                binUsable[b] = true;
            } else {
                double ox = cx + (r + delta) * ux, oy = cy + (r + delta) * uy;
                boolean inner = maskAt(cx + (r - delta) * ux, cy + (r - delta) * uy, w, h);
                if (inner && maskAt(ox, oy, w, h)) {
                    mergedXY[2 * c.merged] = ox;
                    mergedXY[2 * c.merged + 1] = oy;
                    c.merged++;
                } else {
                    binUsable[b] = inner;
                }
            }
        }
        if (c.inImage == 0 || c.sup * 360.0 / nb < cfg.minArcDeg) {
            return null;
        }
        boolean wide = c.sup * 360.0 / nb >= 270;
        double limit = Math.max(cfg.maxResidualPx, cfg.maxResidualFrac * r);
        if (wide ? roughness > limit : Math.sqrt(ss / cnt) > 1.5 * limit) {
            return null;
        }
        double ripple = 0;
        boolean ring = false;
        if (nb >= 20) {
            Arrays.fill(binSum, 0, nb, 0);
            Arrays.fill(binCount, 0, nb, 0);
            double band = 0.15 * r;
            for (int k = 0; k < m; k++) {
                if (border[k]) {
                    continue;
                }
                double dx = px[k] - cx, dy = py[k] - cy;
                double e = Math.sqrt(dx * dx + dy * dy) - r;
                if (Math.abs(e) > band) {
                    continue;
                }
                int b = (int) ((Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI) * nb);
                if (b >= nb) {
                    b = nb - 1;
                }
                if (binUsable[b]) {
                    binSum[b] += e;
                    binCount[b]++;
                }
            }
            Arrays.fill(harm, 0);
            int usable = 0;
            for (int b = 0; b < nb; b++) {
                if (binCount[b] == 0) {
                    continue;
                }
                usable++;
                double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
                double e = binSum[b] / binCount[b] - stretchA * Math.cos(2 * ang) - stretchB * Math.sin(2 * ang);
                for (int n = 5; n <= 8; n++) {
                    harm[2 * (n - 5)] += e * Math.cos(n * ang);
                    harm[2 * (n - 5) + 1] += e * Math.sin(n * ang);
                }
            }
            ring = usable >= 0.7 * nb;
            for (int n = 0; n < 4 && usable > 0; n++) {
                ripple = Math.max(ripple, 2 * Math.hypot(harm[2 * n], harm[2 * n + 1]) / usable);
            }
        }
        if (ring && ripple > Math.max(cfg.maxRipplePx, cfg.maxRippleFrac * r)) {
            return null;
        }
        int open = c.inImage - c.merged;
        if (open <= 0 || c.sup / (double) open < cfg.minArcCoverage) {
            return null;
        }

        double step = Math.max(1.0, r / 12.0);
        double rr = 0.92 * r;
        int total = 0, inReg = 0, on = 0;
        for (double yy = cy - rr; yy <= cy + rr; yy += step) {
            for (double xx = cx - rr; xx <= cx + rr; xx += step) {
                double dx = xx - cx, dy = yy - cy;
                if (dx * dx + dy * dy > rr * rr) {
                    continue;
                }
                total++;
                int ix = (int) Math.round(xx), iy = (int) Math.round(yy);
                if (ix >= 0 && iy >= 0 && ix < w && iy < h) {
                    inReg++;
                    if (maskBuf[iy * w + ix] != 0) {
                        on++;
                    }
                }
            }
        }
        if (inReg == 0 || total == 0) {
            return null;
        }
        c.fill = on / (double) inReg;
        c.visible = on / (double) total;
        if (c.fill < cfg.minFillInImage || c.visible < cfg.minVisibleFraction) {
            return null;
        }

        c.cx = cx;
        c.cy = cy;
        c.r = r;
        c.mergedXY = mergedXY;
        c.ripple = ring ? ripple : 0;
        c.rms = wide ? roughness : Math.sqrt(ss / cnt);
        c.tol = tol;
        c.supBins = Arrays.copyOf(binSup, nb);
        return c;
    }

    private boolean maskAt(double x, double y, int w, int h) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        return ix >= 0 && iy >= 0 && ix < w && iy < h && maskBuf[iy * w + ix] != 0;
    }


    private boolean circleFrom3(double x1, double y1, double x2, double y2, double x3, double y3) {
        double ax = x2 - x1, ay = y2 - y1, bx = x3 - x1, by = y3 - y1;
        double d = 2 * (ax * by - ay * bx);
        if (Math.abs(d) < 1e-6) {
            return false;
        }
        double a2 = ax * ax + ay * ay, b2 = bx * bx + by * by;
        double ux = (by * a2 - ay * b2) / d, uy = (ax * b2 - bx * a2) / d;
        fit[0] = x1 + ux;
        fit[1] = y1 + uy;
        fit[2] = Math.hypot(ux, uy);
        return true;
    }

    private boolean fitCircle(int cnt, boolean hasInit) {
        return fitCircle(px, py, idx, cnt, hasInit, fit);
    }

    static boolean fitCircle(double[] px, double[] py, int[] idx, int cnt, boolean hasInit, double[] fit) {
        if (cnt < 3) {
            return false;
        }
        double mx = 0, my = 0;
        for (int i = 0; i < cnt; i++) {
            mx += px[idx[i]];
            my += py[idx[i]];
        }
        mx /= cnt;
        my /= cnt;

        double a, b, r;
        if (hasInit) {
            a = fit[0] - mx;
            b = fit[1] - my;
            r = fit[2];
        } else {
            double suu = 0, svv = 0, suv = 0, suuu = 0, svvv = 0, suvv = 0, svuu = 0;
            for (int i = 0; i < cnt; i++) {
                double u = px[idx[i]] - mx, v = py[idx[i]] - my;
                suu += u * u;
                svv += v * v;
                suv += u * v;
                suuu += u * u * u;
                svvv += v * v * v;
                suvv += u * v * v;
                svuu += v * u * u;
            }
            double det = suu * svv - suv * suv;
            if (Math.abs(det) < 1e-9 * Math.max(1.0, suu * svv)) {
                return false;
            }
            double p = 0.5 * (suuu + suvv), q = 0.5 * (svvv + svuu);
            a = (p * svv - q * suv) / det;
            b = (q * suu - p * suv) / det;
            r = Math.sqrt(a * a + b * b + (suu + svv) / cnt);
        }

        double a0 = a, b0 = b, r0 = r;
        for (int it = 0; it < 5; it++) {
            double j11 = 0, j12 = 0, j13 = 0, j22 = 0, j23 = 0, g1 = 0, g2 = 0, g3 = 0;
            for (int i = 0; i < cnt; i++) {
                double dx = px[idx[i]] - mx - a, dy = py[idx[i]] - my - b;
                double d = Math.sqrt(dx * dx + dy * dy);
                if (d < 1e-9) {
                    continue;
                }
                double jx = -dx / d, jy = -dy / d;
                double e = d - r;
                j11 += jx * jx;
                j12 += jx * jy;
                j13 -= jx;
                j22 += jy * jy;
                j23 -= jy;
                g1 += jx * e;
                g2 += jy * e;
                g3 -= e;
            }
            double j33 = cnt;
            double lambda = 1e-6 * (j11 + j22 + j33);
            j11 += lambda;
            j22 += lambda;
            j33 += lambda;
            double det = j11 * (j22 * j33 - j23 * j23) - j12 * (j12 * j33 - j23 * j13) + j13 * (j12 * j23 - j22 * j13);
            if (Math.abs(det) < 1e-12) {
                break;
            }
            double r1 = -g1, r2 = -g2, r3 = -g3;
            double da = (r1 * (j22 * j33 - j23 * j23) - j12 * (r2 * j33 - j23 * r3) + j13 * (r2 * j23 - j22 * r3)) / det;
            double db = (j11 * (r2 * j33 - j23 * r3) - r1 * (j12 * j33 - j23 * j13) + j13 * (j12 * r3 - r2 * j13)) / det;
            double dr = (j11 * (j22 * r3 - r2 * j23) - j12 * (j12 * r3 - r2 * j13) + r1 * (j12 * j23 - j22 * j13)) / det;
            a += da;
            b += db;
            r += dr;
            if (Math.abs(da) + Math.abs(db) + Math.abs(dr) < 1e-3) {
                break;
            }
        }
        if (Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(r) || r <= 0 || r > 1e5) {
            a = a0;
            b = b0;
            r = r0;
        }
        fit[0] = a + mx;
        fit[1] = b + my;
        fit[2] = r;
        return r > 0 && !Double.isNaN(r);
    }


    private void refineEdge(Mat rgb, Cand c) {
        if (c.supBins == null || c.r > cfg.edgeRefineMaxRadiusPx) {
            return;
        }
        int k = (int) Math.min(Math.min(30, cfg.edgeRefineHalfWidthPx), Math.floor(c.r - 1));
        if (k < 2) {
            return;
        }
        int ch = rgb.channels();
        if (ch < 3) {
            return;
        }
        int pad = k + 2;
        int x0 = (int) Math.max(0, Math.floor(c.cx - c.r - pad));
        int y0 = (int) Math.max(0, Math.floor(c.cy - c.r - pad));
        int x1 = (int) Math.min(fullW, Math.ceil(c.cx + c.r + pad) + 1);
        int y1 = (int) Math.min(fullH, Math.ceil(c.cy + c.r + pad) + 1);
        int w = x1 - x0, h = y1 - y0;
        if (w < 4 || h < 4) {
            return;
        }
        if (roiBuf.length < w * h * ch) {
            roiBuf = new byte[w * h * ch];
        }
        Mat sub = rgb.submat(y0, y1, x0, x1);
        try {
            sub.get(0, 0, roiBuf);
        } finally {
            sub.release();
        }

        int nb = c.supBins.length;
        int steps = 2 * k + 1;
        double sumDelta = 0;
        int used = 0, backed = 0;
        for (int b = 0; b < nb; b++) {
            if (!c.supBins[b]) {
                continue;
            }
            backed++;
            double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
            double ux = Math.cos(ang), uy = Math.sin(ang);
            boolean ok = true;
            for (int j = 0; j < steps && ok; j++) {
                double rho = c.r - k + j;
                ok = sample(c.cx + rho * ux - x0, c.cy + rho * uy - y0, w, h, ch, profile, 3 * j);
            }
            if (!ok) {
                continue;
            }
            int last = 3 * (steps - 1);
            double d0 = profile[0] - profile[last], d1 = profile[1] - profile[last + 1], d2 = profile[2] - profile[last + 2];
            if (d0 * d0 + d1 * d1 + d2 * d2 < cfg.edgeRefineMinContrast * cfg.edgeRefineMinContrast) {
                continue;
            }
            double floor = Double.MAX_VALUE;
            for (int j = 0; j < steps - 1; j++) {
                double g0 = profile[3 * j + 3] - profile[3 * j], g1 = profile[3 * j + 4] - profile[3 * j + 1],
                        g2 = profile[3 * j + 5] - profile[3 * j + 2];
                grad[j] = g0 * g0 + g1 * g1 + g2 * g2;
                floor = Math.min(floor, grad[j]);
            }
            double sumW = 0, sumPos = 0;
            for (int j = 0; j < steps - 1; j++) {
                double wgt = grad[j] - floor;
                sumW += wgt;
                sumPos += wgt * (c.r - k + j + 0.5);
            }
            if (sumW <= 0) {
                continue;
            }
            sumDelta += sumPos / sumW - c.r;
            used++;
        }
        if (used >= 6 && used >= 0.5 * backed) {
            double delta = sumDelta / used;
            c.r += Math.max(-k, Math.min(k, delta));
        }
    }

    private boolean sample(double x, double y, int w, int h, int ch, double[] out, int at) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        if (ix < 0 || iy < 0 || ix >= w - 1 || iy >= h - 1) {
            return false;
        }
        double ax = x - ix, ay = y - iy;
        int i00 = (iy * w + ix) * ch, i10 = i00 + ch, i01 = i00 + w * ch, i11 = i01 + ch;
        for (int c = 0; c < 3; c++) {
            double top = (roiBuf[i00 + c] & 0xFF) * (1 - ax) + (roiBuf[i10 + c] & 0xFF) * ax;
            double bottom = (roiBuf[i01 + c] & 0xFF) * (1 - ax) + (roiBuf[i11 + c] & 0xFF) * ax;
            out[at + c] = top * (1 - ay) + bottom * ay;
        }
        return true;
    }


    private BallDetection toDetection(Cand c) {
        double sx = fullW / (double) cfg.width, sy = fullH / (double) cfg.height;
        double fx = cfg.fx * sx, fy = cfg.fy * sy;
        double f = 0.5 * (fx + fy);
        double ballR = cfg.ballDiameterCm / 2.0;

        double x = (c.cx - cfg.cx * sx) / fx, y = (c.cy - cfg.cy * sy) / fy;
        double norm = Math.sqrt(1 + x * x + y * y);
        double cosOff = 1.0 / norm;

        boolean cutByFrame = c.cx - c.r < 0 || c.cy - c.r < 0 || c.cx + c.r > fullW - 1 || c.cy + c.r > fullH - 1;
        boolean partial = cutByFrame || c.visible < cfg.partialVisibleThreshold
                || c.rawCoverage < cfg.partialArcCoverage;

        double tanHalf = c.r * Math.pow(cosOff, 1.5) / f;
        double rangeFromSize = ballR / Math.sin(Math.atan(tanHalf));
        double range = rangeFromSize;

        double right = x / norm, fwd = 1.0 / norm;
        double sizeScore = Double.NaN, sizeRatio = Double.NaN;
        if (cfg.cameraMountConfigured) {
            double th = Math.toRadians(cfg.cameraPitchDownDeg);
            double down = (y * Math.cos(th) + Math.sin(th)) / norm;
            fwd = (Math.cos(th) - y * Math.sin(th)) / norm;
            double impliedHeight = cfg.cameraHeightCm - ballR - rangeFromSize * down;
            if (cfg.sizeCheckEnabled && impliedHeight > cfg.maxBallHeightCm) {
                return null;
            }
            if (down > 1e-3 && cfg.cameraHeightCm > ballR) {
                double rangeFromFloor = (cfg.cameraHeightCm - ballR) / down;
                sizeRatio = rangeFromFloor / rangeFromSize;
                double logRatio = Math.log(sizeRatio);
                sizeScore = Math.exp(-0.5 * (logRatio / cfg.sizeSigmaLog) * (logRatio / cfg.sizeSigmaLog));
                if (cfg.sizeCheckEnabled && sizeRatio < 1.0 / cfg.sizeHardRejectRatio) {
                    return null;
                }
                if (Math.abs(logRatio) <= Math.log(cfg.rangeFusionMaxRatio)) {
                    double relSize = (partial ? 2.0 : 1.0) * 0.7 / c.r;
                    double pitchSigma = Math.toRadians(cfg.cameraPitchSigmaDeg);
                    double relFloor = Math.sqrt(1.0 / (fy * fy) + pitchSigma * pitchSigma) / down;
                    double wSize = 1.0 / (relSize * relSize), wFloor = 1.0 / (relFloor * relFloor);
                    range = (wSize * rangeFromSize + wFloor * rangeFromFloor) / (wSize + wFloor);
                }
            } else {
                sizeScore = cfg.aboveHorizonSizeScore;
            }
            if (!cfg.sizeCheckEnabled) {
                sizeScore = Double.NaN;
            }
        }

        double groundX = range * right, groundY = range * fwd;
        double groundRange = Math.hypot(groundX, groundY);
        double bearing = Math.toDegrees(Math.atan2(groundX, groundY));

        double q = c.rms / (0.03 * c.r + 0.4);
        double residualScore = 1.0 / (1.0 + q * q);
        double sum = cfg.weightColor * c.fill + cfg.weightResidual * residualScore + cfg.weightShape * c.shape;
        double weights = cfg.weightColor + cfg.weightResidual + cfg.weightShape;
        if (!Double.isNaN(sizeScore)) {
            sum += cfg.weightSize * sizeScore;
            weights += cfg.weightSize;
        }
        double confidence = weights > 0 ? Math.max(0, Math.min(1, sum / weights)) : 0;
        if (confidence < cfg.minConfidence) {
            return null;
        }

        return new BallDetection(c.color, c.cx, c.cy, c.r, partial, Math.min(1.0, c.visible), confidence,
                groundRange, bearing, groundX, groundY, c.coverage, c.rms, c.ripple, c.fill, sizeRatio);
    }
}

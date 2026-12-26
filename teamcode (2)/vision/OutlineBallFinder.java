package org.firstinspires.ftc.teamcode.vision;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

class OutlineBallFinder {

    static final class Found {
        double cx, cy, r;
        int bins, inImage, sup;
        boolean[] supBins;
        boolean[] inBins;
        boolean[] brightBins;
        double rawCoverage, coverage;
        double rms, ripple, tol;
        double brightInside;
        double fill, visible;
        int holes;
        int holesBefore;
        double roughShare;
        double rippleShare;
        double rippleConcentration;
    }

    private static final int[][] BANDS = {{4, 6, 8}, {10, 12, 14, 16}};
    private static final int[][] BAND_RADII = {{3, 9}, {8, 17}};
    private static final int A_MAX = 16;
    private static final int PAD = A_MAX + 2;
    private static final int MAX_LEVELS = 6;
    private static final int MAX_BINS = 72;
    private static final int PEAKS_PER_BAND = 30;
    private static final int MAX_CANDIDATES = 60;
    private static final double ALIGN = 0.80;
    private static final int MIN_SECTORS = 10;

    private static final class Level {
        int w, h;
        double scale;
        Mat gray, dx, dy, edges;
        short[] gx, gy;
        byte[] edge;
    }

    private final BallDetectionConfig cfg;
    private Level[] levels = new Level[0];
    private Mat blur0;
    private int fullW, fullH, channels;
    private byte[] frame = new byte[0];

    private final List<double[]> raw = new ArrayList<>();
    private final List<Found> shapes = new ArrayList<>();
    private final List<List<double[]>> votes = new ArrayList<>();
    private Worker[] workers = new Worker[0];
    private ExecutorService pool;
    private Future<?> pending;
    private long prepareNs;

    OutlineBallFinder(BallDetectionConfig cfg) {
        this.cfg = cfg;
    }

    void release() {
        finishPrepare();
        if (pool != null) {
            pool.shutdown();
            try {
                pool.awaitTermination(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            pool = null;
        }
        releaseMats();
    }

    private void releaseMats() {
        for (Level l : levels) {
            l.gray.release();
            l.dx.release();
            l.dy.release();
            l.edges.release();
        }
        levels = new Level[0];
        if (blur0 != null) {
            blur0.release();
            blur0 = null;
        }
    }


    void prepare(Mat rgb, int firstLevel, final List<double[]> recheck) {
        long t0 = System.nanoTime();
        ensure(rgb.cols(), rgb.rows());
        channels = rgb.channels();
        int need = fullW * fullH * channels;
        if (frame.length < need) {
            frame = new byte[need];
        }
        rgb.get(0, 0, frame);

        Level l0 = levels[0];
        Imgproc.cvtColor(rgb, blur0, channels == 4 ? Imgproc.COLOR_RGBA2GRAY : Imgproc.COLOR_RGB2GRAY);
        Imgproc.GaussianBlur(blur0, l0.gray, new Size(5, 5), 1.0);
        for (int i = 1; i < levels.length; i++) {
            Imgproc.pyrDown(i == 1 ? blur0 : levels[i - 1].gray, levels[i].gray);
        }
        final int first = Math.max(0, Math.min(levels.length - 1, firstLevel));
        runParallel(levels.length, new Job() {
            @Override
            public void run(Worker w, int i) {
                Level l = levels[i];
                Imgproc.Sobel(l.gray, l.dx, CvType.CV_16S, 1, 0, 3, 1, 0, Core.BORDER_REPLICATE);
                Imgproc.Sobel(l.gray, l.dy, CvType.CV_16S, 0, 1, 3, 1, 0, Core.BORDER_REPLICATE);
                l.dx.get(0, 0, l.gx);
                l.dy.get(0, 0, l.gy);
                if (recheck == null && i >= first) {
                    Imgproc.Canny(l.dx, l.dy, l.edges, cfg.outlineEdgeLow, cfg.outlineEdgeHigh, true);
                    l.edges.get(0, 0, l.edge);
                }
            }
        });

        final List<double[]> kept = recheck != null ? recheck : search(first);
        final Found[] traced = new Found[kept.size()];
        runParallel(kept.size(), new Job() {
            @Override
            public void run(Worker w, int k) {
                double[] c = kept.get(k);
                traced[k] = w.traceCircle(c[0], c[1], c[2]);
                if (traced[k] != null && c.length > 3) {
                    traced[k].holesBefore = (int) c[3];
                }
            }
        });
        shapes.clear();
        for (Found f : traced) {
            if (f != null) {
                shapes.add(f);
            }
        }
        prepareNs = System.nanoTime() - t0;
    }

    private List<double[]> search(int first) {
        final List<int[]> jobs = new ArrayList<>();
        for (int i = first; i < levels.length; i++) {
            for (int band = 0; band < (i == 0 ? 1 : BANDS.length); band++) {
                jobs.add(new int[]{i, band});
            }
        }
        while (votes.size() < jobs.size()) {
            votes.add(new ArrayList<double[]>());
        }
        runParallel(jobs.size(), new Job() {
            @Override
            public void run(Worker w, int k) {
                List<double[]> dest = votes.get(k);
                dest.clear();
                w.voteLevel(levels[jobs.get(k)[0]], jobs.get(k)[1], dest);
            }
        });
        raw.clear();
        for (int k = 0; k < jobs.size(); k++) {
            raw.addAll(votes.get(k));
        }

        Collections.sort(raw, new Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                return Double.compare(b[3], a[3]);
            }
        });
        List<double[]> kept = new ArrayList<>();
        for (double[] c : raw) {
            boolean dup = false;
            for (double[] k : kept) {
                double ratio = c[2] / k[2];
                if (ratio > 0.87 && ratio < 1.15 && Math.hypot(c[0] - k[0], c[1] - k[1]) < 0.15 * Math.max(c[2], k[2])) {
                    dup = true;
                    break;
                }
            }
            if (dup) {
                continue;
            }
            if (kept.size() == MAX_CANDIDATES) {
                break;
            }
            kept.add(c);
        }
        return kept;
    }

    private void ensure(int w, int h) {
        if (levels.length > 0 && fullW == w && fullH == h) {
            return;
        }
        releaseMats();
        fullW = w;
        fullH = h;
        List<Level> list = new ArrayList<>();
        int lw = w, lh = h;
        double scale = 1;
        while (list.size() < MAX_LEVELS && (list.isEmpty() || Math.min(lw, lh) >= 12)) {
            Level l = new Level();
            l.w = lw;
            l.h = lh;
            l.scale = scale;
            l.gray = new Mat(lh, lw, CvType.CV_8UC1);
            l.dx = new Mat(lh, lw, CvType.CV_16SC1);
            l.dy = new Mat(lh, lw, CvType.CV_16SC1);
            l.edges = new Mat(lh, lw, CvType.CV_8UC1);
            l.gx = new short[lw * lh];
            l.gy = new short[lw * lh];
            l.edge = new byte[lw * lh];
            list.add(l);
            lw = (lw + 1) / 2;
            lh = (lh + 1) / 2;
            scale *= 2;
        }
        levels = list.toArray(new Level[0]);
        blur0 = new Mat(h, w, CvType.CV_8UC1);
    }

    private static final double[] SECTOR_X = new double[36];
    private static final double[] SECTOR_Y = new double[36];

    static {
        for (int b = 0; b < 36; b++) {
            double a = (b + 0.5) / 9.0;
            double x, y;
            if (a < 1) {
                x = 1 - a;
                y = a;
            } else if (a < 2) {
                x = -(a - 1);
                y = 2 - a;
            } else if (a < 3) {
                x = -(3 - a);
                y = -(a - 2);
            } else {
                x = a - 3;
                y = -(4 - a);
            }
            double n = Math.hypot(x, y);
            SECTOR_X[b] = x / n;
            SECTOR_Y[b] = y / n;
        }
    }

    private static final int DIRS = 256;
    private static final double[] DIR_X = new double[DIRS];
    private static final double[] DIR_Y = new double[DIRS];

    static {
        for (int d = 0; d < DIRS; d++) {
            double a = (d + 0.5) * 4.0 / DIRS;
            double x, y;
            if (a < 1) {
                x = 1 - a;
                y = a;
            } else if (a < 2) {
                x = -(a - 1);
                y = 2 - a;
            } else if (a < 3) {
                x = -(3 - a);
                y = -(a - 2);
            } else {
                x = a - 3;
                y = -(4 - a);
            }
            double n = Math.hypot(x, y);
            DIR_X[d] = x / n;
            DIR_Y[d] = y / n;
        }
    }

    private static int direction(int gx, int gy) {
        int ax = gx < 0 ? -gx : gx, ay = gy < 0 ? -gy : gy;
        int s = ax + ay;
        if (s == 0) {
            return -1;
        }
        double t = ay / (double) s;
        double a;
        if (gx >= 0) {
            a = gy >= 0 ? t : 4 - t;
        } else {
            a = gy >= 0 ? 2 - t : 2 + t;
        }
        int d = (int) (a * (DIRS / 4));
        return d >= DIRS ? DIRS - 1 : d;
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


    private double tol(double r) {
        return Math.min(cfg.inlierTolMaxPx, Math.max(cfg.inlierTolPx, cfg.inlierTolFrac * r));
    }

    private static int bins(double r) {
        return (int) Math.max(16, Math.min(MAX_BINS, Math.round(2 * Math.PI * r / 1.5)));
    }

    private static int coarseBins(double r) {
        return (int) Math.max(16, Math.min(48, Math.round(2 * Math.PI * r / 2.0)));
    }

    private final class Worker {
        private int[] acc = new int[0];
        private int[] sm = new int[0];
        private int[] rowSum = new int[0];
        private int[] voteOff = new int[0];
        private final long[] peakKey = new long[PEAKS_PER_BAND];
        private final long[] radMask = new long[A_MAX + 6];
        private final int[] radCount = new int[A_MAX + 6];

        private final double[] rho = new double[MAX_BINS];
        private final int[] pol = new int[MAX_BINS];
        private final boolean[] inFrame = new boolean[MAX_BINS];
        private final double[] prof = new double[64];
        private final int[] profSign = new int[64];
        private final double[] fx = new double[MAX_BINS];
        private final double[] fy = new double[MAX_BINS];
        private final int[] fidx = new int[MAX_BINS];
        private final double[] fit = new double[3];
        private final double[] harm = new double[8];
        private final double[] circle = new double[3];

        private void voteLevel(Level l, int band, List<double[]> dest) {
            int w = l.w, h = l.h;
            int aw = w + 2 * PAD, ah = h + 2 * PAD;
            int[] steps = BANDS[band];
            if (acc.length < aw * ah) {
                acc = new int[aw * ah];
                sm = new int[aw * ah];
                rowSum = new int[aw * ah];
            }
            Arrays.fill(acc, 0, aw * ah, 0);
            int nv = 2 * steps.length;
            if (voteOff.length < DIRS * nv) {
                voteOff = new int[DIRS * nv];
            }
            for (int d = 0; d < DIRS; d++) {
                for (int k = 0; k < steps.length; k++) {
                    double sx = steps[k] * DIR_X[d], sy = steps[k] * DIR_Y[d];
                    voteOff[d * nv + 2 * k] = (int) Math.floor(0.5 + sy) * aw + (int) Math.floor(0.5 + sx);
                    voteOff[d * nv + 2 * k + 1] = (int) Math.floor(0.5 - sy) * aw + (int) Math.floor(0.5 - sx);
                }
            }
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int base = (y + PAD) * aw + PAD;
                for (int x = 0; x < w; x++) {
                    if (l.edge[row + x] == 0) {
                        continue;
                    }
                    int d = direction(l.gx[row + x], l.gy[row + x]);
                    if (d < 0) {
                        continue;
                    }
                    int at = base + x, o = d * nv;
                    for (int k = 0; k < nv; k++) {
                        acc[at + voteOff[o + k]]++;
                    }
                }
            }
            for (int y = 0; y < ah; y++) {
                int row = y * aw;
                for (int x = 1; x < aw - 1; x++) {
                    int i = row + x;
                    rowSum[i] = acc[i - 1] + acc[i] + acc[i + 1];
                }
            }
            for (int y = 1; y < ah - 1; y++) {
                int row = y * aw;
                for (int x = 1; x < aw - 1; x++) {
                    int i = row + x;
                    sm[i] = rowSum[i - aw] + rowSum[i] + rowSum[i + aw];
                }
            }
            int thr = (int) Math.max(5, Math.round(0.3 * 5.66 * steps[0] * 0.75));
            int nPeaks = 0;
            int need = thr;
            for (int y = 2; y < ah - 2; y++) {
                int row = y * aw;
                for (int x = 2; x < aw - 2; x++) {
                    int i = row + x;
                    int v = sm[i];
                    if (v < need) {
                        continue;
                    }
                    boolean isMax = true;
                    for (int dy = -2; dy <= 2 && isMax; dy++) {
                        int j = i + dy * aw;
                        for (int dx = -2; dx <= 2; dx++) {
                            int o = sm[j + dx];
                            if (o > v || (o == v && (dy < 0 || (dy == 0 && dx < 0)))) {
                                isMax = false;
                                break;
                            }
                        }
                    }
                    if (!isMax) {
                        continue;
                    }
                    long key = ((long) v << 32) | i;
                    if (nPeaks < PEAKS_PER_BAND) {
                        peakKey[nPeaks++] = key;
                        if (nPeaks == PEAKS_PER_BAND) {
                            Arrays.sort(peakKey);
                        }
                    } else if (key > peakKey[0]) {
                        int p = 0;
                        while (p + 1 < PEAKS_PER_BAND && peakKey[p + 1] < key) {
                            peakKey[p] = peakKey[p + 1];
                            p++;
                        }
                        peakKey[p] = key;
                    }
                    if (nPeaks == PEAKS_PER_BAND) {
                        need = Math.max(thr, (int) (peakKey[0] >>> 32));
                    }
                }
            }
            for (int p = 0; p < nPeaks; p++) {
                int cell = (int) (peakKey[p] & 0xFFFFFFFFL);
                int px = cell % aw - PAD, py = cell / aw - PAD;
                radiusAt(l, px, py, BAND_RADII[band][0], BAND_RADII[band][1], dest);
            }
        }

        private void radiusAt(Level l, int cx, int cy, int rLo, int rHi, List<double[]> dest) {
            Arrays.fill(radMask, 0);
            Arrays.fill(radCount, 0);
            int reach = rHi + 2;
            int x0 = Math.max(0, cx - reach), x1 = Math.min(l.w - 1, cx + reach);
            int y0 = Math.max(0, cy - reach), y1 = Math.min(l.h - 1, cy + reach);
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    int i = y * l.w + x;
                    if (l.edge[i] == 0) {
                        continue;
                    }
                    double dx = x - cx, dy = y - cy;
                    double d2 = dx * dx + dy * dy;
                    if (d2 < 4 || d2 > reach * reach) {
                        continue;
                    }
                    double gx = l.gx[i], gy = l.gy[i];
                    double dot = dx * gx + dy * gy;
                    if (dot * dot < 0.77 * d2 * (gx * gx + gy * gy)) {
                        continue;
                    }
                    int rb = (int) (Math.sqrt(d2) + 0.5);
                    radMask[rb] |= 1L << sector(dx, dy);
                    radCount[rb]++;
                }
            }
            int firstR = -1;
            for (int pick = 0; pick < 2; pick++) {
                int bestR = -1, bestBits = 0, bestCnt = 0;
                for (int r = rLo; r <= rHi; r++) {
                    if (firstR >= 0 && Math.abs(r - firstR) < 3) {
                        continue;
                    }
                    int bits = Long.bitCount(radMask[r] | radMask[r + 1]);
                    int cnt = radCount[r] + radCount[r + 1];
                    if (bits > bestBits || (bits == bestBits && cnt > bestCnt)) {
                        bestBits = bits;
                        bestCnt = cnt;
                        bestR = r;
                    }
                }
                if (bestR < 0) {
                    return;
                }
                double r = bestR + (radCount[bestR + 1] / (double) Math.max(1, bestCnt));
                int inFrameSectors = 0;
                for (int b = 0; b < 36; b++) {
                    double x = cx + r * SECTOR_X[b], y = cy + r * SECTOR_Y[b];
                    if (x >= 1 && y >= 1 && x <= l.w - 2 && y <= l.h - 2) {
                        inFrameSectors++;
                    }
                }
                if (bestBits >= MIN_SECTORS && inFrameSectors > 0) {
                    dest.add(new double[]{cx * l.scale, cy * l.scale, r * l.scale,
                            Math.min(1.0, bestBits / (double) inFrameSectors)});
                }
                firstR = bestR;
            }
        }

        private Found traceCircle(double cxFull, double cyFull, double rFull) {
            int wl = 0;
            while (wl < levels.length - 1 && rFull / levels[wl].scale >= 24) {
                wl++;
            }
            Level l = levels[wl];
            circle[0] = cxFull / l.scale;
            circle[1] = cyFull / l.scale;
            circle[2] = rFull / l.scale;
            if (!refit(l, 3, true)) {
                return null;
            }
            if (wl > 0) {
                int nb = coarseBins(circle[2]);
                trace(l, circle[0], circle[1], circle[2], Math.max(tol(circle[2]) + 1, 0.15 * circle[2]), true, nb, false);
                int in = 0, sup = 0;
                for (int b = 0; b < nb; b++) {
                    if (inFrame[b]) {
                        in++;
                        if (!Double.isNaN(rho[b]) && Math.abs(rho[b] - circle[2]) <= tol(circle[2])) {
                            sup++;
                        }
                    }
                }
                if (in == 0 || sup < cfg.outlineMinTraceCoverage * in || sup * 360.0 / nb < cfg.minArcDeg) {
                    return null;
                }
                wl--;
                l = levels[wl];
                circle[0] *= 2;
                circle[1] *= 2;
                circle[2] *= 2;
                if (!refit(l, 2, false)) {
                    return null;
                }
            }
            double cx = circle[0], cy = circle[1], r = circle[2];
            double minR = cfg.minRadiusPx / l.scale, maxR = cfg.maxRadiusPx * (fullW / 640.0) / l.scale;
            if (!(r >= minR && r <= maxR)) {
                return null;
            }
            int nb = bins(r);
            double tol = tol(r);
            trace(l, cx, cy, r, Math.max(tol + 1, 0.15 * r), true, nb, true);

            Found f = new Found();
            f.bins = nb;
            f.supBins = new boolean[nb];
            f.inBins = new boolean[nb];
            f.brightBins = new boolean[nb];
            int bright = 0, cnt = 0;
            double ss = 0, scc = 0, sss = 0, scs = 0, sec = 0, ses = 0;
            for (int b = 0; b < nb; b++) {
                f.inBins[b] = inFrame[b];
                if (!inFrame[b]) {
                    continue;
                }
                f.inImage++;
                if (Double.isNaN(rho[b]) || Math.abs(rho[b] - r) > tol) {
                    continue;
                }
                f.supBins[b] = true;
                f.sup++;
                cnt++;
                if (pol[b] > 0) {
                    bright++;
                    f.brightBins[b] = true;
                }
                double e = rho[b] - r;
                double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
                double c2 = Math.cos(2 * ang), s2 = Math.sin(2 * ang);
                ss += e * e;
                scc += c2 * c2;
                sss += s2 * s2;
                scs += c2 * s2;
                sec += e * c2;
                ses += e * s2;
            }
            if (f.inImage == 0 || f.sup < 5 || f.sup * 360.0 / nb < cfg.minArcDeg) {
                return null;
            }
            f.rawCoverage = f.sup / (double) f.inImage;
            f.coverage = f.rawCoverage;
            if (f.rawCoverage < cfg.outlineMinTraceCoverage) {
                return null;
            }
            double ssRough = ss, stretchA = 0, stretchB = 0;
            double det = scc * sss - scs * scs;
            boolean wide = f.sup * 360.0 / nb >= 270;
            if (wide && det > 1e-6 * cnt * cnt) {
                stretchA = (sec * sss - ses * scs) / det;
                stretchB = (ses * scc - sec * scs) / det;
                ssRough = Math.max(0, ss - stretchA * sec - stretchB * ses);
            }
            double rough = Math.sqrt(ssRough / cnt);
            double limit = Math.max(cfg.maxResidualPx, cfg.maxResidualFrac * r);
            if (rough > (wide ? limit : 1.5 * limit)) {
                return null;
            }
            double ripple = 0, rippleShare = 0, concentration = 0;
            if (nb >= 20) {
                Arrays.fill(harm, 0);
                int usable = 0;
                double ee = 0;
                for (int b = 0; b < nb; b++) {
                    if (!inFrame[b] || Double.isNaN(rho[b])) {
                        continue;
                    }
                    usable++;
                    double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
                    double e = rho[b] - r - stretchA * Math.cos(2 * ang) - stretchB * Math.sin(2 * ang);
                    ee += e * e;
                    for (int n = 5; n <= 8; n++) {
                        harm[2 * (n - 5)] += e * Math.cos(n * ang);
                        harm[2 * (n - 5) + 1] += e * Math.sin(n * ang);
                    }
                }
                if (usable >= 0.7 * nb) {
                    for (int n = 0; n < 4; n++) {
                        ripple = Math.max(ripple, 2 * Math.hypot(harm[2 * n], harm[2 * n + 1]) / usable);
                    }
                    concentration = ee > 0 ? Math.min(1.0, 0.5 * ripple * ripple / (ee / usable)) : 0;
                    double rippleLimit = Math.max(cfg.maxRipplePx, cfg.maxRippleFrac * r) * (r < 20 ? 1.5 : 1.0);
                    rippleShare = ripple / rippleLimit;
                    if (rippleShare > cfg.outlineHoleRipple) {
                        return null;
                    }
                }
            }
            f.cx = cx * l.scale;
            f.cy = cy * l.scale;
            f.r = r * l.scale;
            f.rms = rough * l.scale;
            f.roughShare = rough / Math.max(cfg.outlineSmoothPx, cfg.outlineSmoothFrac * r);
            f.ripple = ripple * l.scale;
            f.rippleShare = rippleShare;
            f.rippleConcentration = concentration;
            f.tol = tol * l.scale;
            f.brightInside = bright / (double) cnt;
            return f;
        }

        private boolean refit(Level l, int rounds, boolean wide) {
            double cx = circle[0], cy = circle[1], r = circle[2];
            double minR = cfg.minRadiusPx / l.scale, maxR = cfg.maxRadiusPx * (fullW / 640.0) / l.scale;
            for (int it = 0; it < rounds; it++) {
                boolean first = wide && it == 0;
                int nb = wide ? coarseBins(r) : bins(r);
                double win = first ? Math.max(3.0, 0.35 * r) : wide ? Math.max(2.5, 0.2 * r) : Math.max(2.5, 0.12 * r);
                trace(l, cx, cy, r, Math.min(win, 30), !first, nb, !wide);
                double band = first ? win : 1.5 * tol(r);
                int cnt = 0;
                for (int b = 0; b < nb; b++) {
                    if (!Double.isNaN(rho[b]) && Math.abs(rho[b] - r) <= band) {
                        double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
                        fx[cnt] = cx + rho[b] * Math.cos(ang);
                        fy[cnt] = cy + rho[b] * Math.sin(ang);
                        fidx[cnt] = cnt;
                        cnt++;
                    }
                }
                if (cnt < 5) {
                    return false;
                }
                fit[0] = cx;
                fit[1] = cy;
                fit[2] = r;
                if (!BallDetector.fitCircle(fx, fy, fidx, cnt, true, fit)) {
                    break;
                }
                if (first) {
                    int keep = 0;
                    double lim = Math.max(1.5 * tol(fit[2]), 0.1 * fit[2]);
                    for (int i = 0; i < cnt; i++) {
                        if (Math.abs(Math.hypot(fx[i] - fit[0], fy[i] - fit[1]) - fit[2]) <= lim) {
                            fidx[keep++] = i;
                        }
                    }
                    int inFrameCount = 0;
                    for (int k = 0; k < nb; k++) {
                        if (inFrame[k]) {
                            inFrameCount++;
                        }
                    }
                    if (keep < 5 || keep < cfg.outlineMinTraceCoverage * inFrameCount) {
                        return false;
                    }
                    BallDetector.fitCircle(fx, fy, fidx, keep, true, fit);
                }
                double move = Math.abs(fit[0] - cx) + Math.abs(fit[1] - cy) + Math.abs(fit[2] - r);
                cx = fit[0];
                cy = fit[1];
                r = fit[2];
                if (!(r >= 0.6 * minR && r <= 1.3 * maxR)) {
                    return false;
                }
                if (!first && move < 0.05) {
                    break;
                }
            }
            circle[0] = cx;
            circle[1] = cy;
            circle[2] = r;
            return true;
        }

        private void trace(Level l, double cx, double cy, double r, double win, boolean nearest, int nb, boolean fine) {
            int k = (int) Math.min(31, Math.ceil(win));
            int n = 2 * k + 1;
            int w = l.w, h = l.h;
            double minEdge = cfg.outlineEdgeLow;
            for (int b = 0; b < nb; b++) {
                double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / nb;
                double ux = Math.cos(ang), uy = Math.sin(ang);
                double ex = cx + r * ux, ey = cy + r * uy;
                inFrame[b] = ex >= 1.5 && ey >= 1.5 && ex <= w - 2.5 && ey <= h - 2.5;
                rho[b] = Double.NaN;
                if (!inFrame[b]) {
                    continue;
                }
                double maxA = 0;
                for (int j = 0; j < n; j++) {
                    prof[j] = 0;
                    double rr = r - k + j;
                    if (rr < 0.5) {
                        continue;
                    }
                    double x = cx + rr * ux, y = cy + rr * uy;
                    int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
                    if (ix < 0 || iy < 0 || ix >= w - 1 || iy >= h - 1) {
                        continue;
                    }
                    double gx, gy;
                    if (fine) {
                        double ax = x - ix, ay = y - iy;
                        int i = iy * w + ix;
                        gx = (l.gx[i] * (1 - ax) + l.gx[i + 1] * ax) * (1 - ay)
                                + (l.gx[i + w] * (1 - ax) + l.gx[i + w + 1] * ax) * ay;
                        gy = (l.gy[i] * (1 - ax) + l.gy[i + 1] * ax) * (1 - ay)
                                + (l.gy[i + w] * (1 - ax) + l.gy[i + w + 1] * ax) * ay;
                    } else {
                        int i = (int) (y + 0.5) * w + (int) (x + 0.5);
                        gx = l.gx[i];
                        gy = l.gy[i];
                    }
                    double d = gx * ux + gy * uy;
                    if (Math.abs(d) >= minEdge && d * d >= ALIGN * ALIGN * (gx * gx + gy * gy)) {
                        prof[j] = Math.abs(d);
                        profSign[j] = d < 0 ? 1 : -1;
                        if (prof[j] > maxA) {
                            maxA = prof[j];
                        }
                    }
                }
                if (maxA == 0) {
                    continue;
                }
                int best = -1;
                double bestScore = -Double.MAX_VALUE;
                for (int j = 0; j < n; j++) {
                    double a = prof[j];
                    if (a == 0 || (j > 0 && prof[j - 1] > a) || (j < n - 1 && prof[j + 1] > a)) {
                        continue;
                    }
                    double score;
                    if (nearest) {
                        if (a < 0.25 * maxA) {
                            continue;
                        }
                        score = -Math.abs(j - k) + 1e-6 * a;
                    } else {
                        score = a * (1 - 0.6 * Math.abs(j - k) / (k + 1.0));
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        best = j;
                    }
                }
                if (best < 0) {
                    continue;
                }
                double half = 0.5 * prof[best];
                int lo = best, hi = best;
                while (lo > 0 && prof[lo - 1] >= half && prof[lo - 1] <= prof[lo] && profSign[lo - 1] == profSign[best]) {
                    lo--;
                }
                while (hi < n - 1 && prof[hi + 1] >= half && prof[hi + 1] <= prof[hi] && profSign[hi + 1] == profSign[best]) {
                    hi++;
                }
                double sw = 0, sp = 0;
                for (int j = lo; j <= hi; j++) {
                    double wgt = prof[j] - 0.5 * half;
                    sw += wgt;
                    sp += wgt * j;
                }
                rho[b] = r - k + sp / sw;
                pol[b] = profSign[best];
            }
        }
    }


    private interface Job {
        void run(Worker w, int index);
    }

    private void runParallel(final int count, final Job job) {
        int threads = Math.max(1, cfg.outlineThreads);
        if (workers.length != threads) {
            workers = new Worker[threads];
            for (int i = 0; i < threads; i++) {
                workers[i] = new Worker();
            }
        }
        int helpers = Math.min(threads - 1, count - 1);
        if (helpers <= 0) {
            for (int i = 0; i < count; i++) {
                job.run(workers[0], i);
            }
            return;
        }
        startPool(threads);
        final AtomicInteger next = new AtomicInteger();
        final AtomicInteger done = new AtomicInteger();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        for (int h = 1; h <= helpers; h++) {
            final Worker w = workers[h];
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    drain(w, count, job, next, done, error);
                }
            });
        }
        drain(workers[0], count, job, next, done, error);
        boolean interrupted = false;
        synchronized (done) {
            while (done.get() < count) {
                try {
                    done.wait();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Throwable t = error.get();
        if (t != null) {
            throw new RuntimeException("outline search failed", t);
        }
    }

    private static void drain(Worker w, int count, Job job, AtomicInteger next, AtomicInteger done,
                              AtomicReference<Throwable> error) {
        int i;
        while ((i = next.getAndIncrement()) < count) {
            try {
                job.run(w, i);
            } catch (Throwable t) {
                error.compareAndSet(null, t);
            }
            if (done.incrementAndGet() == count) {
                synchronized (done) {
                    done.notifyAll();
                }
            }
        }
    }

    private void startPool(int threads) {
        if (pool == null) {
            pool = Executors.newFixedThreadPool(threads, new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "ball-outline");
                    t.setDaemon(true);
                    return t;
                }
            });
        }
    }

    void startPrepare(final Mat rgb, final int firstLevel, final List<double[]> recheck) {
        if (cfg.outlineThreads <= 1) {
            prepare(rgb, firstLevel, recheck);
            return;
        }
        startPool(Math.max(1, cfg.outlineThreads));
        pending = pool.submit(new Runnable() {
            @Override
            public void run() {
                prepare(rgb, firstLevel, recheck);
            }
        });
    }

    void finishPrepare() {
        if (pending == null) {
            return;
        }
        Future<?> f = pending;
        pending = null;
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    f.get();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } catch (java.util.concurrent.ExecutionException e) {
            throw new RuntimeException("outline search failed", e.getCause());
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    double getPrepareMs() {
        return prepareNs / 1e6;
    }



    void find(BallDetectionConfig.HsvRange range, List<double[]> others, List<Found> out) {
        List<Found> pool = new ArrayList<>();
        for (Found s : shapes) {
            Found f = copy(s);
            measureInside(f, range);
            f.holes = Math.max(countHoles(f), s.holesBefore);
            if (f.fill >= cfg.minFillInImage && f.visible >= cfg.minVisibleFraction) {
                pool.add(f);
            }
        }
        Collections.sort(pool, new Comparator<Found>() {
            @Override
            public int compare(Found a, Found b) {
                return Double.compare(b.rawCoverage, a.rawCoverage);
            }
        });
        double[] circ = new double[3];
        List<Found> crossing = new ArrayList<>();
        for (Found f : pool) {
            crossing.clear();
            for (Found g : pool) {
                circ[0] = g.cx;
                circ[1] = g.cy;
                circ[2] = g.r;
                if (g != f && g.rawCoverage >= cfg.minArcCoverage && inFront(circ, f)
                        && Math.hypot(f.cx - g.cx, f.cy - g.cy) < f.r + g.r) {
                    crossing.add(g);
                }
            }
            if (crossing.isEmpty()) {
                continue;
            }
            int all = 0, used = 0, bright = 0;
            for (int b = 0; b < f.bins; b++) {
                if (!f.supBins[b]) {
                    continue;
                }
                all++;
                double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / f.bins;
                double x = f.cx + f.r * Math.cos(ang), y = f.cy + f.r * Math.sin(ang);
                boolean across = false;
                for (Found g : crossing) {
                    if (Math.hypot(x - g.cx, y - g.cy) < g.r) {
                        across = true;
                        break;
                    }
                }
                if (!across) {
                    used++;
                    if (f.brightBins[b]) {
                        bright++;
                    }
                }
            }
            if (used > 0 && used >= 0.5 * all) {
                f.brightInside = bright / (double) used;
            }
        }
        List<Found> accepted = new ArrayList<>();
        List<double[]> fronts = new ArrayList<>(others);
        for (int pass = 0; pass < 2; pass++) {
            for (Found f : pool) {
                boolean dup = false;
                for (Found a : accepted) {
                    double ratio = f.r / a.r;
                    if (ratio > 0.7 && ratio < 1.43
                            && Math.hypot(f.cx - a.cx, f.cy - a.cy) < cfg.duplicateCenterFrac * Math.max(f.r, a.r)) {
                        dup = true;
                        break;
                    }
                }
                if (dup) {
                    continue;
                }
                boolean bright = f.brightInside >= cfg.outlineMinBrightInside;
                boolean cut = f.visible < 0.97;
                double smallR = cfg.smallRadiusPx;
                boolean small = f.r < smallR;
                boolean manyHoles = f.holes >= cfg.outlineHoleCount;
                double need = small ? cfg.outlineSmallCoverage : f.r < 2 * smallR ? cfg.outlineMidCoverage
                        : cut ? cfg.outlineCutCoverage : cfg.outlineWholeCoverage;
                double fill = f.fill;

                f.coverage = f.rawCoverage;
                if (pass == 1) {
                    if (!bright || f.r < 1.5 * smallR || f.rawCoverage < cfg.minArcCoverage) {
                        continue;
                    }
                    double reach = 2 * Math.max(1.0, f.r / 36);
                    int explained = 0;
                    for (int b = 0; b < f.bins; b++) {
                        if (!f.inBins[b] || f.supBins[b]) {
                            continue;
                        }
                        double ang = -Math.PI + (b + 0.5) * 2 * Math.PI / f.bins;
                        double x = f.cx + f.r * Math.cos(ang), y = f.cy + f.r * Math.sin(ang);
                        for (double[] n : fronts) {
                            if (inFront(n, f) && Math.hypot(x - n[0], y - n[1]) < 1.1 * n[2] + reach) {
                                explained++;
                                break;
                            }
                        }
                    }
                    if (explained == 0 || explained > 0.45 * f.inImage) {
                        continue;
                    }
                    f.coverage = Math.min(1.0, f.sup / (double) (f.inImage - explained));
                    need = Math.max(need, cfg.outlineHiddenCoverage);
                    fill = fillBeside(f, range, fronts);
                }
                boolean covered = f.coverage >= need;
                boolean strict = cut || pass == 1;
                double roughLimit = cut && f.visible < 0.5 ? cfg.outlineBelowHalfSmooth : 1.0;
                boolean clean = f.roughShare <= roughLimit && f.brightInside >= cfg.outlineStrictBrightInside;
                boolean ok;
                if (small && cut) {
                    ok = false;
                } else if (cut && f.visible < (f.r < 1.5 * smallR ? cfg.outlineSmallCutVisible : cfg.outlineMinVisibleFraction)) {
                    ok = false;
                } else if (f.rippleShare > 1 && !manyHoles
                        && (strict || f.rippleConcentration >= cfg.outlineCornerConcentration)) {
                    ok = false;
                } else if (fill < cfg.outlineMinFill && !manyHoles) {
                    ok = false;
                } else if (strict && !clean) {
                    ok = false;
                } else if (!bright) {
                    ok = manyHoles && covered;
                } else {
                    ok = covered || (manyHoles && !small && f.coverage >= cfg.outlineHoleCoverage);
                }
                if (!ok) {
                    continue;
                }
                accepted.add(f);
                fronts.add(new double[]{f.cx, f.cy, f.r});
            }
        }
        out.addAll(accepted);
    }

    private static boolean inFront(double[] n, Found f) {
        return n[2] >= 0.33 * f.r && n[2] <= 3 * f.r
                && Math.hypot(f.cx - n[0], f.cy - n[1]) >= 0.75 * Math.max(f.r, n[2]);
    }

    private double fillBeside(Found f, BallDetectionConfig.HsvRange range, List<double[]> fronts) {
        double step = Math.max(1.0, f.r / 12.0);
        double rr = 0.9 * f.r;
        int seen = 0, on = 0;
        for (double yy = f.cy - rr; yy <= f.cy + rr; yy += step) {
            for (double xx = f.cx - rr; xx <= f.cx + rr; xx += step) {
                double dx = xx - f.cx, dy = yy - f.cy;
                int ix = (int) Math.round(xx), iy = (int) Math.round(yy);
                if (dx * dx + dy * dy > rr * rr || ix < 0 || iy < 0 || ix >= fullW || iy >= fullH) {
                    continue;
                }
                boolean behind = false;
                for (double[] n : fronts) {
                    if (inFront(n, f) && Math.hypot(xx - n[0], yy - n[1]) < 1.1 * n[2]) {
                        behind = true;
                        break;
                    }
                }
                if (!behind) {
                    seen++;
                    if (matches(ix, iy, range)) {
                        on++;
                    }
                }
            }
        }
        return seen > 0 ? on / (double) seen : 0;
    }

    private int countHoles(Found f) {
        List<Found> holes = new ArrayList<>();
        for (Found h : shapes) {
            if (h.r < 0.10 * f.r || h.r > 0.22 * f.r || h.inImage < h.bins || h.rawCoverage < 0.7) {
                continue;
            }
            if (Math.hypot(h.cx - f.cx, h.cy - f.cy) + 0.3 * h.r > 0.9 * f.r) {
                continue;
            }
            if (Math.abs(h.brightInside - 0.5) < 0.25) {
                continue;
            }
            boolean again = false;
            for (Found o : holes) {
                if (Math.hypot(h.cx - o.cx, h.cy - o.cy) < h.r + o.r) {
                    again = true;
                    break;
                }
            }
            if (!again) {
                holes.add(h);
            }
        }
        return holes.size();
    }

    private static Found copy(Found s) {
        Found f = new Found();
        f.cx = s.cx;
        f.cy = s.cy;
        f.r = s.r;
        f.bins = s.bins;
        f.inImage = s.inImage;
        f.sup = s.sup;
        f.supBins = s.supBins;
        f.inBins = s.inBins;
        f.brightBins = s.brightBins;
        f.rawCoverage = s.rawCoverage;
        f.coverage = s.coverage;
        f.rms = s.rms;
        f.ripple = s.ripple;
        f.tol = s.tol;
        f.brightInside = s.brightInside;
        f.roughShare = s.roughShare;
        f.rippleShare = s.rippleShare;
        f.rippleConcentration = s.rippleConcentration;
        return f;
    }

    private void measureInside(Found f, BallDetectionConfig.HsvRange range) {
        double step = Math.max(1.0, f.r / 12.0);
        double rr = 0.9 * f.r;
        int total = 0, inReg = 0, on = 0;
        for (double yy = f.cy - rr; yy <= f.cy + rr; yy += step) {
            for (double xx = f.cx - rr; xx <= f.cx + rr; xx += step) {
                double dx = xx - f.cx, dy = yy - f.cy;
                if (dx * dx + dy * dy > rr * rr) {
                    continue;
                }
                total++;
                int ix = (int) Math.round(xx), iy = (int) Math.round(yy);
                if (ix >= 0 && iy >= 0 && ix < fullW && iy < fullH) {
                    inReg++;
                    if (matches(ix, iy, range)) {
                        on++;
                    }
                }
            }
        }
        f.fill = inReg > 0 ? on / (double) inReg : 0;
        f.visible = total > 0 ? inReg / (double) total : 0;
    }

    private boolean matches(int x, int y, BallDetectionConfig.HsvRange range) {
        int i = (y * fullW + x) * channels;
        int r = frame[i] & 0xFF, g = frame[i + 1] & 0xFF, b = frame[i + 2] & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max < range.vMin || max > range.vMax) {
            return false;
        }
        int s = max == 0 ? 0 : (255 * (max - min) + max / 2) / max;
        if (s < range.sMin || s > range.sMax) {
            return false;
        }
        if (range.hMin <= 0 && range.hMax >= 179) {
            return true;
        }
        double hue;
        if (max == min) {
            hue = 0;
        } else if (max == r) {
            hue = 60.0 * (g - b) / (max - min);
        } else if (max == g) {
            hue = 120 + 60.0 * (b - r) / (max - min);
        } else {
            hue = 240 + 60.0 * (r - g) / (max - min);
        }
        if (hue < 0) {
            hue += 360;
        }
        int hh = (int) Math.round(hue / 2);
        if (hh >= 180) {
            hh -= 180;
        }
        return range.hMin <= range.hMax ? hh >= range.hMin && hh <= range.hMax : hh >= range.hMin || hh <= range.hMax;
    }
}

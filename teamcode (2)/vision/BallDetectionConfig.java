package org.firstinspires.ftc.teamcode.vision;

public class BallDetectionConfig {

    public static class HsvRange {
        public final BallColor color;
        public int hMin, hMax, sMin, sMax, vMin, vMax;
        public boolean enabled = true;
        public boolean findByOutline = false;

        public HsvRange(BallColor color, int hMin, int hMax, int sMin, int sMax, int vMin, int vMax) {
            this.color = color;
            this.hMin = hMin;
            this.hMax = hMax;
            this.sMin = sMin;
            this.sMax = sMax;
            this.vMin = vMin;
            this.vMax = vMax;
        }

        @Override
        public String toString() {
            return color + " H " + hMin + "-" + hMax + "  S " + sMin + "-" + sMax + "  V " + vMin + "-" + vMax;
        }
    }


    public double ballDiameterCm = 7.2;

    public final HsvRange[] colors = {
            new HsvRange(BallColor.WHITE, 0, 179, 0, 80, 70, 255),
            new HsvRange(BallColor.BLUE, 100, 130, 90, 255, 40, 255),
            new HsvRange(BallColor.YELLOW, 18, 36, 130, 255, 70, 255),
    };

    public BallDetectionConfig() {
        colors[0].findByOutline = true;
    }


    public double floorTop = 0;

    public static BallDetectionConfig yellowTest() {
        BallDetectionConfig cfg = new BallDetectionConfig();
        cfg.width = 640;
        cfg.height = 480;
        cfg.ballDiameterCm = 7.1;
        cfg.floorTop = 0.25;
        cfg.radiusSmoothing = 0.70;
        for (HsvRange range : cfg.colors) {
            range.enabled = range.color == BallColor.YELLOW;
            if (range.enabled) {
                range.findByOutline = false;
                range.sMin = 110;
                range.vMin = 55;
            }
        }
        cfg.closeKernelPx = 7;
        cfg.minRadiusPx = 8;
        cfg.minBlobAreaPx = 90;
        cfg.minFillInImage = 0.60;
        cfg.gateMinPx = 92;
        cfg.pixelAccelSigma = 2700;
        cfg.confirmWindow = 4;
        cfg.inlierTolPx = 1.8;
        cfg.maxResidualPx = 1.2;
        cfg.maxResidualFrac = 0.042;
        cfg.maxRipplePx = 0.65;
        return cfg;
    }

    public String webcamName = "Webcam 1";
    public int width = 320;
    public int height = 240;

    public boolean liveView = false;

    public int exposureMs = 8;
    public int gain = 200;
    public int whiteBalanceKelvin = 4600;

    public double fx = 822.317;
    public double fy = 822.317;
    public double cx = 319.495;
    public double cy = 242.502;
    public boolean useSdkCalibration = true;

    public boolean cameraMountConfigured = false;
    public double cameraHeightCm = 20.0;
    public double cameraPitchDownDeg = 15.0;
    public double cameraPitchSigmaDeg = 1.5;


    public int searchDownscale = 1;
    public int openKernelPx = 3;
    public int closeKernelPx = 5;
    public double minBlobAreaPx = 30;


    public double minRadiusPx = 4.0;
    public double maxRadiusPx = 320;
    public int maxContourPoints = 160;
    public double inlierTolPx = 1.2;
    public double inlierTolFrac = 0.06;
    public double inlierTolMaxPx = 4.0;
    public double maxResidualPx = 0.8;
    public double maxResidualFrac = 0.03;
    public double maxRipplePx = 0.4;
    public double maxRippleFrac = 0.02;
    public double minArcDeg = 80;
    public double minArcCoverage = 0.55;
    public double strongArcCoverage = 0.60;
    public double minVisibleFraction = 0.25;
    public double minFillInImage = 0.50;
    public double smallRadiusPx = 8;
    public double smallMinCoverage = 0.8;
    public double smallMinVisibleFraction = 0.8;
    public double partialVisibleThreshold = 0.85;
    public double partialArcCoverage = 0.70;
    public double minCircularity = 0.35;
    public double minSolidity = 0.50;
    public int maxBallsPerBlob = 8;
    public double duplicateCenterFrac = 0.5;
    public double radiusBiasPx = 0.5;
    public double edgeRefineMaxRadiusPx = 80;
    public int edgeRefineHalfWidthPx = 4;
    public double edgeRefineMinContrast = 30;


    public double outlineEdgeLow = 30;
    public double outlineEdgeHigh = 60;
    public boolean outlineFullResSearch = false;
    public int outlineThreads = 3;
    public int outlineFullSearchEvery = 2;
    public double outlineMinTraceCoverage = 0.50;
    public double outlineMinBrightInside = 0.80;
    public double outlineMinFill = 0.97;
    public double outlineWholeCoverage = 0.80;
    public double outlineCutCoverage = 0.88;
    public double outlineMinVisibleFraction = 0.35;
    public double outlineSmallCutVisible = 0.50;
    public double outlineSmallCoverage = 0.95;
    public double outlineMidCoverage = 0.92;
    public double outlineHiddenCoverage = 0.95;
    public double outlineSmoothPx = 0.5;
    public double outlineSmoothFrac = 0.02;
    public double outlineBelowHalfSmooth = 0.5;
    public double outlineStrictBrightInside = 0.90;
    public double outlineRadiusBiasPx = 0.25;
    public int outlineHoleCount = 2;
    public double outlineHoleCoverage = 0.65;
    public double outlineHoleRipple = 1.5;
    public double outlineCornerConcentration = 0.5;


    public boolean sizeCheckEnabled = true;
    public double sizeSigmaLog = 0.25;
    public double sizeHardRejectRatio = 3.0;
    public double maxBallHeightCm = 40;
    public double aboveHorizonSizeScore = 0.3;
    public double rangeFusionMaxRatio = 1.3;


    public double weightColor = 0.25;
    public double weightResidual = 0.20;
    public double weightShape = 0.30;
    public double weightSize = 0.25;
    public double minConfidence = 0.35;


    public double gateMinPx = 25;
    public double gateRadiusFactor = 1.5;
    public int confirmHits = 2;
    public int confirmWindow = 3;
    public int maxPredictedFrames = 5;
    public double pixelAccelSigma = 1500;
    public double groundAccelSigma = 300;
    public double pixelMeasSigma = 2.0;
    public double groundMeasSigmaMinCm = 1.5;
    public double groundMeasSigmaFrac = 0.05;
    public double radiusSmoothing = 0.5;
    public int maxTracks = 32;
    public double targetMinConfidence = 0.5;


    public int tunerPatchHalfPx = 10;
}

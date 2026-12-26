package org.firstinspires.ftc.teamcode.scoring;

/** Only measured, non-overlapping ranges for the current physical setup. */
public final class ShotTable {
    private ShotTable() {}

    public static final class Row {
        public final String trial;
        public final double nearCm, farCm, leftRpm, rightRpm;

        public Row(String trial, double nearCm, double farCm, double leftRpm, double rightRpm) {
            this.trial = trial;
            this.nearCm = nearCm;
            this.farCm = farCm;
            this.leftRpm = leftRpm;
            this.rightRpm = rightRpm;
        }

        private boolean valid() {
            return trial != null && !trial.trim().isEmpty()
                    && nearCm > 0 && nearCm <= farCm && Double.isFinite(farCm)
                    && leftRpm > 0 && rightRpm > 0
                    && Double.isFinite(leftRpm) && Double.isFinite(rightRpm);
        }
    }

    /** Exact match to ONE tested interval. No extrapolation or interpolation. */
    public static Row choose(Row[] tested, double cm) {
        if (tested == null || !Double.isFinite(cm)) return null;
        Row found = null;
        double previousEnd = 0;
        for (Row row : tested) {
            if (row == null || !row.valid() || row.nearCm <= previousEnd) return null;
            previousEnd = row.farCm;
            if (row.nearCm <= cm && cm <= row.farCm) found = row;
        }
        return found;
    }
}

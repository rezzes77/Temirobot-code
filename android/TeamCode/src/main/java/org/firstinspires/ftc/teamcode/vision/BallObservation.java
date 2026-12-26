package org.firstinspires.ftc.teamcode.vision;

/** Image-space candidate. A coloured hazard does not need to be a full circle. */
public final class BallObservation {
    public enum Kind {
        POLLEN(7.1), RED_NECTAR(9.1), BLUE_NECTAR(9.1), UNCERTAIN(Double.NaN);
        public final double diameterCm;
        Kind(double diameterCm) { this.diameterCm = diameterCm; }
    }

    public final Kind kind;
    public final double x, y, radius, quality;
    public final boolean clipped;

    public BallObservation(Kind kind, double x, double y, double radius, double quality, boolean clipped) {
        this.kind = kind;
        this.x = x;
        this.y = y;
        this.radius = radius;
        this.quality = quality;
        this.clipped = clipped;
    }

    public static BallObservation hazard(Kind kind) {
        return new BallObservation(kind, 0, 0, 0, 0, true);
    }

    boolean valid(CameraConfig c) {
        return kind == Kind.POLLEN && CameraConfig.between(quality, .6, 1)
                && CameraConfig.between(radius, c.width / 80.0, c.width / 4.0)
                && CameraConfig.between(x, 0, c.width - 1)
                && CameraConfig.between(y, c.height * c.floorTop, c.height - 1);
    }

    // Intersect the view ray with the plane through the ball centre. Verify against apparent size.
    RobotPoint ground(CameraConfig c) {
        if (clipped || x - radius <= 1 || y - radius <= c.height * c.floorTop + 1 || x + radius >= c.width - 1
                || y + radius >= c.height - 1 || !valid(c) || !c.pollenOk()) return null;
        double pitch = Math.toRadians(c.pitchDownDeg);
        double u = (x - c.cx) / c.fx;
        double v = (y - c.cy) / c.fy;
        double down = Math.sin(pitch) + v * Math.cos(pitch);
        if (!(down > .01)) return null;
        double radiusCm = kind.diameterCm * .5;
        double depth = (c.heightCm - radiusCm) / down;
        double sizeDepth = .5 * (c.fx + c.fy) * radiusCm / radius;
        if (!CameraConfig.between(depth / sizeDepth, .8, 1.25)) return null;
        RobotPoint target = new RobotPoint(c, u * depth, depth, -v * depth);
        return target.valid(c) ? target : null;
    }
}

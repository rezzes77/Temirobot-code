package org.firstinspires.ftc.teamcode.vision;

/** Transform a vector from camera right/forward/up to robot forward/left, in cm.
 * No assumption that the robot center equals the center of the feeder. */
final class RobotPoint {
    final double forward, left, bearing, range;

    RobotPoint(CameraConfig c, double rightCm, double forwardCm, double upCm) {
        double pitch = Math.toRadians(c.pitchDownDeg);
        double horizontal = forwardCm * Math.cos(pitch) + upCm * Math.sin(pitch);
        double yaw = Math.toRadians(c.yawDeg);
        forward = c.cameraForwardCm + horizontal * Math.cos(yaw) + rightCm * Math.sin(yaw);
        left = c.cameraLeftCm + horizontal * Math.sin(yaw) - rightCm * Math.cos(yaw);
        bearing = Math.toDegrees(Math.atan2(left, forward));
        range = Math.hypot(forward, left);
    }

    boolean valid(CameraConfig c) {
        return forward > 0 && range >= 4 && range <= c.maxRangeCm;
    }
}

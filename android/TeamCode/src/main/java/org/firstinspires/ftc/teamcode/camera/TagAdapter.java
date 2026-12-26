package org.firstinspires.ftc.teamcode.camera;

import java.util.ArrayList;
import java.util.List;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;
import org.firstinspires.ftc.teamcode.vision.TagPose;
import org.firstinspires.ftc.vision.apriltag.AprilTagClusterDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagPoseFtc;
import org.firstinspires.ftc.vision.apriltag.AprilTagSingleDetection;

/** FTC 12.0.0. Processor setOutputUnits explicitly requests DEGREES. */
public final class TagAdapter {
    private TagAdapter() {}

    // Canonical ID = the first member of the group, not necessarily a visible tag.
    public static int clusterId(String name) {
        if ("RED SCORING".equals(name)) return 30;
        if ("RED AUDIENCE".equals(name)) return 34;
        if ("BLUE AUDIENCE".equals(name)) return 38;
        if ("BLUE SCORING".equals(name)) return 42;
        return -1;
    }

    public static List<TagPose> read(List<AprilTagDetection> all, long captureNs, CameraConfig c,
                                     boolean lab) {
        List<TagPose> out = new ArrayList<>(4);
        if (all == null || captureNs <= 0) return out;
        for (AprilTagDetection d : all) {
            if (d == null) continue;
            if (captureNs != d.frameAcquisitionNanoTime) {
                out.clear();
                return out;
            }
            int id, percent;
            if (d instanceof AprilTagClusterDetection && !lab) {
                AprilTagClusterDetection cluster = (AprilTagClusterDetection) d;
                if (cluster.metadata == null) continue;
                id = clusterId(cluster.metadata.name);
                if (id < 0) continue;
                percent = cluster.percentClusterFound;
            } else if (d instanceof AprilTagSingleDetection && lab && c.labOk()) {
                AprilTagSingleDetection single = (AprilTagSingleDetection) d;
                if (single.metadata == null || single.metadata.distanceUnit == null
                        || single.id != c.labTagId || single.metadata.id != single.id
                        || single.hamming != 0 || !Float.isFinite(single.decisionMargin)
                        || single.decisionMargin <= 0) continue;
                double size = DistanceUnit.CM.fromUnit(single.metadata.distanceUnit, single.metadata.tagsize);
                if (!(Math.abs(size - c.labTagSideCm) < 1e-4)) continue;
                id = single.id;
                percent = 100;
            } else continue;
            AprilTagPoseFtc p = d.ftcPose;
            if (p == null || d.distanceUnit == null) {
                // Preserve an unusable known cluster as a veto, not as an invisible competitor.
                if (!lab) out.add(new TagPose(true, id, 0, 0, 0, 0, 0, 0, 0));
                continue;
            }
            double cm = DistanceUnit.CM.fromUnit(d.distanceUnit, 1);
            if (lab && !(p.y > 0 && Math.abs(p.x) <= 600 / cm && p.y * cm <= 600)) continue;
            out.add(new TagPose(!lab, id, percent, p.x * cm, p.y * cm, p.z * cm,
                    p.roll, p.yaw, p.pitch));
        }
        return out;
    }
}

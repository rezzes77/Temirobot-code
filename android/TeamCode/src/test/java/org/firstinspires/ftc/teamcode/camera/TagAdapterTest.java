package org.firstinspires.ftc.teamcode.camera;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.teamcode.vision.CameraConfig;
import org.firstinspires.ftc.teamcode.vision.CellSelector;
import org.firstinspires.ftc.teamcode.vision.TagPose;
import org.firstinspires.ftc.teamcode.vision.VisionSample;
import org.firstinspires.ftc.vision.apriltag.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TagAdapterTest {
    private final CameraConfig config = new CameraConfig();
    private final AprilTagLibrary library = AprilTagGameDatabase.getBioBuzzTagLibrary();

    public TagAdapterTest() {
        config.calibrated = true;
        config.fx = config.fy = 500;
        config.cx = 320;
        config.cy = 240;
        config.cameraLeftCm = config.cameraForwardCm = config.yawDeg = config.pitchDownDeg = config.rollDeg = 0;
        config.maxRangeCm = 300;
        config.labTagId = 12;
        config.labTagSideCm = 5;
    }

    @Test public void actualSeasonLibrary() {
        assertEquals(4, library.getAllClusters().length);
        assertEquals(0, library.getAllTags().length);
        for (int start : new int[]{30, 34, 38, 42}) {
            for (int i = 0; i < 4; ++i) {
                AprilTagClusterMetadata meta = library.lookupCluster(start + i);
                assertEquals(start, TagAdapter.clusterId(meta.name));
            }
        }
        assertEquals(-1, TagAdapter.clusterId("RED CUSTOM"));
    }

    private AprilTagPoseFtc pose(double roll) {
        return new AprilTagPoseFtc(1, 40, 7, 2, 3, roll, 40.01, -1.43, 9.9);
    }

    private AprilTagDetection cluster(int id, int percent, double roll, long time) {
        return new AprilTagClusterDetection(percent, library.lookupCluster(id),
                DistanceUnit.INCH, pose(roll), null, null, time);
    }

    @Test public void oneAndMultipleTagsPerCluster() {
        CellSelector cells = new CellSelector(config, "RED");
        VisionSample result = null;
        for (int i = 1; i <= 3; i++) {
            long ms = i * 50L;
            long ns = ms * 1_000_000L;
            List<TagPose> frame = TagAdapter.read(Arrays.asList(
                    cluster(42, 100, 0, ns), cluster(32, 75, 159.3, ns),
                    cluster(35, 25 * i, -19.7, ns)), ns, config, false);
            assertEquals(3, frame.size());
            assertEquals(101.6, frame.get(2).forwardCm, .001);
            assertEquals(25 * i, frame.get(2).percent);
            result = cells.observe(ms, 1, i, ms, 0, frame);
        }
        assertTrue(result.cellStable);
        assertEquals(34, result.cellId);
        assertEquals(-1.432, result.bearingDeg, .001);
    }

    private AprilTagDetection single(int id, AprilTagMetadata metadata) {
        return new AprilTagSingleDetection(id, 0, 60, null, null, metadata,
                pose(0), null, null, 100, DistanceUnit.MM);
    }

    @Test public void labNeverPromotedToCell() {
        AprilTagMetadata metadata = new AprilTagMetadata(12, "lab", 50, DistanceUnit.MM);
        List<AprilTagDetection> in = Arrays.asList(single(12, metadata),
                single(7, null), single(13, metadata));
        assertTrue(TagAdapter.read(in, 100, config, false).isEmpty());
        List<TagPose> lab = TagAdapter.read(in, 100, config, true);
        assertEquals(1, lab.size());
        assertFalse(lab.get(0).cluster);
        assertEquals(4, lab.get(0).forwardCm, .001);
        config.labTagSideCm = 8;
        assertTrue(TagAdapter.read(in, 100, config, true).isEmpty());
    }

    @Test public void emptyUnknownMissingPoseOrMixedTimestamp() {
        AprilTagDetection unknown = new AprilTagDetection(pose(0), null, null, 100, DistanceUnit.CM) {};
        assertTrue(TagAdapter.read(null, 100, config, false).isEmpty());
        assertTrue(TagAdapter.read(Collections.singletonList(unknown), 100, config, false).isEmpty());
        assertTrue(TagAdapter.read(Arrays.asList(cluster(30, 100, 0, 100), cluster(34, 25, 0, 99)),
                                   100, config, false).isEmpty());
        AprilTagDetection bad = new AprilTagClusterDetection(100, library.lookupCluster(30),
                DistanceUnit.CM, null, null, null, 100);
        List<TagPose> frame = TagAdapter.read(Collections.singletonList(bad), 100, config, false);
        assertEquals(0, frame.get(0).percent);
    }
}

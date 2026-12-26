package org.firstinspires.ftc.teamcode.config;

import org.firstinspires.ftc.teamcode.vision.CameraGeometry;

/** A proposed slot is an expectation only. The code never installs a pipeline. */
public final class LimelightConfig {
    public enum Mode { COLORS, APRILTAG }
    private static final LimelightConfig DEFAULTS =
            new LimelightConfig("limelight",1,2,30,180,CameraGeometry.LL3A_REFERENCE,null);
    public final String name;
    public final int colorsSlot,tagsSlot,pollHz,maxAgeMs;
    public final CameraGeometry.Lens lens;
    public final CameraGeometry.Mount mount;

    public LimelightConfig(String name,int colorsSlot,int tagsSlot,int pollHz,int maxAgeMs,
                           CameraGeometry.Lens lens,CameraGeometry.Mount mount) {
        if (name==null || !name.matches("[A-Za-z0-9 _-]{1,48}") || name.trim().isEmpty()
            || colorsSlot<1 || colorsSlot>8 || tagsSlot<1 || tagsSlot>8 || colorsSlot==tagsSlot
            || pollHz<5 || pollHz>50 || maxAgeMs<50 || maxAgeMs>400 || maxAgeMs*pollHz<1500)
            throw new IllegalArgumentException("Limelight config");
        this.name=name; this.colorsSlot=colorsSlot; this.tagsSlot=tagsSlot;
        this.pollHz=pollHz; this.maxAgeMs=maxAgeMs; this.lens=lens; this.mount=mount;
    }
    public int slot(Mode mode) {
        if (mode==null) throw new IllegalArgumentException("camera mode");
        return mode==Mode.COLORS ? colorsSlot : tagsSlot;
    }
    public static LimelightConfig standard() {
        return DEFAULTS;
    }
}

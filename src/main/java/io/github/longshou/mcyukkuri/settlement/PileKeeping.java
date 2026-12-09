package io.github.longshou.mcyukkuri.settlement;

/** Who still holds a standalone food pile once its builder is gone. */
public final class PileKeeping {
    /** A living mate or dependent this close to the heap carries the keeping on; a pile with nobody near is free again. */
    public static final double INHERIT_RADIUS = 16;

    private PileKeeping() {}

    /** {@code heirDistanceSq}: squared distance to the nearest living heir in the loaded level (infinite when there is none). */
    public static boolean held(boolean keeperAlive, double heirDistanceSq) {
        return keeperAlive || heirDistanceSq <= INHERIT_RADIUS * INHERIT_RADIUS;
    }
}

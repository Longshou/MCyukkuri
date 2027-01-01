package io.github.longshou.mcyukkuri.status;

/**
 * Pure progress tracker for fleeing rising/flowing water: ends a flight once it stops gaining horizontal distance
 * or elevation for {@link #STALL_LIMIT} ticks, so a cornered body or one near a static flowing stream does not starve in place.
 */
final class FloodProgress {
    static final int STALL_LIMIT = 80;
    private static final double GAIN_DIST_SQ_DELTA = 0.16;
    private static final double GAIN_Y_DELTA = 0.5;

    private double bestDistSq = -1;
    private double bestY = Double.NEGATIVE_INFINITY;
    private int stallTicks;

    void reset(double distSq, double y) {
        bestDistSq = distSq;
        bestY = y;
        stallTicks = 0;
    }

    boolean step(double distSq, double y) {
        if (bestDistSq < 0) {
            reset(distSq, y);
            return true;
        }
        if (distSq > bestDistSq + GAIN_DIST_SQ_DELTA || y > bestY + GAIN_Y_DELTA) {
            bestDistSq = Math.max(bestDistSq, distSq);
            bestY = Math.max(bestY, y);
            stallTicks = 0;
            return true;
        }
        stallTicks++;
        return false;
    }

    int stallTicks() { return stallTicks; }
    boolean stalled() { return stallTicks >= STALL_LIMIT; }

    /** True while a refused flood front stays suppressed: on the same cell, or within {@code maxDistSq} before {@code refusedUntil}. */
    static boolean refusalHolds(boolean sameWater, boolean sameOrigin, double distSq, long now, long refusedUntil, double maxDistSq) {
        return sameWater && (sameOrigin || now < refusedUntil && distSq < maxDistSq);
    }
}

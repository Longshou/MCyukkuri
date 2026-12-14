package io.github.longshou.mcyukkuri.motor.geom;

/** Whether a walking nest member may pass through a sleeping nest-mate on its final approach to its own resting spot. */
public final class NestApproach {
    /** How near the walk's goal must be to the walker's assigned resting spot for the walk to be its final approach (blocks). */
    public static final double SPOT_REACH = .15;

    private NestApproach() {}

    /** A sleeping same-nest peer is soft only while the walker stands on the bed floor (with its rim ring) and heads for its own spot. */
    public static boolean passesSleepingMate(boolean sameNest, boolean sleeping, FloorShape bed, double walkerX, double walkerZ,
                                             double goalToSpot) {
        return sameNest && sleeping && bed != null && goalToSpot <= SPOT_REACH
                && bed.containsGrown(walkerX, walkerZ, OccupancyMath.RIM_RING);
    }
}

package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;

/** The ground a move leads to: within eight blocks of its middle, of the family's home on it, and of the straight way between the two. */
final class NewGround {
    private static final double REACH = 8;

    private NewGround() {}

    /** While the family has no home there yet, the home is the middle. */
    static boolean holds(double x, double z, double middleX, double middleZ, double homeX, double homeZ) {
        return FlightCourse.segmentDistance(middleX, middleZ, homeX, homeZ, x, z) <= REACH;
    }

    /** A home counts for a destination only if it lies within the smallest move distance (never the old den). */
    static boolean onDestination(double homeX, double homeZ, double siteX, double siteZ) {
        double dx = homeX - siteX, dz = homeZ - siteZ;
        return dx * dx + dz * dz < MigrationBalance.MIN_THREAT_GAP * MigrationBalance.MIN_THREAT_GAP;
    }

    /** Nobody shares a den the household is leaving or outside the new ground it just arrived at. */
    static boolean allowsSharedHome(boolean moving, boolean searchingNew,
                                    double homeX, double homeZ, double siteX, double siteZ) {
        return !(moving || searchingNew) || onDestination(homeX, homeZ, siteX, siteZ);
    }
}

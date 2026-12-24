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
}

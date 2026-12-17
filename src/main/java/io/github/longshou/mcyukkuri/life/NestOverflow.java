package io.github.longshou.mcyukkuri.life;

/**
 * Pure placement rules for ordinary large-family nest overflow: when a shared 2x2 nest already holds family members
 * and has no supported floor space left tonight ({@link CareBlockEntity.Claim#NO_SPACE_TONIGHT}), an eligible member
 * keeps residency at the family address and rests on dry ground beside the nest rim instead of wandering homeless.
 */
public final class NestOverflow {
    /** Max horizontal distance from a 2x2 nest's centre for an overflow stand or at-nest check. */
    public static final double BESIDE_REACH = 3.0;
    private static final double LARGE_HALF = 1.0;
    private static final double RIM_MARGIN = .01;
    private static final double UNCOVERED_PENALTY = 1000.0;

    private NestOverflow() {}

    /**
     * Only a shared large nest that already has residents admits an eligible family member's residency without a
     * floor slot tonight. Single beds and empty nests still reject bodies that cannot fit on them at all.
     */
    public static boolean allowsOverflowResidency(boolean largeNest, int existingResidents) {
        return largeNest && existingResidents > 0;
    }

    /**
     * Whether a horizontal spot is strictly outside the 2x2 nest's footprint (with body half-width clearance) and
     * close enough to count as resting beside the family nest.
     */
    public static boolean isOverflowSpot(double spotX, double spotZ, double centreX, double centreZ,
            double bodyWidth, boolean outsideNest) {
        if (!outsideNest || bodyWidth <= 0) return false;
        double dx = spotX - centreX, dz = spotZ - centreZ;
        if (dx * dx + dz * dz > BESIDE_REACH * BESIDE_REACH) return false;
        double clear = LARGE_HALF + bodyWidth * .5 + RIM_MARGIN;
        return Math.abs(dx) >= clear || Math.abs(dz) >= clear;
    }

    /**
     * Lower score wins: covered ground under a roof or shed always outranks open sky, then hugging the nest
     * (preferring the entrance side), with walking distance from the body as a light tie-breaker.
     */
    public static double spotCost(boolean covered, double spotX, double spotZ, double entranceX, double entranceZ,
            double centreX, double centreZ, double actorX, double actorZ) {
        double centreDistSq = distSq(spotX, spotZ, centreX, centreZ);
        double entranceDistSq = distSq(spotX, spotZ, entranceX, entranceZ);
        double actorDistSq = distSq(spotX, spotZ, actorX, actorZ);
        return (covered ? 0.0 : UNCOVERED_PENALTY) + centreDistSq + .5 * entranceDistSq + .1 * actorDistSq;
    }

    private static double distSq(double ax, double az, double bx, double bz) {
        double dx = ax - bx, dz = az - bz;
        return dx * dx + dz * dz;
    }
}

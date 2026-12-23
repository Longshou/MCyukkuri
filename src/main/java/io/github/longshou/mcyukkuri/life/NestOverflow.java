package io.github.longshou.mcyukkuri.life;

/**
 * Pure placement rules for ordinary large-family nest overflow: when a shared 2x2 nest already holds family members
 * and has no supported floor space left tonight ({@link CareBlockEntity.Claim#NO_SPACE_TONIGHT}), an eligible member
 * keeps residency at the family address and rests on dry ground beside the nest rim instead of wandering homeless.
 */
public final class NestOverflow {
    /** Distance from a 2x2 nest's centre used by both overflow stands and the family's at-nest check. */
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
     * Offsets from the nest centre must clear the footprint horizontally and stay within the family's
     * at-nest distance even on uneven ground.
     */
    public static boolean isOverflowSpot(double dx, double dy, double dz, double bodyWidth, boolean outsideNest) {
        if (!outsideNest || bodyWidth <= 0) return false;
        if (dx * dx + dy * dy + dz * dz >= BESIDE_REACH * BESIDE_REACH) return false;
        double clear = LARGE_HALF + bodyWidth * .5 + RIM_MARGIN;
        return Math.abs(dx) >= clear || Math.abs(dz) >= clear;
    }

    /**
     * Whether a body lying {@code lateral} along the entrance edge and {@code depth} before the nest's centre leaves the way in free: the
     * ground before the low lip, as wide as the opening and as deep as the {@code next} body that has to stand there to step over it.
     */
    public static boolean leavesWayIn(double lateral, double depth, double opening, double outer, double next, double bodyWidth) {
        double half = bodyWidth * .5;
        return depth <= 0 || Math.abs(lateral) >= opening + half || depth >= outer + next + half;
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

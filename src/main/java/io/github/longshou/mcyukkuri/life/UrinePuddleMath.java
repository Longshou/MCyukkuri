package io.github.longshou.mcyukkuri.life;

/** Pure lifetime, rain wash-away, fade, witness, and stepping geometry for ground urine puddles. Zero Minecraft imports. */
public final class UrinePuddleMath {
    /** Total dry lifetime: 60 seconds (1200 ticks), fading cleanly to 0 across the second half. */
    public static final float LIFETIME = 1200f;
    public static final float FADE_SPAN = 600f;
    /** Drain rate per tick: dry 1x (60 s), rain 12x (~5 s), storm 18x (~3.3 s). */
    public static final float DRY_DRAIN = 1f, RAIN_DRAIN = 12f, STORM_DRAIN = 18f;
    /** Minimum horizontal movement (blocks squared) required for a body to count as stepping into a puddle. */
    public static final double MIN_STEP_MOVE_SQ = 0.02 * 0.02;

    private UrinePuddleMath() {}

    public static float drainRate(boolean rain, boolean storm) {
        return storm ? STORM_DRAIN : rain ? RAIN_DRAIN : DRY_DRAIN;
    }

    public static float nextLife(float lifeLeft, int dtTicks, boolean rain, boolean storm) {
        return Math.max(0f, lifeLeft - dtTicks * drainRate(rain, storm));
    }

    public static int alpha(float lifeLeft) {
        return Math.round(255f * Math.clamp(lifeLeft / FADE_SPAN, 0f, 1f));
    }

    public static boolean insideFootprint(double px, double pz, double radius, double ex, double ez, double entityRadius) {
        double dx = ex - px, dz = ez - pz;
        double reach = radius + entityRadius;
        return dx * dx + dz * dz <= reach * reach;
    }

    /** True only when a non-contributor moves from outside the puddle footprint into it. */
    public static boolean steppedInto(double px, double pz, double radius,
                                      double prevX, double prevZ, double ex, double ez, double entityRadius,
                                      boolean isContributor, boolean alreadyStepped) {
        if (isContributor || alreadyStepped) return false;
        double mdx = ex - prevX, mdz = ez - prevZ;
        if (mdx * mdx + mdz * mdz < MIN_STEP_MOVE_SQ) return false;
        return !insideFootprint(px, pz, radius, prevX, prevZ, entityRadius)
                && insideFootprint(px, pz, radius, ex, ez, entityRadius);
    }

    /** Awake, free, sane, non-fleeing, non-hiding bodies may notice and react to a leak or puddle. */
    public static boolean canBeWitness(boolean alive, boolean dying, boolean sleeping, boolean passenger,
                                       boolean broken, boolean fleeing, boolean hiding) {
        return alive && !dying && !sleeping && !passenger && !broken && !fleeing && !hiding;
    }
}

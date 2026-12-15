package io.github.longshou.mcyukkuri.perception;

/** What a body can see, as pure intervals shifted by its stats and state; the geometry (rays, glass) lives in {@link Senses}. */
public final class Sight {
    public enum Line { HIDDEN, CLEAR, GLASS }

    /** Anything this close is seen whatever the facing. */
    public static final double NEAR = 2.5;
    /** Tolerance at the cone edge: a thing exactly side on to a ninety-degree half angle is inside. */
    private static final double EDGE = 1e-9;
    /** Sight range in blocks: the least intelligent see about ten, the keenest sixteen; a felt need stretches it for the thing it wants. */
    private static final double RANGE_LOW = 10, RANGE_HIGH = 16, SALIENT = 1.25;
    /** Half angle of the view cone in degrees: a timid body scans wide, a bold one is narrower; panic narrows it to this share. */
    private static final double CONE_TIMID = 110, CONE_BOLD = 70, PANIC_CONE = .6;
    /** No vigilant range may exceed this (blocks): today's keenest, most salient sight ({@link #range(int, boolean)} at
     *  intelligence 100, salient) and {@code Senses.SEARCH} (every {@code witnesses()} call reaches this far). */
    public static final double MAX_VIGILANT_RANGE = 20;

    private Sight() {}

    public static double ramp(double value, double low, double high) {
        return Math.clamp((value - low) / (high - low), 0, 1);
    }

    public static double range(int intelligence, boolean salient) {
        return (RANGE_LOW + (RANGE_HIGH - RANGE_LOW) * ramp(intelligence, 20, 80)) * (salient ? SALIENT : 1);
    }

    /** As {@link #range(int, boolean)}, lengthened while {@code vigilant} (just looked around, project design 张望=警戒; callers pass
     *  {@link #watching} so only what lies ahead gets it): a
     *  personality-shifted multiplier (1.15..1.30), capped at {@link #MAX_VIGILANT_RANGE} so vigilance never outreaches
     *  today's widest sight. Exactly {@link #range(int, boolean)} when not vigilant. */
    public static double range(int intelligence, boolean salient, int boldness, boolean vigilant) {
        double base = range(intelligence, salient);
        if (!vigilant) return base;
        return Math.min(base * VigilanceMath.rangeMult(boldness, intelligence), MAX_VIGILANT_RANGE);
    }

    /** Cosine of the cone half angle; the cone is wider than a half plane for a timid body (negative cosine). */
    public static double coneCos(int boldness, boolean panicking) {
        double half = CONE_TIMID - (CONE_TIMID - CONE_BOLD) * ramp(boldness, 20, 80);
        return Math.cos(Math.toRadians(half * (panicking ? PANIC_CONE : 1)));
    }

    /** Cosine of the half angle of the forward watch triangle (project design, user 2026-12-07: watching lengthens sight
     *  ahead, it is not an all-round sense): 40 degrees for a bold body to 60 for a timid one, always inside the ordinary
     *  cone, so the lengthened range never reaches a side or the back the cone itself does not. */
    public static double watchCos(int boldness) {
        return Math.cos(Math.toRadians(40 + 20 * (1 - ramp(boldness, 20, 80))));
    }

    /** Whether the vigilance range bonus applies to a thing this far off the head's axis: vigilant and inside the watch triangle. */
    public static boolean watching(boolean vigilant, int boldness, double facingDot) {
        return vigilant && facingDot >= watchCos(boldness) - EDGE;
    }

    /** How far a person (a player or a human NPC) sees a yukkuri, and the cosine of its half angle: sixty degrees about the head. */
    public static final double HUMAN_RANGE = 16, HUMAN_FACING = .5;

    /** A person's sight: awake, within {@link #HUMAN_RANGE} and ahead of the head. */
    public static boolean humanInView(boolean awake, double distanceSq, double facingDot) {
        return awake && distanceSq <= HUMAN_RANGE * HUMAN_RANGE && facingDot > HUMAN_FACING;
    }

    /** Awake, within range and inside the view cone, or very near. The one sight rule: events and still things alike. */
    public static boolean inView(boolean awake, double distanceSq, double facingDot, double range, double coneCos) {
        return awake && distanceSq <= range * range && (distanceSq <= NEAR * NEAR || facingDot >= coneCos - EDGE);
    }
}

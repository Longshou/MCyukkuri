package io.github.longshou.mcyukkuri.life;

/** Pure lifetime, rain wash-away, fade, and stepping geometry for ground urine puddles. Zero Minecraft imports. */
public final class UrinePuddleMath {
    /** Total dry lifetime: 60 seconds (1200 ticks), fading cleanly to 0 across the second half. */
    public static final float LIFETIME = 1200f;
    public static final float FADE_SPAN = 600f;
    /** Drain rate per tick: dry 1x (60 s), rain 12x (~5 s), storm 18x (~3.3 s). */
    public static final float DRY_DRAIN = 1f, RAIN_DRAIN = 12f, STORM_DRAIN = 18f;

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
}

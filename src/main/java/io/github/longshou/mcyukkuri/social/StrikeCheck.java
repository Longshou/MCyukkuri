package io.github.longshou.mcyukkuri.social;

/**
 * Pure per-beat targeting checks shared by close-range blows, rams and puffs (no Minecraft imports).
 * Every beat starts only when a perceived target is in reach in front of the body, and re-checks the target at impact.
 */
public final class StrikeCheck {
    /** Horizontal distance (blocks) below which two overlapping bodies always count as in front of each other. */
    private static final double OVERLAP_DIST_SQ = 0.15 * 0.15;
    /** Minimum cocky score that turns a bold parting look into a short snort (hmph + flick) rather than a pursed glare. */
    private static final double SNORT_COCKY = 0.35;

    /** Stage of a non-looping strike wind-up timed to the clip's authored impact marker. */
    public enum Windup { WINDING, IMPACT, ABORTED }

    /** Parting expression once the target has yielded or left (no directed puff at an absent target: rule M1). */
    public enum Parting { SNORT, PURSED, TEARY }

    private StrikeCheck() {}

    /**
     * Whether a horizontal offset {@code (dx, dz)} from the attacker lies in the front hemisphere of {@code yawDeg}
     * (Minecraft yaw: 0 faces +Z, 90 faces -X, matching {@code SurfaceApproach.yaw}).
     */
    public static boolean inFront(double dx, double dz, float yawDeg) {
        double distSq = dx * dx + dz * dz;
        if (distSq <= OVERLAP_DIST_SQ) return true;
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        return dx * fx + dz * fz > 0.0;
    }

    /** Advance one tick of a wind-up aiming to connect at {@code impactAt}. */
    public static Windup windupStage(long now, long impactAt, boolean targetValid) {
        if (!targetValid) return Windup.ABORTED;
        return now >= impactAt ? Windup.IMPACT : Windup.WINDING;
    }

    /** Whether a wound-up blow actually connects on its impact frame (never hits an absent, unseen or rear target). */
    public static boolean landsAtImpact(boolean inReach, boolean inFront, boolean seen) {
        return inReach && inFront && seen;
    }

    /** Parting beat by temper once the intruder is driven out (never emits a directed puff at empty air). */
    public static Parting partingStyle(boolean bold, boolean harsh, double cocky) {
        if (!bold) return Parting.TEARY;
        return harsh || cocky >= SNORT_COCKY ? Parting.SNORT : Parting.PURSED;
    }
}

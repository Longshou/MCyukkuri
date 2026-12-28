package io.github.longshou.mcyukkuri.social;

/**
 * Pure per-beat targeting checks shared by close-range blows, rams and puffs (no Minecraft imports).
 * Every beat needs a perceived target in reach in front of the body; a miss may happen once, never again and again.
 */
public final class StrikeCheck {
    /** Horizontal distance (blocks) below which two overlapping bodies always count as in front of each other. */
    private static final double OVERLAP_DIST_SQ = 0.15 * 0.15;
    /** Minimum cocky score that turns a bold parting look into a short snort (hmph + flick) rather than a pursed glare. */
    private static final double SNORT_COCKY = 0.35;

    /** Decision right before one strike or lunge beat. */
    public enum Blow { SWING, RECLOSE, GIVE_UP }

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

    /**
     * Gate before one beat: {@link Blow#SWING} only when the target is seen, in reach and in front;
     * otherwise {@link Blow#RECLOSE} until one miss has occurred, then {@link Blow#GIVE_UP}.
     */
    public static Blow allowBlow(boolean inReach, boolean inFront, boolean seen, int misses) {
        if (inReach && inFront && seen) return Blow.SWING;
        return misses >= 1 ? Blow.GIVE_UP : Blow.RECLOSE;
    }

    /** One missed swing is allowed (a living body misjudges); a second miss in a row ends the attempt. */
    public static boolean shouldGiveUpAfterMiss(int consecutiveMisses) {
        return consecutiveMisses >= 2;
    }

    /** Parting beat by temper once the intruder is driven out (never emits a directed puff at empty air). */
    public static Parting partingStyle(boolean bold, boolean harsh, double cocky) {
        if (!bold) return Parting.TEARY;
        return harsh || cocky >= SNORT_COCKY ? Parting.SNORT : Parting.PURSED;
    }
}

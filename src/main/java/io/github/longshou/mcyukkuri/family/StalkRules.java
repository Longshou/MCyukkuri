package io.github.longshou.mcyukkuri.family;

/**
 * Pure rules for multiple forehead stalks, birth sizing by litter/mother load, early-fall survival, and stunted adult sizing.
 * Zero Minecraft imports so unit tests exercise every boundary directly.
 */
public final class StalkRules {
    /** At most three stalks may grow side by side on one forehead (matches {@code stem.json} {@code seats}). */
    public static final int MAX_STALKS = 3;
    /** Minimum own stalk growth fraction required to survive an early fall or the mother's death. */
    public static final float SURVIVE_PROGRESS = 0.80f;
    /** Litter/total-child thresholds where born young start stunted (crowded stalk). */
    public static final int CROWDED_STALK = 4, CROWDED_MOTHER = 5;
    private static final float BASE_ONE = 0.186f, STALK_STEP = 0.020f, OTHER_STEP = 0.009f, JITTER = 0.008f;

    /**
     * Whether a mother carrying {@code attachedStalks} (with {@code hasExclusiveBrood} true for a live or egg brood)
     * may add a new brood of the requested kind.
     */
    public static boolean canAddBrood(boolean hasExclusiveBrood, int attachedStalks, boolean wantsStem) {
        if (hasExclusiveBrood) return false;
        return attachedStalks == 0 || wantsStem && attachedStalks < MAX_STALKS;
    }

    /**
     * Birth scale of one stem child: shrinks monotonically with both the count on its own stalk and the total
     * unborn children carried by the mother (including other stalks), plus a small deterministic jitter.
     * Never exceeds {@code maxByStalkCount} so {@code fit_stem.py} clearance bounds remain intact.
     */
    public static float stemBirthScale(int stalkCount, int motherTotal, float minScale, float maxByStalkCount, double randomUnit) {
        int s = Math.max(1, stalkCount);
        int others = Math.max(0, motherTotal - s);
        float raw = BASE_ONE - STALK_STEP * (s - 1) - OTHER_STEP * others;
        float upper = Math.max(minScale, maxByStalkCount);
        float half = JITTER * 0.5f;
        float center = Math.min(raw, upper - half);
        float jitter = (float) ((Math.clamp(randomUnit, 0.0, 1.0) - 0.5) * JITTER);
        return Math.clamp(center + jitter, minScale, upper);
    }

    /** Whether a child whose own stalk is at {@code progress} survives an early fall or its mother's death. */
    public static boolean survivesEarlyFall(float progress) {
        return Float.isFinite(progress) && progress >= SURVIVE_PROGRESS;
    }

    /** Whether the birth load (on this stalk or across the mother) leaves each child stunted. */
    public static boolean isCrowdedBirth(int stalkCount, int motherTotal) {
        return stalkCount >= CROWDED_STALK || motherTotal >= CROWDED_MOTHER;
    }

    /**
     * Final adult-size multiplier (around 0.80–0.90) applied once when a still-malnourished juvenile becomes adult.
     * Deeper malnutrition pulls toward 0.80; {@code randomUnit} adds a small individual spread.
     */
    public static float stuntedAdultFactor(float malnutritionLoad, double randomUnit) {
        float severity = Math.clamp((malnutritionLoad - 20f) / 60f, 0f, 1f);
        float jitter = (float) ((Math.clamp(randomUnit, 0.0, 1.0) - 0.5) * 0.02);
        return Math.clamp(0.89f - 0.08f * severity + jitter, 0.80f, 0.90f);
    }

    private StalkRules() {}
}

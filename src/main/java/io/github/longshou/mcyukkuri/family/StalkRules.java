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

    /**
     * Whether {@code initiator} may open a courtship round against {@code peer}.
     * Normal pairs keep UUID order to avoid duplicate initiations; when exactly one side carries stalks,
     * the carrier initiates regardless of UUID order so ~half of couples are never locked out.
     */
    public static boolean mayInitiate(boolean selfCarrier, boolean peerCarrier, boolean selfLessThanPeer) {
        if (selfCarrier != peerCarrier) return selfCarrier;
        return selfLessThanPeer;
    }

    /**
     * Returns {@code 0} when only the first side carries stalks, {@code 1} when only the second carries stalks,
     * or {@code -1} when neither or both carry stalks (fall back to ordinary species selection).
     */
    public static int forcedCarrierMother(boolean firstCarriesStalks, boolean secondCarriesStalks) {
        if (firstCarriesStalks == secondCarriesStalks) return -1;
        return firstCarriesStalks ? 0 : 1;
    }

    /** Whether a mother with {@code nutrition} and {@code owedNutrition} still due to carried stalks may voluntarily add another. */
    public static boolean canAffordAnotherStalk(float nutrition, float owedNutrition) {
        return canAffordAnotherStalk(nutrition, owedNutrition, 0f);
    }

    /**
     * Whether a mother with {@code nutrition}, {@code owedNutrition} still due to carried stalks,
     * and {@code actBurn} expected from metabolism during the courtship act may begin another stalk.
     */
    public static boolean canAffordAnotherStalk(float nutrition, float owedNutrition, float actBurn) {
        return nutrition >= 65f && nutrition - Math.max(0f, owedNutrition) - Math.max(0f, actBurn) >= 40f;
    }

    /**
     * Carrier nutrition check: asked once when courtship begins via {@link #canAffordAnotherStalk(float, float, float)}.
     * Once a round starts with approval ({@code committedWithPeer}), raw nutrition lines are not re-applied mid-court;
     * only urgent need or other physical limits may end the round.
     */
    public static boolean carrierCanProceed(boolean committedWithPeer, float nutrition, float owedNutrition, float actBurn) {
        return committedWithPeer || canAffordAnotherStalk(nutrition, owedNutrition, actBurn);
    }

    /** Caps a summed stem-depletion hit once so any drawing stalk within zero-nutrition grace holds health at 1. */
    public static float clampedDepletionDamage(float rawDamage, float health, boolean anyInGrace) {
        if (!Float.isFinite(rawDamage) || rawDamage <= 0f) return 0f;
        return anyInGrace ? Math.min(rawDamage, Math.max(0f, health - 1f)) : rawDamage;
    }

    private StalkRules() {}
}

package io.github.longshou.mcyukkuri.body;

/** A five-second contact sample. Dry, clean skin needs six minutes against early patches. */
public final class MoldContagion {
    public static final int SAMPLE = 100, THRESHOLD = 72;
    public static final double TOUCH = .25;
    private static final int[] SHEDDING = {0, 1, 2, 3, 3};
    /** Clean skin dries at 3.0/s and shakes off half its wetness; filthy matted skin traps dampness so wild mold occurs rarely. */
    private static final float CLEAN_DRY = 3.0f, DIRTY_DRY = 0.18f, CLEAN_HYGIENE = 70.0f;
    private static final float CLEAN_SHAKE_KEEP = 0.50f, DIRTY_SHAKE_KEEP = 0.85f;

    private MoldContagion() {}

    public static int gain(int sourceTier, int hygiene) {
        return SHEDDING[sourceTier] * (hygiene < 40 ? 3 : hygiene < 70 ? 2 : 1);
    }

    public static int next(int exposure, int gain) {
        return gain > 0 ? exposure + gain : Math.max(0, exposure - 1);
    }

    /** Wetness lost per dry second (20 ticks): clean skin (>=70) keeps 3.0/s, dirty skin slows smoothly down to 0.18/s. */
    public static float dryRate(float hygiene) {
        float clean = Math.clamp(hygiene / CLEAN_HYGIENE, 0f, 1f);
        return DIRTY_DRY + (CLEAN_DRY - DIRTY_DRY) * clean;
    }

    /** Fraction of wetness retained after shaking off water: clean skin keeps half (0.50), filthy skin retains up to 0.85. */
    public static float shakeKeep(float hygiene) {
        float clean = Math.clamp(hygiene / CLEAN_HYGIENE, 0f, 1f);
        return DIRTY_SHAKE_KEEP - (DIRTY_SHAKE_KEEP - CLEAN_SHAKE_KEEP) * clean;
    }
}

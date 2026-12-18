package io.github.longshou.mcyukkuri.pet;

/**
 * Pure bedtime readiness and post-sleep course dissipation helper (F16 chain 11).
 * Evening/tired pets sent to their nest yawn and settle into real sleep; waking rested
 * substantially eases lingering negative emotion courses. Zero Minecraft runtime dependencies.
 */
public final class PetBedtime {
    /** Evening dusk window within the 24000-tick Minecraft day (dusk through pre-dawn). */
    public static final long EVENING_START = 11500L, NIGHT_END = 23500L;
    /** Energy at or below which an evening nest order turns into bedtime sleep. */
    public static final float EVENING_ENERGY = 65f;
    /** Minimum sleep ticks before waking counts as restorative enough to ease lingering courses. */
    public static final int MIN_RESTORATIVE_TICKS = 200;
    /** Full restorative sleep reference length (matches YukkuriLife.SLEEP_TICKS). */
    public static final int FULL_SLEEP_TICKS = 620;

    private PetBedtime() {}

    /** Whether the world clock is in the evening/night bedtime window. */
    public static boolean evening(long dayTime) {
        long mod = Math.floorMod(dayTime, 24000L);
        return mod >= EVENING_START && mod < NIGHT_END;
    }

    /** Whether a non-scolded nest command should transition into bedtime yawn and sleep. */
    public static boolean ready(long dayTime, float energy, boolean drowsy) {
        return drowsy || (evening(dayTime) && energy <= EVENING_ENERGY);
    }

    /**
     * Ticks to advance a lingering negative emotion course upon waking rested.
     * Clears ~55-85% of the remaining course after a full sleep, modulated gently by recovery factor.
     */
    public static int sleepEaseAdvance(int elapsed, int length, int sleepTicks, float recovery) {
        if (sleepTicks < MIN_RESTORATIVE_TICKS || length <= 0 || elapsed >= length) return 0;
        int remaining = length - elapsed;
        double depth = Math.clamp((double) sleepTicks / FULL_SLEEP_TICKS, 0.35, 1.0);
        double rec = Math.clamp(recovery, 0.75, 1.35);
        double fraction = Math.clamp(0.70 * depth / rec, 0.25, 0.90);
        return Math.max(1, (int) Math.round(remaining * fraction));
    }
}

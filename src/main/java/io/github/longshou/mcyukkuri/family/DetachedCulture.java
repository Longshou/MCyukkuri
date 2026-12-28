package io.github.longshou.mcyukkuri.family;

/**
 * Pure hydroponics rules comparing sugar water and orange juice in a cut-stalk bottle/vase.
 * Zero Minecraft imports so unit tests exercise every boundary directly.
 */
public final class DetachedCulture {
    public static final int MAX_SUGAR = 16;
    public static final int MAX_JUICE = 4;
    /** Starting nutrition and energy of a newborn ripened predominantly in orange juice (vs defaults 60 / 80). */
    public static final float NEWBORN_JUICE_NUTRITION = 90f;
    public static final float NEWBORN_JUICE_ENERGY = 100f;
    /** Bottle liquid height bounds (prop units, matching brood_bottle.json y=0.18..3.5). */
    private static final float WATER_TOP = 0.75f;
    private static final float JUICE_BASE_TOP = 1.65f;
    private static final float JUICE_STEP_TOP = 0.40f;
    private static final float JUICE_MAX_TOP = 3.25f;

    /** Fuel ticks granted by one pinch of sugar: one tenth of a brood's full growth (legacy: 200). */
    public static int sugarFuel(int duration, boolean fastStem) {
        return fastStem ? Math.ceilDiv(Math.max(1, duration), 10) : 200;
    }

    /** Fuel ticks granted by one bottle of orange juice: one full brood's growth (10x richer than one sugar). */
    public static int juiceFuel(int duration, boolean fastStem) {
        return fastStem ? Math.max(1, duration) : 2000;
    }

    /** Elapsed-growth advance per server tick while fuelled by orange juice: 1.5x sugar water's rate (+2/+1 alternating). */
    public static int juiceStep(int elapsed, int duration, long gameTime) {
        int remaining = Math.max(0, duration - elapsed);
        if (remaining == 0) return 0;
        return Math.min(remaining, (gameTime & 1L) == 0 ? 2 : 1);
    }

    /** Whether this cut-stalk brood was nourished predominantly by orange juice. */
    public static boolean juiceNourished(int juiceTicks, int sugarTicks) {
        return juiceTicks > 0 && juiceTicks >= sugarTicks;
    }

    /** Rendered top Y (in prop units) of orange juice inside {@code brood_bottle}, always visibly fuller than water. */
    public static float juiceTopUnits(int storedBottles, boolean hasActiveFuel) {
        int shown = Math.max(hasActiveFuel ? 1 : 0, Math.clamp(storedBottles, 0, MAX_JUICE));
        if (shown == 0) return WATER_TOP;
        return Math.min(JUICE_MAX_TOP, JUICE_BASE_TOP + (shown - 1) * JUICE_STEP_TOP);
    }

    /** Culture label for logs. */
    public static String cultureName(boolean bottled, int juiceTicks, int sugarTicks) {
        if (!bottled) return "dry";
        if (juiceNourished(juiceTicks, sugarTicks)) return "orange_juice";
        return sugarTicks > 0 ? "sugar_water" : "water";
    }

    private DetachedCulture() {}
}

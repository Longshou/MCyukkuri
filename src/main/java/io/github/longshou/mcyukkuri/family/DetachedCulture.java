package io.github.longshou.mcyukkuri.family;

/**
 * Pure hydroponics rules comparing sugar water and orange juice in a cut-stalk bottle/vase.
 * Zero Minecraft imports so unit tests exercise every boundary directly.
 */
public final class DetachedCulture {
    public enum LiquidKind { EMPTY, WATER, SUGAR_WATER, ORANGE_JUICE }
    public record LiquidLevel(LiquidKind kind, float topUnits) {}

    public static final int MAX_SUGAR = 16;
    public static final int MAX_JUICE = 4;
    /** Starting nutrition and energy of a newborn ripened predominantly in orange juice (vs defaults 60 / 80). */
    public static final float NEWBORN_JUICE_NUTRITION = 90f;
    public static final float NEWBORN_JUICE_ENERGY = 100f;
    /** Bottle liquid height bounds (prop units, matching brood_bottle.json interior y=0.20..3.50 and root_socket=0.36). */
    public static final float LIQUID_BOTTOM_UNITS = 0.20f;
    private static final float NEAR_EMPTY_TOP = 0.78f;
    private static final float WATER_TOP = 2.05f;
    private static final float SUGAR_MAX_TOP = 2.95f;
    private static final float JUICE_BASE_TOP = 2.15f;
    private static final float JUICE_STEP_TOP = 0.36f;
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

    /** Rendered top Y (in prop units) of orange juice inside {@code brood_bottle}, always visibly fuller than a drained bottle. */
    public static float juiceTopUnits(int storedBottles, boolean hasActiveFuel) {
        return juiceTopUnits(storedBottles, hasActiveFuel ? 1 : 0, 1);
    }

    /** Continuous rendered top Y (in prop units) of orange juice inside {@code brood_bottle}, draining down to a shallow puddle. */
    public static float juiceTopUnits(int storedBottles, int activeFuel, int activeFuelCap) {
        int stored = Math.clamp(storedBottles, 0, MAX_JUICE);
        float frac = activeFuel > 0 ? Math.clamp(activeFuel / (float) Math.max(1, activeFuelCap), 0f, 1f) : 0f;
        float shown = stored + frac;
        if (shown <= 0f) return NEAR_EMPTY_TOP;
        if (shown <= 1f) return NEAR_EMPTY_TOP + (JUICE_BASE_TOP - NEAR_EMPTY_TOP) * shown;
        return Math.min(JUICE_MAX_TOP, JUICE_BASE_TOP + (shown - 1f) * JUICE_STEP_TOP);
    }

    /** Visual liquid kind and surface height (prop units) for a cut-stalk bottle/vase. */
    public static LiquidLevel liquidLevel(boolean bottled, int count, boolean complete,
                                          int sugar, int sugarFuel, int sugarFuelCap, int sugarTicks,
                                          int juice, int juiceFuel, int juiceFuelCap, int juiceTicks) {
        if (!bottled) return new LiquidLevel(LiquidKind.EMPTY, 0f);
        if (juice > 0 || juiceFuel > 0)
            return new LiquidLevel(LiquidKind.ORANGE_JUICE, juiceTopUnits(juice, juiceFuel, juiceFuelCap));
        if (sugar > 0 || sugarFuel > 0) {
            int stored = Math.clamp(sugar, 0, MAX_SUGAR);
            float frac = sugarFuel > 0 ? Math.clamp(sugarFuel / (float) Math.max(1, sugarFuelCap), 0f, 1f) : 0f;
            float top = stored == 0
                    ? NEAR_EMPTY_TOP + (WATER_TOP - NEAR_EMPTY_TOP) * frac
                    : Math.min(SUGAR_MAX_TOP, WATER_TOP + (stored + frac) / MAX_SUGAR * (SUGAR_MAX_TOP - WATER_TOP));
            return new LiquidLevel(LiquidKind.SUGAR_WATER, top);
        }
        if (count == 0 || complete) return new LiquidLevel(LiquidKind.EMPTY, 0f);
        if (juiceNourished(juiceTicks, sugarTicks)) return new LiquidLevel(LiquidKind.ORANGE_JUICE, NEAR_EMPTY_TOP);
        if (sugarTicks > 0) return new LiquidLevel(LiquidKind.SUGAR_WATER, NEAR_EMPTY_TOP);
        return new LiquidLevel(LiquidKind.WATER, WATER_TOP);
    }

    /** Culture label for logs. */
    public static String cultureName(boolean bottled, int juiceTicks, int sugarTicks) {
        if (!bottled) return "dry";
        if (juiceNourished(juiceTicks, sugarTicks)) return "orange_juice";
        return sugarTicks > 0 ? "sugar_water" : "water";
    }

    private DetachedCulture() {}
}

package io.github.longshou.mcyukkuri.life;

/**
 * Pure-Java winter weighing rules shared by thermal refuge, foraging, wintering stay, huddling, nest lining, and
 * stiffened-baby rescue. Contains no Minecraft imports so every rule is covered directly by unit tests.
 */
public final class WinterPolicy {
    /** Clear daytime band warm enough for short cold-weather foraging (avoids pre-dawn and dusk chill). */
    public static final long WARM_HOURS_START = 500L, WARM_HOURS_END = 10500L;
    /** Recall hour in freezing weather so trips return before night drops further. */
    public static final long FREEZING_DUSK_RECALL = 10800L;
    /** Minimum nest lining required for shelter insulation ({@code ShelterBlockEntity.insulated()}). */
    public static final int INSULATED_LINING = 3;

    private WinterPolicy() {}

    public static boolean warmHours(long dayTimeMod24000, boolean raining) {
        return !raining && dayTimeMod24000 >= WARM_HOURS_START && dayTimeMod24000 < WARM_HOURS_END;
    }

    /** Whether an active foraging trip must turn back for warmth before exposure stiffens the body. */
    public static boolean shouldRecallForCold(boolean freezing, boolean mustReturn, boolean urgentCold,
                                              long dayTimeMod24000, double exposureShare, int carried) {
        if (mustReturn || (urgentCold && freezing && exposureShare >= 0.65)) return true;
        if (freezing && dayTimeMod24000 >= FREEZING_DUSK_RECALL) return true;
        return freezing && carried > 0 && exposureShare >= 0.55;
    }

    /** Blocks safely walkable out and back (plus bite/detour allowance) before cold exposure runs out. */
    public static double safeRoundTripBlocks(double exposure, double stiffens, double felt, double coldLimit,
                                             double ageRate, double bufferTicks) {
        double deficit = Math.max(0.0, coldLimit - felt);
        if (deficit <= ThermalComfort.EPS || stiffens <= 0) return 192.0;
        double rate = Math.max(0.25, ageRate * deficit);
        double usableTicks = Math.max(0.0, stiffens - exposure) / rate - Math.max(0.0, bufferTicks);
        return Math.max(0.0, (usableTicks - 160.0) / 50.0);
    }

    /** One cold-cost-vs-margin foraging distance cap replacing fixed per-stage radii. */
    public static int coldForageRadius(int baseRadius, boolean cold, double exposure, double stiffens,
                                       double felt, double coldLimit, double ageRate, float nutrition) {
        if (!cold) return baseRadius;
        double buffer = nutrition < 15f ? 0.0 : 240.0;
        double safe = safeRoundTripBlocks(exposure, stiffens, felt, coldLimit, ageRate, buffer);
        if (nutrition < 15f) safe = Math.max(8.0, safe);
        return Math.min(baseRadius, Math.max(4, (int) Math.floor(safe)));
    }

    /** Whether a trip or grazing step is worth its real round-trip cold cost at current hunger and exposure margin. */
    public static boolean worthColdTrip(boolean kotatsuWinterActive, boolean cold, double exposure, double stiffens,
                                        double felt, double coldLimit, double ageRate, float nutrition,
                                        boolean hasStoreFood, double dist) {
        if (kotatsuWinterActive || !cold) return true;
        if (nutrition >= 75f && hasStoreFood) return false;
        if (nutrition >= 65f && hasStoreFood && exposure > 0.0) return false;
        double buffer = nutrition < 15f ? 0.0 : 240.0;
        double safe = safeRoundTripBlocks(exposure, stiffens, felt, coldLimit, ageRate, buffer);
        if (nutrition < 15f) safe = Math.max(8.0, safe);
        return dist <= safe;
    }

    /** Desire strength for staying inside a warmer insulated home during winter (0 skips stay). */
    public static double winterStayWant(boolean kotatsuWinterActive, boolean coldHere, boolean homeWarmer,
                                        double exposureShare, boolean full) {
        if (kotatsuWinterActive || !homeWarmer) return 0.0;
        if (!coldHere) return 40.0;
        double s = Math.clamp(exposureShare, 0.0, 1.0);
        if (!full && s < 0.25) return 18.0; // hungry with a fresh cold margin may still step out to eat
        return Math.clamp(44.0 + 22.0 * s + (full ? 10.0 : 0.0), 44.0, 76.0);
    }

    /**
     * Whether a sheltered yukkuri welcomes {@code other} to huddle in the cold.
     * Kin and trusted companions huddle whenever fear stays below 60; strangers only huddle in the cold by temper.
     */
    public static boolean welcomesColdHuddle(boolean kin, int trust, int fear, boolean cold, boolean freezing,
                                             int friendliness, int attachment, int boldness) {
        if (fear >= 60) return false;
        if (kin || trust > 0) return true;
        if (!cold || fear >= 40) return false;
        double open = 0.45 * Math.clamp(friendliness, 0, 100)
                + 0.35 * Math.clamp(attachment, 0, 100)
                + 0.20 * Math.clamp(boldness, 0, 100)
                + (freezing ? 20.0 : 10.0);
        return open >= 55.0;
    }

    /** Raises nest-lining desire when cold or winter leaves lining below insulation (young-bearing nests first). */
    public static double coldLineWant(double base, boolean coldOrWinter, boolean hasYoung, int lining) {
        if (!coldOrWinter || lining >= INSULATED_LINING) return base;
        int missing = INSULATED_LINING - Math.max(0, lining);
        double boost = 48.0 + 6.0 * missing + (hasYoung ? 14.0 : 0.0);
        return Math.max(base, boost);
    }

    /** Whether an adult kin rescues a cold-stiffened dependent within reach before its own exposure nears stiffening. */
    public static boolean kinRescuesStiff(boolean adult, boolean sees, double dist, double maxReach,
                                           boolean caresForOrKin, double ownExposureShare) {
        return adult && sees && dist <= maxReach && caresForOrKin && ownExposureShare < 0.90;
    }
}

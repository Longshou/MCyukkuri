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
        if (mustReturn || (urgentCold && exposureShare >= 0.35)) return true;
        if (freezing && dayTimeMod24000 >= FREEZING_DUSK_RECALL) return true;
        return freezing && carried > 0 && exposureShare >= 0.20;
    }

    /** Shortens foraging trip search distance when freezing so round-trips stay inside the cold margin. */
    public static int winterForageRadius(int baseRadius, boolean freezing, boolean adult, double exposureShare) {
        if (!freezing) return baseRadius;
        int cap = adult ? (exposureShare >= 0.15 ? 16 : 24) : (exposureShare >= 0.15 ? 10 : 14);
        return Math.min(baseRadius, cap);
    }

    /** Whether a body may depart on a new household foraging trip under current temperature and timing. */
    public static boolean mayLeaveToForage(boolean kotatsuWinterActive, boolean cold, boolean freezing, boolean full,
                                             double exposureShare, boolean warmHours, boolean storeEmpty, boolean starving) {
        if (kotatsuWinterActive || !cold) return true;
        if (full) return false;
        if (exposureShare >= 0.25) return false;
        if (freezing && !warmHours) return storeEmpty && starving;
        return true;
    }

    /** Whether grazing at a plant is worth stepping into cold ground for right now. */
    public static boolean mayGrazeAt(boolean cold, boolean freezing, float nutrition, boolean warmHours,
                                     double exposureShare, double distFromHere) {
        if (!cold) return true;
        if (nutrition >= 65f) return false;
        if (exposureShare >= 0.35 && nutrition >= 15f) return false;
        if (freezing && !warmHours && nutrition >= 15f) return false;
        if (nutrition < 30f) return true;
        return warmHours && distFromHere <= 12.0;
    }

    /** Desire strength for staying inside a warmer insulated home during winter (0 skips stay). */
    public static double winterStayWant(boolean kotatsuWinterActive, boolean coldHere, boolean homeWarmer,
                                        double exposureShare, boolean full) {
        if (kotatsuWinterActive || !homeWarmer) return 0.0;
        if (!coldHere) return 40.0;
        return Math.clamp(44.0 + 22.0 * Math.clamp(exposureShare, 0.0, 1.0) + (full ? 10.0 : 0.0), 44.0, 76.0);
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

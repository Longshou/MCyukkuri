package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;

/**
 * Single source of truth for each ecology's sleep/active clock on the 24000-tick Minecraft day.
 *
 * <p>Wild predators are dusk/night hunters: they rest by day in their nest or a shaded high branch, wake toward
 * dusk, hunt/feed/fly through the night, and return before the sun is high. A kept predator shifts smoothly toward
 * its owner's day as its trust grows (0 = wild dusk/night schedule, 1 = owner's daytime schedule). Ordinary species
 * keep the vanilla night sleep window; house yukkuris keep the day sleep window.
 */
public final class ActivityClock {
    public static final int DAY_TICKS = 24_000;
    /** Wild predator daytime roost window: [1000, 12000) (11000 ticks, matching vanilla night length). */
    public static final int WILD_PREDATOR_SLEEP_START = 1_000;
    public static final int WILD_PREDATOR_SLEEP_DURATION = 11_000;
    /** Fully habituated pet predator sleeps at night with its owner: [13000, 24000). */
    public static final int PET_SLEEP_START = 13_000;
    /** Clear midday sun window where wild-schedule predators strongly prefer shaded high perches. */
    public static final int MIDDAY_START = 3_500;
    public static final int MIDDAY_END = 8_500;

    private ActivityClock() {}

    /** Owner habituation in [0, 1]: wild predators are 0; kept predators follow their owner's trust (0..100). */
    public static double predatorHabituation(boolean isPet, int ownerTrust) {
        return isPet ? Math.clamp(ownerTrust / 100.0, 0.0, 1.0) : 0.0;
    }

    /** True when a predator with {@code habituation} in [0, 1] is inside its scheduled rest/sleep window. */
    public static boolean predatorRestTime(long dayTime, double habituation) {
        double h = Math.clamp(habituation, 0.0, 1.0);
        int start = Math.floorMod(WILD_PREDATOR_SLEEP_START + (int) Math.round((PET_SLEEP_START - WILD_PREDATOR_SLEEP_START) * h), DAY_TICKS);
        int time = Math.floorMod(dayTime, DAY_TICKS);
        int offset = Math.floorMod(time - start, DAY_TICKS);
        return offset < WILD_PREDATOR_SLEEP_DURATION;
    }

    /** Whether an ecology is in its scheduled rest/sleep window. */
    public static boolean restTime(SpeciesProfile.Ecology ecology, boolean vanillaNight, long dayTime, double habituation) {
        return switch (ecology) {
            case HOUSE -> !vanillaNight;
            case PREDATOR -> predatorRestTime(dayTime, habituation);
            case WILD, AQUATIC -> vanillaNight;
        };
    }

    /** True during clear midday sun for a predator that still keeps a wild-leaning dusk/night clock. */
    public static boolean predatorMiddayShade(long dayTime, boolean clear, double habituation) {
        int time = Math.floorMod(dayTime, DAY_TICKS);
        return clear && Math.clamp(habituation, 0.0, 1.0) < 0.5 && time >= MIDDAY_START && time < MIDDAY_END;
    }
}

package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;

/**
 * Single source of truth for each ecology's sleep/active clock on the 24000-tick Minecraft day.
 *
 * <p>Wild predators are dusk/night hunters: they rest by day in their nest or a shaded high branch, wake toward
 * dusk, hunt/feed/fly through the night, and return before the sun is high. Kept predators (any hunter with an owner
 * or in a shop) always keep people's daytime hours (awake by day, asleep by night), unconditionally. When a hunter
 * is adopted or given up, its clock shifts smoothly between the two windows over a character-shifted interval
 * without jumping. Ordinary species keep the vanilla night sleep window; house yukkuris keep the day sleep window.
 */
public final class ActivityClock {
    public static final int DAY_TICKS = 24_000;
    /** Wild predator daytime roost window: [1000, 12000) (11000 ticks, matching vanilla night length). */
    public static final int WILD_PREDATOR_SLEEP_START = 1_000;
    public static final int WILD_PREDATOR_SLEEP_DURATION = 11_000;
    /** Kept predator sleeps at night on people's hours: [13000, 24000). */
    public static final int PET_SLEEP_START = 13_000;
    /** Clear midday sun window where wild-schedule predators strongly prefer shaded high perches. */
    public static final int MIDDAY_START = 3_500;
    public static final int MIDDAY_END = 8_500;
    /** Transition duration bounds between wild and kept schedules: 1 to 3 Minecraft days, centered at 2 days. */
    public static final int TRANSITION_MIN_TICKS = DAY_TICKS;
    public static final int TRANSITION_SPAN_TICKS = DAY_TICKS * 2;

    private ActivityClock() {}

    /** Target clock shift: 1.0 (people's daytime hours) when owned or in a shop, 0.0 (wild dusk/night hours) otherwise. */
    public static double predatorTarget(boolean humanKept) {
        return humanKept ? 1.0 : 0.0;
    }

    /**
     * Ticks needed for a full transition between wild (0) and people's (1) hours, shifted by character.
     * Adapting toward people is faster when self-controlled and attached; reverting to wild is faster when
     * self-controlled and independent (low attachment). Spans [1, 3] Minecraft days.
     */
    public static int transitionTicks(boolean toPeople, int selfControl, int attachment) {
        double control = Math.clamp(selfControl / 100.0, 0.0, 1.0);
        double bond = Math.clamp(attachment / 100.0, 0.0, 1.0);
        double adaptability = toPeople ? (control + bond) * 0.5 : (control + (1.0 - bond)) * 0.5;
        return TRANSITION_MIN_TICKS + (int) Math.round(TRANSITION_SPAN_TICKS * (1.0 - adaptability));
    }

    /** Advances a predator's smooth clock shift by one tick toward its target with no sudden jump. */
    public static double stepClockShift(double current, boolean humanKept, int selfControl, int attachment) {
        double clamped = Double.isFinite(current) ? Math.clamp(current, 0.0, 1.0) : predatorTarget(humanKept);
        double target = predatorTarget(humanKept);
        if (clamped == target) return clamped;
        double step = 1.0 / transitionTicks(humanKept, selfControl, attachment);
        return target > clamped ? Math.min(target, clamped + step) : Math.max(target, clamped - step);
    }

    /** True when a predator with {@code clockShift} in [0, 1] is inside its scheduled rest/sleep window. */
    public static boolean predatorRestTime(long dayTime, double clockShift) {
        double h = Math.clamp(clockShift, 0.0, 1.0);
        int start = Math.floorMod(WILD_PREDATOR_SLEEP_START + (int) Math.round((PET_SLEEP_START - WILD_PREDATOR_SLEEP_START) * h), DAY_TICKS);
        int time = Math.floorMod(dayTime, DAY_TICKS);
        int offset = Math.floorMod(time - start, DAY_TICKS);
        return offset < WILD_PREDATOR_SLEEP_DURATION;
    }

    /** Whether an ecology is in its scheduled rest/sleep window. */
    public static boolean restTime(SpeciesProfile.Ecology ecology, boolean vanillaNight, long dayTime, double clockShift) {
        return switch (ecology) {
            case HOUSE -> !vanillaNight;
            case PREDATOR -> predatorRestTime(dayTime, clockShift);
            case WILD, AQUATIC -> vanillaNight;
        };
    }

    /** True during clear midday sun for a predator that still keeps a wild-leaning dusk/night clock. */
    public static boolean predatorMiddayShade(long dayTime, boolean clear, double clockShift) {
        int time = Math.floorMod(dayTime, DAY_TICKS);
        return clear && Math.clamp(clockShift, 0.0, 1.0) < 0.5 && time >= MIDDAY_START && time < MIDDAY_END;
    }
}

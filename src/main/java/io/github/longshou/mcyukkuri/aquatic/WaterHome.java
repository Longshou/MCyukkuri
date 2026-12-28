package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.mind.Loneliness;
import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * The water as a home, as pure numbers (project design; user 12-28: she wants to be on it of her own accord, not because unease
 * drives her there). The wish to go back is the shared homeward pull of anyone beyond its nest ({@link NeedDesire#homeward}), there
 * from the first moment ashore and growing with the time away, dusk, tiredness and rain; an errand of need outweighs it where the
 * goal weighs both. Only a body that has had no way back for many days loses its mind over it, far more slowly than a child alone.
 */
public final class WaterHome {
    /** What the time away, dusk, tiredness and rain add to the homeward pull at their most (the chooser's 0-100 scale). */
    private static final double TIME = 30, DUSK = 10, TIRED = 15, RAIN = 10;
    /** The time ashore (ticks) at which the wish has grown its whole time share: sooner for the more attached. */
    private static final int SETTLED_ATTACHED = 4000, SETTLED_DETACHED = 8000;

    /** How many times as long as for a child alone ({@link Loneliness}) everything about it takes. */
    private static final int SEVERAL = 4;
    /** Loaded ticks away from the water before being away presses on the mind at all. */
    static final int GRACE = SEVERAL * Loneliness.GRACE;
    /** Ticks over which the press of being away grows from nothing to its full climb. */
    static final int GROWS = Loneliness.GRACE;
    /** Ticks away before a pet tells its owner that it misses the water. */
    static final int TELLS = 12000;
    /** The steady ease takes this much unease a minute off any pressure, so only what is above it is felt. */
    private static final float EASE = 1;
    /** The least and the most ticks between two times she says she misses the water. */
    private static final int SAY_ATTACHED = 1800, SAY_DETACHED = 4800;
    /** Horizontal drift (blocks/tick) calm enough to rest on a floating hull without waiting forever for strict mooring. */
    static final double GENTLE_DRIFT = 0.03;
    /** Energy recovered in rain before a spent afloat body wakes to paddle under cover or ashore. */
    public static final double RAIN_ESCAPE_ENERGY = 15.0;
    /** Ticks asleep on a boat before an incapacitated/daytime/needed captain counts as asleep too long for her passengers. */
    static final long LONG_ASLEEP_TICKS = 600;
    /** Ticks a boat stays motionless with an awake captain before passengers treat her as stuck. */
    static final long STUCK_TICKS = 600;

    private WaterHome() {}

    /** Energy needed to paddle {@code distance} blocks at {@code speedPerTick} paying {@code costPerTick}. */
    static double paddleCost(double distance, double speedPerTick, double costPerTick) {
        if (distance <= 0 || costPerTick <= 0) return 0;
        double speed = Math.max(speedPerTick, 0.01);
        return (distance / speed) * costPerTick;
    }

    /** Reserve kept for getting back to the nearest bank (1.5x the direct stroke cost, at least a short turning allowance). */
    static double shoreReserve(double bankDistance, double speedPerTick, double costPerTick) {
        return Math.max(costPerTick * 40, paddleCost(bankDistance, speedPerTick, costPerTick) * 1.5);
    }

    /** Cruise desire weighed against the stroke cost of the stretch plus the reserve for returning to a bank (0 when unaffordable). */
    static double cruiseWant(double baseWant, double energy, double legCost, double shoreReserve) {
        double need = shoreReserve + legCost;
        double margin = energy - need;
        if (margin <= 0 || baseWant <= 0) return 0;
        double ramp = Math.max(legCost, Math.max(shoreReserve * 0.5, 5.0));
        return baseWant * Math.clamp(margin / ramp, 0.35, 1.0);
    }

    /** True when a passenger's captain is dead/gone, mad, stuck, or asleep too long while the rider needs to act or it is daytime/rain. */
    static boolean captainDisabled(boolean deadOrGone, boolean mad, boolean stuck, long asleepTicks, boolean urgentOrDay) {
        return deadOrGone || mad || stuck || urgentOrDay && asleepTicks >= LONG_ASLEEP_TICKS;
    }

    static double wish(int attachment, long ticksAway, boolean dusk, double energy, boolean rain) {
        double settle = SETTLED_DETACHED - (SETTLED_DETACHED - SETTLED_ATTACHED) * Math.clamp(attachment / 100.0, 0, 1);
        return Math.min(100, NeedDesire.homeward(attachment)
                + TIME * Math.clamp(ticksAway / settle, 0, 1)
                + (dusk ? DUSK : 0)
                + TIRED * Math.clamp((60 - energy) / 60, 0, 1)
                + (rain ? RAIN : 0));
    }

    /** How hunger weighs staying here against leaving to look elsewhere for food (pure numbers; one weighing for ashore and aboard). */
    record FoodPull(double stay, double seek) {}

    /**
     * Weighs hunger against what this body knows of food here and elsewhere:
     * - fed ({@code foodNeed <= 0}): neither pulls;
     * - food reachable here, or hungry ashore before searching this bank out: stay pulls so it eats or sweeps here first;
     * - nothing found here (fruitless search / bare ground, or nothing aboard or in reach on the water): if somewhere else
     *   not marked bare (or stores aboard) is reachable, seek pulls with {@code foodNeed}; else stay pulls (lowering "back to
     *   the water" too) so it does not bounce back to a barren spot.
     */
    static FoodPull food(double foodNeed, boolean foodHere, boolean hereEmpty, boolean elsewhere) {
        if (foodNeed <= 0) return new FoodPull(0, 0);
        if (foodHere || !hereEmpty) return new FoodPull(foodNeed, 0);
        return elsewhere ? new FoodPull(0, foodNeed) : new FoodPull(foodNeed, 0);
    }

    /**
     * The wish once her other concerns are counted, the same for setting out and for sitting by the water: what an errand across the
     * water adds, less twice what holds her ashore, less the night where she spends it on land; nothing while something keeps her.
     */
    static double weighed(double wish, double errand, double pull, double nightPull, boolean held) {
        return held ? 0 : wish + errand - 2 * pull - nightPull;
    }

    /** Ticks before she says it again: an attached one sooner. */
    static int sayGap(int attachment) {
        return SAY_DETACHED - (SAY_DETACHED - SAY_ATTACHED) * Math.clamp(attachment, 0, 100) / 100;
    }

    /**
     * Unease per minute after {@code ticksAway}: none inside the grace, then growing from nothing. By temper as a lonely child's
     * ({@link Loneliness}): one the steady ease covers never feels it, the others several times as slowly; beside open water half.
     */
    static float longing(long ticksAway, Temperament temperament, boolean besideWater) {
        float climb = (Loneliness.ratePerMinute(temperament) - EASE) / SEVERAL;
        if (ticksAway <= GRACE || climb <= 0) return 0;
        float grown = Math.min(1, (ticksAway - GRACE) / (float) GROWS);
        return grown * (EASE + (besideWater ? climb / 2 : climb));
    }
}

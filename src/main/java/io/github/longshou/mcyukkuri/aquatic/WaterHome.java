package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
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

    /** A game day (loaded ticks), kept independent of young loneliness's shorter grace. */
    private static final int DAY = 24000;
    /** How many times as long as the old one-day loneliness baseline everything about water longing takes. */
    private static final int SEVERAL = 4;
    /** Loaded ticks away from the water before being away presses on the mind at all (4 game days). */
    static final int GRACE = SEVERAL * DAY;
    /** Ticks over which the press of being away grows from nothing to its full climb (1 game day). */
    static final int GROWS = DAY;
    /** Unease per minute at the bold/detached and timid/attached ends before the base -1 ease (bold/detached never feel it). */
    private static final float LEAST = .5f, MOST = 3.5f;
    /** Ticks away before a pet tells its owner that it misses the water. */
    static final int TELLS = 12000;
    /** The steady ease takes this much unease a minute off any pressure, so only what is above it is felt. */
    private static final float EASE = 1;
    /** The least and the most ticks between two times she says she misses the water. */
    private static final int SAY_ATTACHED = 1800, SAY_DETACHED = 4800;
    /** Horizontal drift (blocks/tick) calm enough to rest on a floating hull without waiting forever for strict mooring. */
    static final double GENTLE_DRIFT = 0.03;
    /** Energy recovered in rain before a spent afloat body wakes to paddle under cover or ashore (shared with {@link SleepWakeMath}). */
    public static final double RAIN_ESCAPE_ENERGY = SleepWakeMath.RAIN_ESCAPE_ENERGY;
    /** Reason an observer perceives a captain cannot run her boat right now. */
    public enum CaptainIssue { NONE, DEAD, MAD, SPENT, OUT_OF_REACH }
    /** Base observation ticks before an observer judges a captain disabled (scaled by courage and age). */
    static final long DEAD_GRACE = 80;
    static final long MAD_GRACE = 160;
    static final long SPENT_GRACE = 1200;
    static final long OUT_OF_REACH_GRACE = 3600;
    /** Maximum gap (ticks) between two observations before a watch resets cleanly. */
    static final long WATCH_STALE_TICKS = 100;

    private WaterHome() {}

    /** One chosen way out of rain while afloat: hold under cover, head ashore, or rest first when spent. */
    public enum RainRefuge { NONE, SHELTER_AFLOAT, COME_ASHORE }

    /**
     * One weighing for "where do I get dry soonest and safest from here?" — energy to get there counts beforehand,
     * with no ordering constant flipping shelter against shore:
     * - thunder always sends her ashore when she can leave the water;
     * - already dry under overhead cover on calm water holds there without spending energy;
     * - if both cover and bank are reachable within current energy, take a free shore hop if docked, else the cheaper/closer one;
     * - if only one is affordable right now, take that one;
     * - if neither is affordable in one leg yet she still has energy (> 0), head for the cheaper one to make progress;
     * - if spent (energy <= 0) or neither way exists, return {@link RainRefuge#NONE} so spent rest runs first.
     */
    public static RainRefuge chooseRainRefuge(boolean thunder, boolean dryUnderCover,
                                              boolean hasCover, double coverDist,
                                              boolean canShore, boolean shoreHopNow, double bankDist,
                                              double energy, double speedPerTick, double costPerTick) {
        if (thunder) return canShore ? RainRefuge.COME_ASHORE : RainRefuge.NONE;
        if (dryUnderCover && hasCover) return RainRefuge.SHELTER_AFLOAT;
        if (!hasCover && !canShore) return RainRefuge.NONE;
        double coverCost = hasCover ? paddleCost(coverDist, speedPerTick, costPerTick) : Double.POSITIVE_INFINITY;
        double bankCost = !canShore ? Double.POSITIVE_INFINITY
                : shoreHopNow ? 0.0 : paddleCost(bankDist, speedPerTick, costPerTick);
        boolean coverOk = hasCover && energy >= coverCost;
        boolean bankOk = canShore && energy >= bankCost;
        if (coverOk && bankOk) {
            if (shoreHopNow) return RainRefuge.COME_ASHORE;
            return coverCost < bankCost ? RainRefuge.SHELTER_AFLOAT : RainRefuge.COME_ASHORE;
        }
        if (coverOk) return RainRefuge.SHELTER_AFLOAT;
        if (bankOk) return RainRefuge.COME_ASHORE;
        if (energy <= 0) return RainRefuge.NONE;
        return coverCost < bankCost ? RainRefuge.SHELTER_AFLOAT : RainRefuge.COME_ASHORE;
    }

    /** Energy needed to paddle {@code distance} blocks at {@code speedPerTick} paying {@code costPerTick}. */
    static double paddleCost(double distance, double speedPerTick, double costPerTick) {
        if (distance <= 0 || costPerTick <= 0) return 0;
        double speed = Math.max(speedPerTick, 0.01);
        return (distance / speed) * costPerTick;
    }

    /**
     * Weighs a boat meal or grazing bite against pressing rain/cold ({@code pressure} on 0..100) and remaining paddle
     * energy. Calm, warm, rested bodies keep {@code baseDesire}; under rain or cold a nearly-full bite waits completely
     * while deeper hunger rises smoothly toward starving, and paddling bites respect {@code shoreReserve}.
     */
    public static double boatFoodDesire(double baseDesire, float nutrition, boolean costsPaddle,
                                        double pressure, double energy, double shoreReserve) {
        if (baseDesire <= 0) return 0;
        if (costsPaddle && energy <= 0) return 0;
        if (nutrition < io.github.longshou.mcyukkuri.life.HungerDrive.STARVING) return baseDesire;
        double want = baseDesire;
        if (pressure > 0) {
            double hungerUrge = Math.clamp((55.0 - nutrition) / (55.0 - io.github.longshou.mcyukkuri.life.HungerDrive.STARVING), 0.0, 1.0);
            if (hungerUrge <= 0) return 0;
            want = Math.min(baseDesire, 100.0 * hungerUrge - pressure * (1.0 - 0.85 * hungerUrge));
        }
        if (costsPaddle && energy < shoreReserve) {
            if (energy < Math.max(2.0, shoreReserve * 0.5) && nutrition >= io.github.longshou.mcyukkuri.life.HungerDrive.URGENT) return 0;
            double hungerUrge = Math.clamp((55.0 - nutrition) / (55.0 - io.github.longshou.mcyukkuri.life.HungerDrive.STARVING), 0.0, 1.0);
            double margin = Math.max(0.0, energy) / Math.max(1.0, shoreReserve);
            want *= Math.clamp(hungerUrge + 0.5 * margin, 0.0, 1.0);
        }
        return Math.max(0.0, want);
    }

    /** Coarse energy band so a refused boat attempt reopens once strength genuinely recovers or drops into exhaustion. */
    public static int energyBand(double energy) {
        if (energy < 10.0) return 0;
        if (energy < 25.0) return 1;
        if (energy < 50.0) return 2;
        return 3;
    }

    /** Coarse cold band so a refused boat attempt reopens when cold begins or bites materially harder (25% exposure steps). */
    public static int coldBand(boolean cold, boolean freezing, double exposureShare) {
        if (!cold) return 0;
        int step = (int) Math.min(4, Math.floor(Math.max(0.0, exposureShare) * 4.0));
        return (freezing ? 10 : 1) + step;
    }

    /**
     * Whether a cold body on water must head ashore for warmth right now: woken from a spent cold rest, already chilled
     * past its return fraction, or left with little energy beyond reaching the nearest bank.
     */
    public static boolean boatColdReturn(boolean cold, boolean freezing, double exposureShare, double energy,
                                         double bankDist, double speedPerTick, double costPerTick, boolean wokenByCold) {
        if (!cold) return false;
        if (wokenByCold) return true;
        if (exposureShare >= 0.50 || (freezing && exposureShare >= 0.35)) return true;
        return energy <= paddleCost(bankDist, speedPerTick, costPerTick) * 1.5 + 4.0;
    }

    /**
     * Whether hunger, tiredness, or a heavy load requires ending the current voyage for the nearest usable shore in time,
     * weighing the energy cost and rough travel span to shore against what remains.
     */
    public static boolean voyageMustEnd(float nutrition, double energy, double bankDist, double speedPerTick,
                                        double costPerTick, boolean hasFoodInReach, boolean heavy) {
        double shoreCost = paddleCost(bankDist, speedPerTick, costPerTick);
        if (energy <= shoreCost * 1.5 + 4.0) return true;
        if (nutrition < io.github.longshou.mcyukkuri.life.HungerDrive.STARVING && !hasFoodInReach) return true;
        if (heavy && (nutrition < io.github.longshou.mcyukkuri.life.HungerDrive.URGENT || energy <= shoreCost * 2.0 + 10.0)) return true;
        double shoreTicks = Math.max(0.0, bankDist) / Math.max(speedPerTick, 0.01);
        return !hasFoodInReach && nutrition < io.github.longshou.mcyukkuri.life.HungerDrive.URGENT && shoreTicks * 0.05 > nutrition;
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

    /** Observation interval (ticks) shifted by observer courage (bold reacts sooner) and age (adult sooner than young). */
    public static long captainGrace(CaptainIssue issue, int boldness, boolean adult) {
        if (issue == CaptainIssue.NONE) return Long.MAX_VALUE;
        double bold = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double scale = (1.4 - 0.6 * bold) * (adult ? 0.8 : 1.15);
        long base = switch (issue) {
            case DEAD -> DEAD_GRACE;
            case MAD -> MAD_GRACE;
            case SPENT -> SPENT_GRACE;
            case OUT_OF_REACH -> OUT_OF_REACH_GRACE;
            case NONE -> 0;
        };
        return Math.max(20L, Math.round(base * scale));
    }

    /** True only when the same perceived disability persisted across {@link #captainGrace}. */
    public static boolean captainDisabled(CaptainIssue issue, long persistedTicks, int boldness, boolean adult) {
        return issue != CaptainIssue.NONE && persistedTicks >= captainGrace(issue, boldness, adult);
    }

    /** Whether a prior captain watch entry continues (stale gaps, different hats/captains or changed issues reset cleanly). */
    static boolean watchContinues(boolean sameHat, boolean sameCaptain, boolean sameIssue, long elapsedSinceAsked) {
        return sameHat && sameCaptain && sameIssue && elapsedSinceAsked >= 0 && elapsedSinceAsked <= WATCH_STALE_TICKS;
    }

    /** A child she decided to find comes before the water, until hunger presses: looking for it is no urgent need, so on an empty
     *  belly it would never get its turn and would only hold her from the food across the water. */
    public static boolean searchBeforeWater(boolean seeking, float nutrition) {
        return seeking && nutrition >= io.github.longshou.mcyukkuri.life.HungerDrive.URGENT;
    }

    /** Only a starving grown jumper with no dry exit, no boat food and a visible 1-block bank may wade ashore. */
    public static boolean mayWadeLastResort(boolean adult, boolean jumper, boolean starving, boolean hasDryExit,
                                            boolean hasBoatFood, boolean seesOneBlockBank) {
        return jumper && !hasDryExit && adult && starving && !hasBoatFood && seesOneBlockBank;
    }

    /** Whether a stranded passenger may leave a disabled captain's boat (dry exit first, else last-resort wade). */
    public static boolean mayAbandonBoat(boolean jumper, boolean hasDryExit, boolean adult, boolean starving,
                                         boolean hasBoatFood, boolean seesOneBlockBank) {
        return jumper && (hasDryExit || mayWadeLastResort(adult, true, starving, false, hasBoatFood, seesOneBlockBank));
    }

    /** Whether rain on an exposed young aboard a hat crosses its personal tolerance (no flat threshold). */
    public static boolean youngRainHuddle(boolean rainOnBody, float wetness, float tolerance) {
        return rainOnBody && wetness >= tolerance;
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
     * How strongly she goes after her own hat right now, weighed against fullness, distance and repeated failed or
     * interrupted attempts without progress. A close hat or a well-fed body with no stalled streak keeps the full wish;
     * repeated stalls or starving far from the hat drop the wish so foraging and shelter win instead of looping.
     */
    public static double reclaimWant(double base, int failedStreak, double nutrition, double distance, boolean urgentFood) {
        if (base <= 0) return 0;
        double streak = Math.pow(0.6, Math.min(Math.max(failedStreak, 0), 6));
        double fullness = distance <= 4 ? 1.0 : Math.clamp(0.25 + 0.75 * Math.clamp(nutrition, 0, 100) / 55.0, 0.25, 1.0);
        double want = base * streak * fullness;
        if (urgentFood && (failedStreak > 0 || distance > 8)) want = Math.min(want, 20);
        return want;
    }

    /**
     * How strongly a lone sailing juvenile aboard its own hat wants to come ashore. Fed or stocked with boat food keeps
     * the baseline wish; starving with empty stores escalates with hunger (above baseline and past the refusal lapse step)
     * so it retries reachable banks instead of idling on a refused landing until death.
     */
    public static double youngAfloatShoreWant(double base, double hungerNeed, boolean hasBoatFood, boolean shoreFoodKnown) {
        if (hasBoatFood || hungerNeed <= 0) return base;
        double climb = Math.min(40, hungerNeed * (shoreFoodKnown ? 0.5 : 0.3));
        return Math.min(100, Math.max(base, base + climb));
    }

    /**
     * Whether a hard rock during {@code ROCKING} (before an actual {@code capsize()} flip) throws a rider into the water.
     * A live, kind/attached carrier aboard with energy left braces her head rider and catches a spent brim rider
     * ({@code riderEnergy <= RAIN_ESCAPE_ENERGY}); unattended, cold/detached, or spent carriers still shed them honestly.
     */
    public static boolean rockThrowsRider(boolean head, boolean carrierPresent, int friendliness, int attachment,
                                          int intelligence, double riderEnergy, double carrierEnergy) {
        if (!carrierPresent || carrierEnergy <= 0) return true;
        boolean kindOrAttached = friendliness >= 55 || attachment >= 55 || (intelligence <= 25 && friendliness >= 75);
        if (!kindOrAttached) return true;
        return !head && riderEnergy > RAIN_ESCAPE_ENERGY;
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

    /** Wish of an amphibious body to come ashore and sun itself: grows gently with time underwater on clear mild days. */
    static double sunWish(long ticksInWater, boolean clearDay, boolean tooHot, int boldness, int attachment) {
        if (!clearDay || tooHot) return 0;
        double start = Math.max(200, 1200 + 8 * Math.clamp(attachment, 0, 100) - 6 * Math.clamp(boldness, 0, 100));
        double progress = Math.clamp((ticksInWater - start) / 2400.0, 0, 1);
        if (progress <= 0) return 0;
        return (24 + 24 * progress) * (0.85 + 0.30 * Math.clamp(boldness / 100.0, 0, 1));
    }

    /** How long an amphibious body basks ashore (ticks), shifted by boldness and detachment. */
    static int sunBaskTicks(int boldness, int attachment) {
        return 200 + 2 * Math.clamp(boldness, 0, 100) + Math.clamp(100 - attachment, 0, 100);
    }

    /** Wish of an amphibious body to come ashore to meet a perceived peer on dry land (stronger for kin/mate, warm/attached/bold, nearer). */
    static double meetWish(int friendliness, int attachment, int boldness, boolean kinOrMate, double distance) {
        if (distance > 16) return 0;
        double near = Math.clamp((16 - distance) / 14.0, 0, 1);
        double social = 0.45 * Math.clamp(friendliness / 100.0, 0, 1)
                + 0.35 * Math.clamp(attachment / 100.0, 0, 1)
                + 0.20 * Math.clamp(boldness / 100.0, 0, 1);
        return (kinOrMate ? 42 : 28) * (0.4 + 0.6 * social) * (0.35 + 0.65 * near);
    }

    /** True when an amphibious body must stay ashore instead of walking into water (carrying, tending or missing young, non-amphibious young ashore, birth due, or spent). */
    static boolean amphibiousHeld(boolean carrying, boolean youngAsleep, boolean youngMissing,
                                  boolean nursingOrFeed, boolean nonAmphibiousYoungAshore,
                                  boolean shoreBirthDue, double energy) {
        return carrying || youngAsleep || youngMissing || nursingOrFeed
                || nonAmphibiousYoungAshore || shoreBirthDue || energy < 15;
    }

    /**
     * Unease per minute after {@code ticksAway}: none inside the four-day grace, then growing from nothing over a day.
     * Attached and timid ones feel it most (one the steady ease covers never feels it); beside open water half.
     */
    static float longing(long ticksAway, Temperament temperament, boolean besideWater) {
        float rate = LEAST + (MOST - LEAST) * (float) (temperament.attached() * temperament.timid());
        float climb = (rate - EASE) / SEVERAL;
        if (ticksAway <= GRACE || climb <= 0) return 0;
        float grown = Math.min(1, (ticksAway - GRACE) / (float) GROWS);
        return grown * (EASE + (besideWater ? climb / 2 : climb));
    }
}

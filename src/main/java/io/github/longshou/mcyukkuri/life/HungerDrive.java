package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.HashMap;
import java.util.UUID;

/**
 * How hunger widens what a creature tries: the nutrition below which it wakes, how much farther and how many more sweep
 * destinations it tries, the memory of food it already found unreachable so the search moves on instead of fixating, and the
 * memory of a search that found nothing so the same search is not run again until something has changed.
 */
public final class HungerDrive {
    private HungerDrive() {}

    /**
     * What a body needs of food against a sound grown one (project design): equal food units, smaller daily needs for smaller life stages.
     * A deficient body keeps so little of what it eats that it has none of that: at every age it needs half as much again as a sound grown one.
     */
    static float demand(FamilyLife.Stage stage, boolean subadult, boolean deficient) {
        if (deficient) return 1.5f;
        return switch (stage) { case BABY -> .06f; case JUVENILE -> subadult ? .5f : .18f; case ADULT -> 1; };
    }

    /** The nutrition one metabolic cycle takes: twice as much awake as asleep. */
    static float burn(boolean asleep, float demand) { return (asleep ? 1 : 2) * demand; }

    /** Below this nutrition the plan forages, begs and scavenges (the same line as {@code hasUrgentNeed}). */
    public static final float URGENT = 30;
    /** Below this nutrition food-seeking promotes to urgent tier so recurring errands cannot starve the body. */
    public static final float STARVING = 15;
    /** Reference comfortable adult ground pace (blocks/tick) used to scale proactive foraging for slower bodies. */
    public static final double REFERENCE_PACE = Gait.travel(Gait.GROUND_ATTRIBUTE, 1.0);
    /** Minimum and maximum memory (ticks) for a plant that failed pathing; actual memory scales with that body's travel time. */
    public static final int UNREACHABLE_MIN_TTL = 600, UNREACHABLE_MAX_TTL = 6000;

    /** Nutrition below which a body starts actively sweeping for wild plants: earlier than {@link #URGENT} so it feeds while still strong,
     *  higher for clever bodies and those with dependent young. */
    public static float seekThreshold(int intelligence, boolean hasDependentYoung) {
        return seekThreshold(intelligence, hasDependentYoung, REFERENCE_PACE);
    }

    /** Same as {@link #seekThreshold(int, boolean)}, raising the threshold further for bodies moving slower than {@link #REFERENCE_PACE}
     *  so they set out before hunger and fatigue cut their pace even further. */
    public static float seekThreshold(int intelligence, boolean hasDependentYoung, double realPace) {
        double bonus = 16 * Temperament.ramp(intelligence, 30, 90) + (hasDependentYoung ? 12 : 0);
        double paceBonus = 0;
        if (Double.isFinite(realPace) && realPace > 0 && realPace < REFERENCE_PACE)
            paceBonus = 24 * Math.clamp(1.0 - realPace / REFERENCE_PACE, 0.0, 1.0);
        return (float) Math.clamp(32 + bonus + paceBonus, URGENT, 70);
    }

    /** Memory duration (ticks) for an unreachable plant: twice the time this body needs to cover {@code distance} at {@code pacePerTick},
     *  clamped to [{@link #UNREACHABLE_MIN_TTL}, {@link #UNREACHABLE_MAX_TTL}] so slow bodies do not ping-pong between two failed plants. */
    public static long unreachableTtl(double distance, double pacePerTick) {
        if (!Double.isFinite(distance) || distance <= 0 || !Double.isFinite(pacePerTick) || pacePerTick <= 1e-6)
            return UNREACHABLE_MIN_TTL;
        long travel = Math.round(distance / pacePerTick);
        return Math.clamp(travel * 2L, UNREACHABLE_MIN_TTL, UNREACHABLE_MAX_TTL);
    }

    /** Memory duration (ticks) for an unreachable plant, fading smoothly with hunger below {@link #URGENT}
     *  (full travel-based memory when fed, down to 10% and at least 120t at starvation so trapped or freed bodies retry). */
    public static long unreachableTtl(double distance, double pacePerTick, float nutrition) {
        long base = unreachableTtl(distance, pacePerTick);
        float p = Math.clamp(nutrition / URGENT, 0f, 1f);
        return Math.max(120L, Math.round(base * (0.1 + 0.9 * p * p)));
    }
    /** Timid crop thieves yield almost at once. Bold, selfish eaters risk another second, never a swallow. */
    static int cropYieldTick(Temperament traits, int bite, int swallow) {
        double defiance = .65 * (1 - traits.timid()) + .35 * traits.selfish();
        return Math.min(bite + 2 + (int) (22 * Temperament.ramp(defiance, .25, .80)), swallow - 1);
    }

    /** A food sighting that could not be walked to is left alone this long unless the creature has moved on. */
    static final int REJECT_TICKS = 600;
    /** Moving this far from where the sighting was refused is a changed condition: the route is asked again. */
    public static final double REJECT_MOVED = 8;
    /** Most sightings kept; the oldest are dropped first. */
    static final int REJECT_CAP = 16;

    /** Nutrition below which a sleeper gets up to look for food: 20 for the timid up to 30 for the bold. */
    public static float wakeLevel(int boldness) { return 20 + Math.clamp(boldness, 0, 100) / 10f; }

    /** 0 when fed, 1 at nutrition 0: how far into hunger the body is below the urgent line. */
    static float pressure(float nutrition) { return Math.clamp((URGENT - nutrition) / URGENT, 0f, 1f); }

    /** Food search reach multiplier: unchanged until urgent, doubled when starving (the path range still caps it). */
    public static double reachScale(float nutrition) { return 1 + pressure(nutrition); }

    /** How far a stray sees a held serving as an invitation, outdoors or through one pane: 8 blocks when fed, 20 when starving
     *  (nutrition 75 down to 15), boldness moving either end by up to 6, night or rain cutting it to three fifths. Never below
     *  the 4 blocks the glass branch always had; the real line of sight, fear gate and route still decide what follows. */
    public static double noticeRange(float nutrition, int boldness, boolean dim) {
        double need = Math.clamp((LifeMeal.FULL - nutrition) / (LifeMeal.FULL - 15.0), 0, 1);
        return Math.max(4, (8 + 12 * need + (boldness - 50) * .12) * (dim ? .6 : 1));
    }

    /** The notice a body without the stray's open-air interest keeps (the pets' and wild bodies' old Tempt and glass reach). */
    public static final double PLAIN_NOTICE = 8;

    /** Candidate sweep destinations tried per leg: three when fed, eight when starving. */
    public static int sweepAttempts(float nutrition) { return 3 + Math.round(5 * pressure(nutrition)); }

    /** Blocks of extra sweep reach hunger must add before a body tries a fruitless search again on the same ground: one for the
     *  boldest, four for the most timid (about 2.5 to 10 nutrition at the ordinary reach of 12). One more sweep destination (a
     *  {@link #sweepAttempts} step, every 6 nutrition) is a wider search for every body. */
    public static double retryWidening(int boldness) { return 4 - 3 * Math.clamp(boldness, 0, 100) / 100.0; }

    /**
     * A food search that came up empty (no reachable food in the scan, every sweep destination refused), kept as the conditions it
     * ran under and weighted by hunger: the hungrier the body grows, the less trust an empty search holds, so a starving body
     * never freezes after reach and attempt counts saturate. Not saved.
     */
    public static final class FruitlessSearch {
        private boolean held, everEmpty;
        private double x, z;
        private int reach, attempts;
        private float nutrition;
        private long at;

        /** Ticks an empty search stays trusted before a hungry body reopens it: ~1850t at urgent (bold=50) down to 200t at starvation. */
        public static long trustTicks(float nutrition, int boldness) {
            float p = Math.clamp(nutrition / URGENT, 0f, 1f);
            double cautious = 1.0 - 0.5 * Math.clamp(boldness, 0, 100) / 100.0;
            return Math.round(200 + 2200 * p * p * cautious);
        }

        public void remember(double x, double z, int reach, int attempts) {
            remember(x, z, reach, attempts, URGENT, 0);
        }

        public void remember(double x, double z, int reach, int attempts, float nutrition, long now) {
            held = true; everEmpty = true; this.x = x; this.z = z; this.reach = reach; this.attempts = attempts;
            this.nutrition = nutrition; this.at = now;
        }

        public void forget() { held = false; everEmpty = false; }

        /** Pure read of whether an empty-search memory currently stands (no mutation). */
        public boolean held() { return held; }

        /** True after an empty search until {@link #forget()}: lets a starving body accept last-resort food while retrying. */
        public boolean everEmpty() { return everEmpty; }

        /** True while the remembered search would run unchanged here: near where it failed, no more destinations to try and less
         *  than {@code widening} blocks more reach. A narrower search (a body that ate a little) is inside the failed one. */
        public boolean stands(double x, double z, int reach, int attempts, double widening) {
            if (held && (Math.hypot(x - this.x, z - this.z) > REJECT_MOVED || attempts > this.attempts || reach >= this.reach + widening))
                held = false;
            return held;
        }

        /** Same as {@link #stands(double, double, int, int, double)}, with trust fading faster the hungrier the body gets. */
        public boolean stands(double x, double z, int reach, int attempts, double widening,
                              float nutrition, long now, int boldness) {
            if (!stands(x, z, reach, attempts, widening)) return false;
            if (now - this.at >= trustTicks(Math.min(nutrition, this.nutrition), boldness)) held = false;
            return held;
        }
    }

    /** Food items refused as unreachable, with where and when; not saved. */
    public static final class Rejections {
        private record Seen(long until, double x, double z) {}
        private final HashMap<UUID, Seen> seen = new HashMap<>();

        public void reject(UUID item, long now, double x, double z) {
            if (seen.size() >= REJECT_CAP) seen.values().removeIf(s -> s.until <= now);
            if (seen.size() >= REJECT_CAP) seen.remove(seen.keySet().iterator().next());
            seen.put(item, new Seen(now + REJECT_TICKS, x, z));
        }

        /** True while the refusal stands: not expired and the creature is still near where it was refused. */
        public boolean rejected(UUID item, long now, double x, double z) {
            var s = seen.get(item);
            if (s == null) return false;
            if (now >= s.until || Math.hypot(x - s.x, z - s.z) > REJECT_MOVED) { seen.remove(item); return false; }
            return true;
        }
    }
}

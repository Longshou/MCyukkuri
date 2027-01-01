package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.perception.DangerMath;
import java.util.Locale;

/**
 * Pure migration balance and destination-scoring rules shared by every size of household — families, lone individuals,
 * strays, bands and led villages alike (zero Minecraft imports).
 */
final class MigrationBalance {
    /** A baby younger than this (half a quarter-day: 5 minutes) counts as a newborn holding the household in place. */
    static final long NEWBORN_TICKS = 6000;
    /** Minimum horizontal gap from a remembered hunter or abandoned bare site when picking a new home. */
    static final double MIN_THREAT_GAP = 24.0;
    /** Minimum horizontal distance from {@code migrateTo} before a hungry migrant's sweep leans toward it. */
    static final double FORAGE_LEAN_RADIUS = 8.0;
    /** Penalty added to sweep candidates inside ground this body already scanned and found empty. */
    private static final double BARE_SWEEP_PENALTY = 128.0;

    /** Below this distance walked on scouting legs, travellers keep higher standards before settling on unknown ground. */
    static final double SCOUT_MIN_SETTLE_DIST = 36.0;
    /** Minimum distance a heading-out scouting leg moves from its start when no good site was found within the search. */
    static final double MIN_SCOUT_LEG = 20.0;
    /** Minimum habitat quality and edible plants required before voluntarily settling on a searched site. */
    static final double MIN_SITE_SCORE = 10.0;
    static final int MIN_SITE_GRASS = 2;

    record Inputs(
            // Push factors (lived experience)
            float emptyTrips,
            float hungryDays,
            float storeShrunk,
            float bareGround,
            float coldDays,
            float coldTrips,
            float homeDanger,
            boolean patchouliLeader,
            float weightedDeaths,
            int populationWithRecent,
            float homelessShare,
            int huntFails,
            boolean crowded,
            int famineDays,
            int shortDays,
            int failDays,
            boolean denLeaking,
            boolean denDestroyed,
            // Hold factors (real means to endure, never a permanent biome label)
            float storeDays,
            boolean warmDen,
            boolean hasNewbornOrEgg,
            boolean winter,
            boolean winterPasses,
            int sickOrHurtCount,
            int householdSize,
            boolean stray,
            boolean settledCooldown,
            boolean knowsGoodSite,
            // Decision-maker character (0..100) and tenure at the current home
            int boldness,
            int intelligence,
            int attachment,
            double tenureDays,
            // Burial grief push (from burying kin here) and deadly outdoor cold hold
            float buriedGrief,
            boolean deadlyCold
    ) {
        static Inputs of(float emptyTrips, float hungryDays, float storeShrunk, float bareGround,
                         float coldDays, float coldTrips, float homeDanger, boolean patchouliLeader,
                         float weightedDeaths, int populationWithRecent, float homelessShare, int huntFails,
                         boolean crowded, int famineDays, int shortDays, int failDays,
                         boolean denLeaking, boolean denDestroyed,
                         float storeDays, boolean warmDen, boolean hasNewbornOrEgg, boolean winter, boolean winterPasses,
                         int sickOrHurtCount, int householdSize, boolean stray, boolean settledCooldown,
                         boolean knowsGoodSite, int boldness, int intelligence, int attachment, double tenureDays) {
            return new Inputs(emptyTrips, hungryDays, storeShrunk, bareGround, coldDays, coldTrips,
                    homeDanger, patchouliLeader, weightedDeaths, populationWithRecent, homelessShare, huntFails,
                    crowded, famineDays, shortDays, failDays, denLeaking, denDestroyed,
                    storeDays, warmDen, hasNewbornOrEgg, winter, winterPasses, sickOrHurtCount, householdSize, stray,
                    settledCooldown, knowsGoodSite, boldness, intelligence, attachment, tenureDays, 0f, false);
        }

        static Inputs of(float emptyTrips, float hungryDays, float storeShrunk, float bareGround,
                         float coldDays, float coldTrips, float homeDanger, boolean patchouliLeader,
                         float weightedDeaths, int populationWithRecent, float homelessShare, int huntFails,
                         boolean crowded, int famineDays, int shortDays, int failDays,
                         boolean denLeaking, boolean denDestroyed,
                         float storeDays, boolean warmDen, boolean hasNewbornOrEgg, boolean winter, boolean winterPasses,
                         int sickOrHurtCount, int householdSize, boolean stray, boolean settledCooldown,
                         boolean knowsGoodSite, int boldness, int intelligence, int attachment, double tenureDays,
                         float buriedGrief, boolean deadlyCold) {
            return new Inputs(emptyTrips, hungryDays, storeShrunk, bareGround, coldDays, coldTrips,
                    homeDanger, patchouliLeader, weightedDeaths, populationWithRecent, homelessShare, huntFails,
                    crowded, famineDays, shortDays, failDays, denLeaking, denDestroyed,
                    storeDays, warmDen, hasNewbornOrEgg, winter, winterPasses, sickOrHurtCount, householdSize, stray,
                    settledCooldown, knowsGoodSite, boldness, intelligence, attachment, tenureDays, buriedGrief, deadlyCold);
        }

        static Inputs household(float emptyTrips, float hungryDays, float storeShrunk, float bareGround,
                                float coldDays, float coldTrips, float homeDanger, boolean patchouliLeader,
                                float weightedDeaths, int populationWithRecent, boolean denLeaking, boolean denDestroyed,
                                float storeDays, boolean warmDen, boolean hasNewbornOrEgg, boolean winter, boolean winterPasses,
                                int sickOrHurtCount, int householdSize, boolean stray, boolean settledCooldown,
                                boolean knowsGoodSite, int boldness, int intelligence, int attachment, double tenureDays) {
            return of(emptyTrips, hungryDays, storeShrunk, bareGround, coldDays, coldTrips, homeDanger, patchouliLeader,
                    weightedDeaths, populationWithRecent, 0f, 0, false, 0, 0, 0, denLeaking, denDestroyed,
                    storeDays, warmDen, hasNewbornOrEgg, winter, winterPasses, sickOrHurtCount, householdSize, stray,
                    settledCooldown, knowsGoodSite, boldness, intelligence, attachment, tenureDays);
        }
    }

    record Score(
            float deaths,
            float famine,
            float predators,
            float homeless,
            float wornOut,
            float crowded,
            float emptyTrips,
            float hunger,
            float storeLoss,
            float bareGround,
            float cold,
            float leaking,
            float hold,
            float threshold,
            float total,
            boolean leave,
            String blockedReason,
            int recentDeaths,
            String main,
            float storeDays,
            boolean warmDen,
            boolean winter,
            boolean winterPasses
    ) {
        String text() {
            return String.format(Locale.ROOT,
                    "total %.2f/%.2f (hold %.2f) empty %.2f hunger %.2f famine %.2f store %.2f bare %.2f cold %.2f predators %.2f deaths %.2f (%d) leaking %.2f homeless %.2f worn_out %.2f crowded %.2f store_days=%.2f warm=%s winter=%s passes=%s%s",
                    total, threshold, hold, emptyTrips, hunger, famine, storeLoss, bareGround, cold, predators, deaths,
                    recentDeaths, leaking, homeless, wornOut, crowded, storeDays, warmDen, winter, winterPasses,
                    blockedReason.isEmpty() ? "" : " blocked=" + blockedReason);
        }
    }

    static Score evaluate(Inputs in, int recentDeaths) {
        int boldness = Math.clamp(in.boldness(), 0, 100);
        int intel = Math.clamp(in.intelligence(), 0, 100);
        int attach = Math.clamp(in.attachment(), 0, 100);
        float cleverNorm = intel / 100f;
        float attachNorm = attach / 100f;
        float sickShare = in.householdSize() <= 0 ? 0f : Math.min(1f, Math.max(0, in.sickOrHurtCount()) / (float) in.householdSize());

        float deaths = Math.min(2.2f, Math.max(0f, in.weightedDeaths()) / Math.max(1.5f, 0.35f * Math.max(1, in.populationWithRecent()))
                + Math.max(0f, in.buriedGrief()));
        float famine = (in.famineDays() >= 2 || in.famineDays() >= 1 && in.failDays() >= 2) ? 1.0f
                : in.famineDays() == 1 ? 0.5f
                : in.shortDays() >= 3 ? 0.3f : 0f;
        float emptyTrips = Math.min(0.65f, Math.max(0f, in.emptyTrips()) * (0.14f + 0.06f * cleverNorm));
        float hunger = Math.min(0.70f, Math.max(0f, in.hungryDays()) * 0.45f);
        // Combine lived hunger and daily famine checks without double counting.
        float foodShort = Math.max(hunger, famine);
        float storeLoss = 0.35f * Math.clamp(in.storeShrunk(), 0f, 1f);
        float bareGround = Math.min(0.60f, Math.clamp(in.bareGround(), 0f, 1f) * (0.45f + 0.20f * cleverNorm));
        float cold = Math.min(1.15f,
                Math.max(0f, in.coldDays()) * (0.65f + 0.30f * cleverNorm)
                + Math.max(0f, in.coldTrips()) * (0.26f + 0.08f * cleverNorm));
        float predators = 0.75f * Math.clamp(in.homeDanger(), 0f, 1f);
        if (in.patchouliLeader()) predators *= 1.3f;
        float leaking = in.denLeaking() ? 0.35f : 0f;
        float homeless = in.settledCooldown() ? 0f
                : in.denDestroyed() ? 0.45f
                : 0.40f * Math.clamp((in.homelessShare() - 0.25f) / 0.5f, 0f, 1f);
        float wornOut = in.huntFails() >= 3 ? 0.4f : in.huntFails() == 2 ? 0.2f : 0f;
        float crowded = in.crowded() ? 0.2f : 0f;

        // When home ground is bare or bitingly cold and a richer/warmer spot is remembered, stored food becomes travel
        // rations and moving is no longer a leap into the dark. Unreachable piles while members are actively starving
        // lose hold proportionally so a full granary nobody can eat from never pins a starving household in place.
        boolean knownRichEscape = in.knowsGoodSite() && (in.bareGround() >= 0.45f || in.coldDays() >= 0.35f);
        float hungerRelief = Math.clamp(1f - hunger / 0.35f, 0f, 1f);
        float storeHold = Math.min(0.55f, Math.max(0f, in.storeDays()) * 0.22f)
                * (knownRichEscape ? 0.35f : 1f) * hungerRelief;
        // A warm den only helps hold out against lasting cold when stores exceed roughly a day's surplus.
        float warmDenHold = in.warmDen() && in.winter()
                ? 0.25f * Math.clamp((in.storeDays() - 0.7f) / 1.0f, 0f, 1f) * hungerRelief : 0f;
        // Only a winter that will really pass earns the "wait for spring" hold; permanent cold ground does not.
        float winterHold = in.winter() && in.winterPasses() ? 0.55f : 0f;
        float newbornHold = in.hasNewbornOrEgg() ? 0.35f : 0f;
        float sickHold = 0.30f * sickShare;
        float attachHold = in.stray() ? 0f : 0.10f + 0.22f * attachNorm + 0.05f * (float) Math.min(3.0, Math.max(0.0, in.tenureDays()));
        float hold = storeHold + warmDenHold + winterHold + newbornHold + sickHold + attachHold;

        // Clever and bold leave earlier; attached and timid stay later.
        float base = (in.stray() ? 0.78f : 1.0f) - (knownRichEscape ? 0.18f : 0f);
        float threshold = Math.clamp(base - (boldness - 50) / 250f - (intel - 50) / 400f
                + (in.stray() ? 0f : (attach - 50) / 333f), 0.55f, 1.55f);
        String blocked = in.settledCooldown() ? "settled" : "";

        float push = deaths + emptyTrips + foodShort + storeLoss + bareGround + cold + predators + leaking + homeless + wornOut + crowded;
        float total = Math.max(0f, push - hold);
        String main = mainReason(deaths, famine, predators, homeless, wornOut, crowded, emptyTrips, hunger, storeLoss, bareGround, cold, leaking);
        if (blocked.isEmpty() && in.buriedGrief() > 0f && "deaths".equals(main) && famine < 0.8f && predators < 0.5f) {
            if (in.deadlyCold()) blocked = "deadly_cold";
            else if (in.hasNewbornOrEgg()) blocked = "newborn";
        }
        boolean leave = blocked.isEmpty() && total >= threshold;
        return new Score(deaths, famine, predators, homeless, wornOut, crowded, emptyTrips, hunger, storeLoss, bareGround, cold, leaking,
                hold, threshold, total, leave, blocked, recentDeaths, main,
                in.storeDays(), in.warmDen(), in.winter(), in.winterPasses());
    }

    private static String mainReason(float deaths, float famine, float predators, float homeless, float wornOut, float crowded,
                                     float emptyTrips, float hunger, float storeLoss, float bareGround, float cold, float leaking) {
        String best = "deaths";
        float value = deaths;
        if (famine > value) { best = "famine"; value = famine; }
        if (predators > value) { best = "predators"; value = predators; }
        if (cold > value) { best = "cold"; value = cold; }
        if (emptyTrips > value) { best = "empty_trips"; value = emptyTrips; }
        if (bareGround > value) { best = "bare_ground"; value = bareGround; }
        if (hunger > value) { best = "hunger"; value = hunger; }
        if (storeLoss > value) { best = "store_loss"; value = storeLoss; }
        if (leaking > value) { best = "leaking"; value = leaking; }
        if (homeless > value) { best = "homeless"; value = homeless; }
        if (wornOut > value) { best = "worn_out"; value = wornOut; }
        if (crowded > value) { best = "crowded"; }
        return best;
    }

    /** True when the departure cause is urgent enough to keep moving through the night even after leg changes. */
    static boolean nightUrgentCause(String departureCause, String legReason) {
        String why = departureCause != null && !departureCause.isEmpty() ? departureCause : legReason;
        return "deaths".equals(why) || "predators".equals(why);
    }

    /** Remaining dark ticks until morning (during a daytime storm darkening, a shorter bounded wait). */
    static long darknessTicks(long dayTimeMod24000) {
        return dayTimeMod24000 >= 12000L && dayTimeMod24000 < 23500L ? 23500L - dayTimeMod24000 : 6000L;
    }

    /**
     * Non-urgent departures wait for daylight only while the weakest body can comfortably outlast the remaining dark
     * plus morning travel margin (bold bodies set out sooner in the dark; timid ones wait longer for dawn).
     */
    static boolean waitsForDaylight(String cause, boolean night, double endureTicks, long ticksUntilDawn, int boldness) {
        if (!night || nightUrgentCause(cause, "")) return false;
        double bold = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double needed = Math.max(0.0, ticksUntilDawn) + 3500.0 + 2500.0 * bold;
        return endureTicks > needed;
    }

    /**
     * Decay an accumulated counter slowly over {@code deltaTicks} so a single bad day fades after a stretch of plenty
     * instead of haunting the household forever.
     */
    static float decayCounter(float current, long deltaTicks, float perDay) {
        if (current <= 0f || deltaTicks <= 0L) return Math.max(0f, current);
        return Math.max(0f, current - perDay * (deltaTicks / 24000f));
    }

    /** True when a searched site actually carries food and clears the minimum household quality floor. */
    static boolean viableHouseholdSite(int grassCount, double score) {
        return grassCount >= MIN_SITE_GRASS && score >= MIN_SITE_SCORE;
    }

    /** Higher is better for picking a migration destination; returns -Infinity when the ground cannot shelter the household. */
    static double siteScore(int grassCount, boolean hasWater, boolean hasCover, double threatDist,
                            double originDist, boolean known, boolean nestable) {
        return siteScore(grassCount, hasWater, hasCover, threatDist, originDist, known, nestable, false, 0.0);
    }

    /** Scores destination quality including felt warmth relative to the origin (no far-biome peeking). */
    static double siteScore(int grassCount, boolean hasWater, boolean hasCover, double threatDist,
                            double originDist, boolean known, boolean nestable, boolean siteCold, double tempDelta) {
        if (!nestable) return Double.NEGATIVE_INFINITY;
        double grass = Math.min(50.0, Math.max(0, grassCount) * 3.0);
        double water = hasWater ? 10.0 : 0.0;
        double cover = hasCover ? 20.0 : 0.0;
        double memory = known ? 25.0 : 0.0;
        double safety = Double.isFinite(threatDist) ? (threatDist < MIN_THREAT_GAP ? -40.0 : threatDist >= 40.0 ? 10.0 : 0.0) : 0.0;
        double warmth = tempDelta >= 0.35 ? 20.0 : (siteCold && tempDelta <= 0.1 && grassCount < 10 ? -25.0 : 0.0);
        double travel = -0.15 * Math.max(0.0, originDist);
        return grass + water + cover + memory + safety + warmth + travel;
    }

    /**
     * Minimum score accepted while scouting into unknown ground: choosy at first, more willing to settle the longer
     * the road and the hungrier the travellers.
     */
    static double acceptThreshold(double distanceWalked, double hunger01) {
        double distDrop = Math.min(25.0, Math.max(0.0, distanceWalked) / 64.0 * 25.0);
        double hungerDrop = Math.min(25.0, Math.clamp(hunger01, 0.0, 1.0) * 25.0);
        return Math.max(10.0, 45.0 - distDrop - hungerDrop);
    }

    /**
     * Heading away from a hunter, grazed-bare origin, and/or harsh cold turnback direction.
     * Weights escape from the hunter strongest while steering away from cold and bare ground.
     */
    static double escapeAngle(double fromX, double fromZ, Double threatX, Double threatZ,
                              Double bareX, Double bareZ, Double coldX, Double coldZ, double fallbackAngle) {
        double vx = 0, vz = 0;
        if (threatX != null && threatZ != null) {
            double dx = fromX - threatX, dz = fromZ - threatZ;
            double len = Math.hypot(dx, dz);
            if (len > 1e-4) {
                vx += (dx / len) * 1.4;
                vz += (dz / len) * 1.4;
            }
        }
        if (bareX != null && bareZ != null) {
            double dx = fromX - bareX, dz = fromZ - bareZ;
            double len = Math.hypot(dx, dz);
            if (len > 1e-4) {
                vx += dx / len;
                vz += dz / len;
            }
        }
        if (coldX != null && coldZ != null) {
            double dx = fromX - coldX, dz = fromZ - coldZ;
            double len = Math.hypot(dx, dz);
            if (len > 1e-4) {
                vx += (dx / len) * 1.1;
                vz += (dz / len) * 1.1;
            }
        }
        return Math.hypot(vx, vz) > 1e-4 ? Math.atan2(vz, vx) : fallbackAngle;
    }

    static double escapeAngle(double fromX, double fromZ, Double threatX, Double threatZ,
                              Double bareX, Double bareZ, double fallbackAngle) {
        return escapeAngle(fromX, fromZ, threatX, threatZ, bareX, bareZ, null, null, fallbackAngle);
    }

    /**
     * How strongly a hungry migrant's empty-ground forage search leans toward the chosen {@code migrateTo}:
     * 0 when no destination, already within {@value #FORAGE_LEAN_RADIUS} blocks, or fed ({@code nutrition >= seekThreshold});
     * grows continuously toward 1 as {@code nutrition} drops to 0.
     */
    static double forageLeanWeight(boolean hasTarget, double distSq, float nutrition, float seekThreshold) {
        if (!hasTarget || distSq <= FORAGE_LEAN_RADIUS * FORAGE_LEAN_RADIUS || seekThreshold <= 0f) return 0.0;
        return Math.clamp((seekThreshold - nutrition) / seekThreshold, 0.0, 1.0);
    }

    /**
     * Whether sweep leg {@code attempt} of {@code attempts} aims toward the migration destination.
     * At {@code leanWeight <= 0}, returns false; at {@code >= 1}, every attempt aims toward it.
     */
    static boolean forageLeanAttempt(int attempt, int attempts, double leanWeight) {
        if (attempts <= 0 || attempt < 0 || attempt >= attempts) return false;
        double w = Math.clamp(leanWeight, 0.0, 1.0);
        if (w <= 0.0) return false;
        if (w >= 1.0) return true;
        int leanCount = Math.max(1, (int) Math.round(attempts * w));
        return attempt < leanCount;
    }

    /**
     * Cost of choosing a sweep candidate while {@code migrateTo} is set (lower is better). Moving closer to the
     * destination lowers the cost more the hungrier the body is; already-searched bare ground is strongly penalized.
     */
    static double migrateSweepCost(double hereDist, double candidateDist, boolean rememberedBare, double leanWeight) {
        double w = Math.clamp(leanWeight, 0.0, 1.0);
        double delta = candidateDist - hereDist;
        return delta * w + (rememberedBare ? BARE_SWEEP_PENALTY : 0.0);
    }

    /**
     * Regroup pull reduced by any living danger perceived in sight or remembered along the way / near the regroup point.
     * Guarantees a perceived living danger outweighs regrouping numerically as well as by tier.
     */
    static double regroupWant(double base, boolean hasDanger, boolean perceived, boolean onWay,
                              double dangerDistToBody, double dangerDistToDest, boolean predator, int fear) {
        if (!hasDanger) return base;
        double penalty = 0.0;
        double livePull = perceived ? DangerMath.liveDangerPull(predator, fear, dangerDistToBody) : 0.0;
        if (onWay || dangerDistToDest <= 14.0) {
            double destFactor = Math.clamp(1.0 - Math.max(0.0, dangerDistToDest - 6.0) / 14.0, 0.35, 1.0);
            penalty += predator ? 85.0 * Math.max(0.85, destFactor)
                    : Math.clamp(45.0 + Math.clamp(fear, 0, 100) * 0.45, 45.0, 90.0) * destFactor;
        }
        if (perceived) {
            penalty = Math.max(penalty, Math.max(0.0, base - (livePull - 1.0)));
            double prox = Math.clamp(1.0 - Math.max(0.0, dangerDistToBody - 4.0) / 20.0, 0.0, 1.0);
            penalty += (predator ? 40.0 : 20.0) * prox;
        }
        return Math.max(0.0, base - penalty);
    }

    private MigrationBalance() {}
}

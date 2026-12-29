package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.perception.DangerMath;
import java.util.Locale;

/**
 * Pure household migration balance and destination-scoring rules shared by families, lone individuals, strays and
 * settlements (zero Minecraft imports).
 */
final class MigrationBalance {
    /** A baby younger than this (half a quarter-day: 5 minutes) counts as a newborn holding the family in place. */
    static final long NEWBORN_TICKS = 6000;
    /** Minimum walking reserves to voluntarily start a journey; weaker bodies are too weak to migrate safely. */
    static final float MIN_START_NUTRITION = 8f, MIN_START_ENERGY = 10f, MIN_START_HEALTH_RATIO = 0.2f;
    /** Minimum horizontal gap from a remembered hunter or abandoned bare site when picking a new home. */
    static final double MIN_THREAT_GAP = 24.0;
    /** Below this distance walked on scouting legs, families keep higher standards before settling on unknown ground. */
    /** Minimum horizontal distance from {@code migrateTo} before a hungry migrant's sweep leans toward it. */
    static final double FORAGE_LEAN_RADIUS = 8.0;
    /** Penalty added to sweep candidates inside ground this body already scanned and found empty. */
    private static final double BARE_SWEEP_PENALTY = 128.0;

    static final double SCOUT_MIN_SETTLE_DIST = 24.0;
    /** Minimum habitat quality and edible plants required before a household voluntarily settles on a searched site. */
    static final double MIN_SITE_SCORE = 10.0;
    static final int MIN_SITE_GRASS = 2;

    record Inputs(
            boolean settlementRules,
            // Push factors (lived experience)
            float emptyTrips,
            float hungryDays,
            float storeShrunk,
            float bareGround,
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
            // Hold factors (against leaving)
            float storeDays,
            boolean hasNewbornOrEgg,
            boolean winter,
            int sickOrHurtCount,
            int householdSize,
            boolean stray,
            boolean settledCooldown,
            boolean tooWeakToWalk,
            boolean knowsGoodSite,
            // Decision-maker character (0..100) and tenure at the current den
            int boldness,
            int intelligence,
            int attachment,
            double tenureDays
    ) {
        static Inputs settlement(float weightedDeaths, int populationWithRecent, int famineDays, int shortDays, int failDays,
                                 float homeDanger, boolean patchouliLeader, float homelessShare, int huntFails,
                                 boolean crowded, boolean hasNewbornOrEgg, boolean winter, int sickOrHurtCount,
                                 int householdSize, boolean settledCooldown, boolean tooWeakToWalk,
                                 int boldness, int intelligence, int attachment, double tenureDays) {
            return new Inputs(true, 0, 0, 0, 0, homeDanger, patchouliLeader, weightedDeaths, populationWithRecent,
                    homelessShare, huntFails, crowded, famineDays, shortDays, failDays, false, false,
                    0, hasNewbornOrEgg, winter, sickOrHurtCount, householdSize, false, settledCooldown, tooWeakToWalk, false,
                    boldness, intelligence, attachment, tenureDays);
        }

        static Inputs household(float emptyTrips, float hungryDays, float storeShrunk, float bareGround,
                                float homeDanger, boolean patchouliLeader, float weightedDeaths,
                                int populationWithRecent, boolean denLeaking, boolean denDestroyed,
                                float storeDays, boolean hasNewbornOrEgg, boolean winter, int sickOrHurtCount,
                                int householdSize, boolean stray, boolean settledCooldown, boolean tooWeakToWalk,
                                boolean knowsGoodSite,
                                int boldness, int intelligence, int attachment, double tenureDays) {
            return new Inputs(false, emptyTrips, hungryDays, storeShrunk, bareGround, homeDanger, patchouliLeader,
                    weightedDeaths, populationWithRecent, 0, 0, false, 0, 0, 0, denLeaking, denDestroyed,
                    storeDays, hasNewbornOrEgg, winter, sickOrHurtCount, householdSize, stray, settledCooldown,
                    tooWeakToWalk, knowsGoodSite, boldness, intelligence, attachment, tenureDays);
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
            float leaking,
            float hold,
            float threshold,
            float total,
            boolean leave,
            String blockedReason,
            int recentDeaths,
            String main
    ) {
        String text() {
            if (emptyTrips > 0 || hunger > 0 || storeLoss > 0 || bareGround > 0 || leaking > 0) {
                return String.format(Locale.ROOT,
                        "total %.2f/%.2f (hold %.2f) empty %.2f hunger %.2f store %.2f bare %.2f predators %.2f deaths %.2f (%d) leaking %.2f homeless %.2f%s",
                        total, threshold, hold, emptyTrips, hunger, storeLoss, bareGround, predators, deaths, recentDeaths, leaking, homeless,
                        blockedReason.isEmpty() ? "" : " blocked=" + blockedReason);
            }
            return String.format(Locale.ROOT,
                    "total %.2f/%.2f deaths %.2f (%d) famine %.2f predators %.2f homeless %.2f worn_out %.2f crowded %.2f",
                    total, threshold, deaths, recentDeaths, famine, predators, homeless, wornOut, crowded);
        }
    }

    static Score evaluate(Inputs in, int recentDeaths) {
        int boldness = Math.clamp(in.boldness(), 0, 100);
        int intel = Math.clamp(in.intelligence(), 0, 100);
        int attach = Math.clamp(in.attachment(), 0, 100);
        float cleverNorm = intel / 100f;
        float attachNorm = attach / 100f;
        float sickShare = in.householdSize() <= 0 ? 0f : Math.min(1f, Math.max(0, in.sickOrHurtCount()) / (float) in.householdSize());

        float deaths;
        float famine = 0f;
        float predators;
        float homeless;
        float wornOut = 0f;
        float crowded = 0f;
        float emptyTrips = 0f;
        float hunger = 0f;
        float storeLoss = 0f;
        float bareGround = 0f;
        float leaking = 0f;
        float hold;
        float threshold;
        String blocked = "";

        if (in.settlementRules()) {
            deaths = Math.min(1.2f, Math.max(0f, in.weightedDeaths()) / Math.max(3f, 0.3f * Math.max(1, in.populationWithRecent())));
            if (in.famineDays() >= 2 || in.famineDays() >= 1 && in.failDays() >= 2) famine = 1f;
            else if (in.famineDays() == 1) famine = 0.5f;
            else if (in.shortDays() >= 3) famine = 0.3f;
            predators = 0.7f * Math.clamp(in.homeDanger(), 0f, 1f);
            if (in.patchouliLeader()) predators *= 1.5f;
            homeless = in.settledCooldown() ? 0f : 0.4f * Math.clamp((in.homelessShare() - 0.25f) / 0.5f, 0f, 1f);
            wornOut = in.huntFails() >= 3 ? 0.4f : in.huntFails() == 2 ? 0.2f : 0f;
            crowded = in.crowded() ? 0.2f : 0f;
            // Settlements keep main's exact rule: push >= 1.0 + (boldness - 50) / 250, no holds, no too_weak block.
            hold = 0f;
            threshold = 1.0f + (boldness - 50) / 250f;
            if (in.settledCooldown()) blocked = "settled";
            else if (in.winter()) blocked = "winter";
        } else {
            emptyTrips = Math.min(0.65f, Math.max(0f, in.emptyTrips()) * (0.14f + 0.06f * cleverNorm));
            hunger = Math.min(0.70f, Math.max(0f, in.hungryDays()) * 0.45f);
            storeLoss = 0.35f * Math.clamp(in.storeShrunk(), 0f, 1f);
            bareGround = Math.min(0.60f, Math.clamp(in.bareGround(), 0f, 1f) * (0.45f + 0.20f * cleverNorm));
            predators = 0.75f * Math.clamp(in.homeDanger(), 0f, 1f);
            if (in.patchouliLeader()) predators *= 1.3f;
            deaths = Math.min(1.2f, Math.max(0f, in.weightedDeaths()) / Math.max(1.5f, 0.5f * Math.max(1, in.populationWithRecent())));
            leaking = in.denLeaking() ? 0.35f : 0f;
            homeless = in.denDestroyed() ? 0.45f : 0f;
            famine = in.famineDays() >= 2 ? 0.5f : 0f;

            // When home ground is already known bare and a richer meadow is remembered, stored food becomes travel
            // rations and moving is no longer a leap into the dark.
            boolean knownRichEscape = in.knowsGoodSite() && in.bareGround() >= 0.45f;
            float storeHold = Math.min(0.55f, Math.max(0f, in.storeDays()) * 0.22f) * (knownRichEscape ? 0.35f : 1f);
            float newbornHold = in.hasNewbornOrEgg() ? 0.35f : 0f;
            float winterHold = in.winter() ? 0.55f : 0f;
            float sickHold = 0.30f * sickShare;
            float attachHold = in.stray() ? 0f : 0.10f + 0.22f * attachNorm + 0.05f * (float) Math.min(3.0, Math.max(0.0, in.tenureDays()));
            hold = storeHold + newbornHold + winterHold + sickHold + attachHold;

            float base = (in.stray() ? 0.78f : 1.0f) - (knownRichEscape ? 0.18f : 0f);
            threshold = Math.clamp(base - (boldness - 50) / 250f - (intel - 50) / 400f
                    + (in.stray() ? 0f : (attach - 50) / 333f), 0.55f, 1.55f);
            if (in.settledCooldown()) blocked = "settled";
            else if (in.tooWeakToWalk()) blocked = "too_weak";
        }

        float push = deaths + famine + predators + homeless + wornOut + crowded + emptyTrips + hunger + storeLoss + bareGround + leaking;
        float total = Math.max(0f, push - hold);
        boolean leave = blocked.isEmpty() && total >= threshold;
        String main = mainReason(deaths, famine, predators, homeless, wornOut, crowded, emptyTrips, hunger, storeLoss, bareGround, leaking);
        return new Score(deaths, famine, predators, homeless, wornOut, crowded, emptyTrips, hunger, storeLoss, bareGround, leaking,
                hold, threshold, total, leave, blocked, recentDeaths, main);
    }

    private static String mainReason(float deaths, float famine, float predators, float homeless, float wornOut, float crowded,
                                     float emptyTrips, float hunger, float storeLoss, float bareGround, float leaking) {
        String best = "deaths";
        float value = deaths;
        if (famine > value) { best = "famine"; value = famine; }
        if (predators > value) { best = "predators"; value = predators; }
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

    /** True when the body is still able to begin a walk (not dying or completely spent). */
    static boolean fitToStart(float nutrition, float energy, float healthRatio) {
        return nutrition >= MIN_START_NUTRITION && energy >= MIN_START_ENERGY && healthRatio >= MIN_START_HEALTH_RATIO;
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
        if (!nestable) return Double.NEGATIVE_INFINITY;
        double grass = Math.min(50.0, Math.max(0, grassCount) * 3.0);
        double water = hasWater ? 10.0 : 0.0;
        double cover = hasCover ? 20.0 : 0.0;
        double memory = known ? 25.0 : 0.0;
        double safety = Double.isFinite(threatDist) ? (threatDist < MIN_THREAT_GAP ? -40.0 : threatDist >= 40.0 ? 10.0 : 0.0) : 0.0;
        double travel = -0.15 * Math.max(0.0, originDist);
        return grass + water + cover + memory + safety + travel;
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
     * Heading away from a hunter and/or grazed-bare origin. If both exist, weights escape from the hunter stronger
     * while still steering away from bare ground.
     */
    static double escapeAngle(double fromX, double fromZ, Double threatX, Double threatZ,
                              Double bareX, Double bareZ, double fallbackAngle) {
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
        return Math.hypot(vx, vz) > 1e-4 ? Math.atan2(vz, vx) : fallbackAngle;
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

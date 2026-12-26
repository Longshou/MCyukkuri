package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.social.PeerDefense;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.function.Predicate;

/**
 * Pure decisions for a predator's hunt: how it answers a blow (shake it off with a hunting face, or break off to recover),
 * where it recovers after breaking off, and how it handles prey last perceived under a roof. No Minecraft types.
 */
final class PredatorHuntChoice {
    private PredatorHuntChoice() {}

    /** What a predator does after taking a blow while hunting or defending. */
    enum StruckOutcome { SHAKE_OFF, BREAK_OFF }

    /** Where a predator that broke off after a blow settles to recover and lick its wound. */
    enum RecoveryPlan { GO_HOME, PERCH_LICK, GROUND_LICK }

    /** How a predator responds when its prey was last perceived under a solid roof. */
    enum RoofTactic { FLY_IN, LAND_WALK_IN, WAIT_PERCH, OTHER_PREY, GIVE_UP }

    /** Geometry of the best perceived opening into a roofed area. */
    record RoofOpening(double openWidth, double openHeight, boolean flyInClear, boolean walkInClear) {
        static final RoofOpening NONE = new RoofOpening(0, 0, false, false);
    }

    /** Perceived state when choosing a roof tactic. {@code hunger} is 0 (full/unhurried) to 1 (starving). */
    record RoofContext(double hunger, int cleverness, int patience, double energy,
                       RoofOpening opening, int seenInside, int armedInside,
                       boolean hasPerch, boolean hasOtherPrey, boolean tired) {}

    /** Hunger normalized to 0..1 below {@code huntLine}: 0 at or above the hunt line, 1 at zero nutrition. */
    static double hungerShare(double nutrition, double huntLine) {
        if (huntLine <= 0) return 0;
        return Math.clamp((huntLine - nutrition) / huntLine, 0, 1);
    }

    /**
     * After taking a blow: either shake it off and press on with a hunting face, or break off to recover.
     * Driven by boldness, wound/burns/health, hunger, and the shared {@link PeerDefense#standsUpTo} verdict.
     */
    static StruckOutcome afterBlow(int boldness, double healthRatio, int wound, int burns,
                                   double nutrition, double huntLine, boolean standsUp) {
        if (!standsUp || burns > 0 || healthRatio <= PeerDefense.FLEE_HEALTH) return StruckOutcome.BREAK_OFF;
        double resolve = Math.clamp(boldness, 0, 100) * .65 + hungerShare(nutrition, huntLine) * 35;
        double pressure = Math.max(0, wound) * 26 + (1 - Math.clamp(healthRatio, 0, 1)) * 60;
        return resolve >= pressure ? StruckOutcome.SHAKE_OFF : StruckOutcome.BREAK_OFF;
    }

    /**
     * Recovery duration (ticks) after breaking off: 160..600 ticks (~8..30 s). Longer when hurt more or timid,
     * shorter when very hungry or bold.
     */
    static int breakOffTicks(int boldness, int wound, double healthRatio, double nutrition, double huntLine) {
        double hurt = Math.clamp((1 - Math.clamp(healthRatio, 0, 1)) * 1.1 + Math.max(0, wound) * .2, 0, 1);
        double timid = 1 - Math.clamp(boldness, 0, 100) / 100.0;
        double calmNeed = 1 - hungerShare(nutrition, huntLine);
        double share = Math.clamp(.50 * hurt + .30 * timid + .20 * calmNeed, 0, 1);
        return 160 + (int) Math.round(440 * share);
    }

    /**
     * Where a predator that broke off settles to recover: badly hurt bodies with a reachable nest go home;
     * otherwise a nearby branch perch lets it sit up and lick its wound; else it rests on the ground.
     */
    static RecoveryPlan pickRecovery(boolean hasHome, boolean canFlyHome, boolean hasPerch,
                                     boolean wounded, double healthRatio, int wound, int boldness) {
        boolean badlyHurt = healthRatio < .70 || wound >= 2 || (wounded && boldness < 35);
        if (hasHome && canFlyHome && badlyHurt) return RecoveryPlan.GO_HOME;
        if (hasPerch) return RecoveryPlan.PERCH_LICK;
        if (hasHome && canFlyHome) return RecoveryPlan.GO_HOME;
        return RecoveryPlan.GROUND_LICK;
    }

    /** Wound-licking pause (ticks) while resting after a blow: 80..200 ticks (~4..10 s). */
    static int woundLickTicks(int wound, double healthRatio, int selfControl) {
        double hurt = Math.clamp((1 - Math.clamp(healthRatio, 0, 1)) + Math.max(0, wound) * .2, 0, 1);
        double patience = Temperament.ramp(selfControl, 20, 85);
        return 80 + (int) Math.round(120 * Math.clamp(.7 * hurt + .3 * patience, 0, 1));
    }

    /**
     * Utility score for one roof tactic under perceived context; infeasible tactics return {@link Double#NEGATIVE_INFINITY}.
     * Depends on hunger, cleverness, patience, opening size, whether someone armed is seen inside, and whether another prey is visible.
     */
    static double roofScore(RoofTactic tactic, RoofContext ctx) {
        double hunger = Math.clamp(ctx.hunger, 0, 1);
        double clever = Math.clamp(ctx.cleverness, 0, 100) / 100.0;
        double patience = Math.clamp(ctx.patience, 0, 100) / 100.0;
        var open = ctx.opening;
        boolean tightGap = !open.flyInClear && open.walkInClear;
        double gapRoom = Math.clamp((open.openWidth - 1) / 3.0, 0, 1) * .5 + Math.clamp((open.openHeight - 1) / 2.0, 0, 1) * .5;
        double defenderRisk = ctx.armedInside * 32;
        double crowdRisk = Math.max(0, ctx.seenInside - 1) * 6;
        return switch (tactic) {
            case FLY_IN -> !open.flyInClear || ctx.tired ? Double.NEGATIVE_INFINITY
                    : 48 + 26 * hunger + 20 * gapRoom - defenderRisk - crowdRisk - 10 * (1 - clever) * (1 - gapRoom);
            case LAND_WALK_IN -> !open.walkInClear ? Double.NEGATIVE_INFINITY
                    : 38 + 30 * hunger + 20 * clever + (tightGap ? 18 : -8) - defenderRisk * 1.1 - crowdRisk;
            case WAIT_PERCH -> !ctx.hasPerch || ctx.tired ? Double.NEGATIVE_INFINITY
                    : 26 + 34 * patience + 18 * clever + (ctx.armedInside > 0 ? 14 : 0) + (tightGap ? 10 : 0) + 8 * hunger;
            case OTHER_PREY -> !ctx.hasOtherPrey ? Double.NEGATIVE_INFINITY
                    : 34 + 22 * clever + 14 * (1 - hunger) + (ctx.armedInside > 0 ? 22 : 0) + (!open.flyInClear ? 16 : 0)
                    + (open.openWidth <= 0 ? 20 : 0);
            case GIVE_UP -> 22 + (ctx.tired ? 45 : 0) + 22 * (1 - hunger) + 18 * (1 - patience)
                    + (ctx.armedInside > 0 && !ctx.hasOtherPrey ? 14 : 0)
                    + (!open.flyInClear && !open.walkInClear ? 18 : 0);
        };
    }

    /** Chooses the highest-scoring non-excluded roof tactic; falls back to {@link RoofTactic#GIVE_UP}. */
    static RoofTactic chooseRoofTactic(RoofContext ctx, Predicate<RoofTactic> excluded) {
        RoofTactic best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (RoofTactic tactic : RoofTactic.values()) {
            if (excluded != null && excluded.test(tactic)) continue;
            double score = roofScore(tactic, ctx);
            if (score > bestScore) {
                bestScore = score;
                best = tactic;
            }
        }
        return best == null || bestScore == Double.NEGATIVE_INFINITY ? RoofTactic.GIVE_UP : best;
    }

    /** How long (ticks) a predator waits on a perch watching a roof opening: 200..700 ticks (~10..35 s). */
    static int waitPerchTicks(int patience, double hunger, double energy) {
        double pat = Math.clamp(patience, 0, 100) / 100.0;
        double fit = Math.clamp(energy / 100.0, .35, 1.0);
        return (int) Math.round((200 + 360 * pat + 140 * Math.clamp(hunger, 0, 1)) * fit);
    }
}

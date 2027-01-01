package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance;
import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure weighing rules for bandit gang targets (den piles, player bowls, owned fields),
 * member-by-member breakup under player answers, and loner join/leave decisions.
 * Zero Minecraft imports so every trade-off is pinned by unit tests.
 */
public final class BanditMath {
    public static final float SCOUT_HUNGRY = 45f;
    public static final float GANG_HUNGRY = 55f;
    public static final int MAX_BAND_SIZE = 6;
    public static final double JOIN_THRESHOLD = 0.34;
    public static final double LEAVE_THRESHOLD = 0.68;
    public static final double STAY_FOR_FOOD_THRESHOLD = 0.35;

    private BanditMath() {}

    public enum TargetKind {
        DEN_PILE(0.08),
        BOWL(0.14),
        FIELD(0.05);

        public final double appeal;
        TargetKind(double appeal) { this.appeal = appeal; }
    }

    public record TargetInputs(
            TargetKind kind,
            boolean seen,
            boolean smelled,
            boolean sealed,
            boolean hasFood,
            int foodCount,
            double distance,
            float nutrition,
            int boldness,
            int allies,
            int defenders,
            int countCap,
            boolean humanNear,
            double humanWariness
    ) {}

    public enum MemberChoice { HOLD, RETREAT, FLEE }

    public record BreakupInputs(
            int boldness,
            float nutrition,
            float healthRatio,
            int alliesSeen,
            int lossesSeen,
            boolean leaderShock,
            double threatStrength
    ) {}

    public record JoinInputs(
            boolean adult,
            boolean free,
            boolean abandonedPet,
            int friendliness,
            int selfControl,
            int boldness,
            float nutrition,
            int bandSize,
            int affinityToLeader,
            double warinessToLeader
    ) {}

    public record LeaveInputs(
            boolean isLeader,
            int friendliness,
            int selfControl,
            int boldness,
            float nutrition,
            int recentDefeats,
            int bandSize
    ) {}

    /**
     * Unified weighing for raiding a den pile, a player/yard food bowl, or an owned crop/melon/pumpkin field.
     * Returns a negative value when the target is ineligible (unperceived, empty, sealed, or too risky).
     */
    public static double raidScore(TargetInputs in) {
        if ((!in.seen() && !in.smelled()) || in.sealed() || !in.hasFood() || in.foodCount() <= 0) return -1.0;
        double timid = 1.0 - Math.clamp(in.boldness(), 0, 100) / 100.0;
        double nerve = EmptyNestBalance.raidNerve(timid, in.nutrition(), SCOUT_HUNGRY);
        if (EmptyNestBalance.raidTooRisky(Math.max(1, in.allies()), Math.max(0, in.defenders()), Math.max(1, in.countCap()), nerve)) {
            return -1.0;
        }
        double humanRisk = in.humanNear() ? Math.clamp(in.humanWariness(), 0.0, 1.0) : 0.0;
        if (humanRisk > nerve) return -1.0;

        double hunger = 1.0 - ramp(in.nutrition(), 15.0, GANG_HUNGRY + 10.0);
        double stock = ramp(in.foodCount(), 0.0, 4.0);
        double perceiveBonus = in.seen() ? 0.14 : 0.04;
        double distCost = 0.34 * ramp(in.distance(), 2.0, 18.0);
        double guardCost = 0.28 * humanRisk * (1.05 - nerve) + 0.08 * Math.min(in.defenders(), Math.max(1, in.countCap())) * (1.0 - nerve);
        double score = 0.22 + in.kind().appeal + perceiveBonus + 0.32 * hunger + 0.22 * stock - distCost - guardCost;
        return score > 0.0 ? score : -1.0;
    }

    /**
     * How one band member reacts to a threat, noise, blow, or seeing/hearing a mate (especially the leader)
     * struck or carried off. Each member evaluates its own courage, hunger, health, allies, and witnessed losses.
     */
    public static MemberChoice breakupDecision(BreakupInputs in) {
        double bold = Math.clamp(in.boldness(), 0, 100) / 100.0;
        double hunger = 1.0 - ramp(in.nutrition(), 15.0, 75.0);
        double health = Math.clamp(in.healthRatio(), 0.1, 1.0);
        double backing = 0.06 * Math.clamp(in.alliesSeen(), 0, 3);
        double morale = 0.55 * bold + 0.22 * hunger + 0.08 * health + backing;
        double pressure = Math.max(0.0, in.threatStrength())
                + 0.22 * Math.clamp(in.lossesSeen(), 0, 3)
                + (in.leaderShock() ? 0.30 : 0.0);
        if (pressure >= morale + 0.22) return MemberChoice.FLEE;
        if (pressure >= morale) return MemberChoice.RETREAT;
        return MemberChoice.HOLD;
    }

    /**
     * Whether a thrown piece of ground food lures this bandit away from its current raid target.
     * Hungrier or less bold members break off more readily than a fed boss already at a stocked target.
     */
    public static boolean distractedByFood(int boldness, float nutrition, double foodDistance, double targetDistance) {
        double hunger = 1.0 - ramp(nutrition, 15.0, 65.0);
        double caution = 1.0 - Math.clamp(boldness, 0, 100) / 100.0;
        double nearEdge = ramp(targetDistance - foodDistance, -4.0, 6.0);
        return 0.45 * hunger + 0.30 * caution + 0.35 * nearEdge >= 0.45;
    }

    private static double clampBold(int boldness) { return Math.clamp(boldness, 0, 100); }

    /** Score for a free adult loner (including a spoiled or abandoned pet) joining a nearby band. */
    public static double joinScore(JoinInputs in) {
        if (!in.adult() || !in.free() || in.bandSize() <= 0 || in.bandSize() >= MAX_BAND_SIZE) return 0.0;
        if (in.warinessToLeader() >= 0.65 || in.affinityToLeader() <= -20) return 0.0;
        double scoundrel = EmptyNestBalance.scoundrelScore(in.friendliness(), in.selfControl(), in.boldness());
        double hunger = 1.0 - ramp(in.nutrition(), 15.0, 70.0);
        double abandonedBonus = in.abandonedPet() ? 0.14 : 0.0;
        double bond = 0.14 * ramp(in.affinityToLeader(), -10.0, 30.0) - 0.16 * Math.clamp(in.warinessToLeader(), 0.0, 1.0);
        double room = in.bandSize() <= 3 ? 0.08 : -0.06 * (in.bandSize() - 3);
        return Math.max(0.0, 0.72 * scoundrel + 0.22 * hunger + abandonedBonus + bond + room);
    }

    public static boolean wantsToJoin(JoinInputs in) {
        return joinScore(in) >= JOIN_THRESHOLD;
    }

    /** Score for a current band member drifting away on its own numbers (reformed/well-fed/timid/defeated/alone). */
    public static double leaveScore(LeaveInputs in) {
        double scoundrel = EmptyNestBalance.scoundrelScore(in.friendliness(), in.selfControl(), in.boldness());
        double decent = 1.0 - scoundrel;
        double fed = ramp(in.nutrition(), 45.0, 85.0);
        double timid = 1.0 - clampBold(in.boldness()) / 100.0;
        double defeats = ramp(Math.max(0, in.recentDefeats()), 0.0, 3.0);
        double alone = in.bandSize() <= 1 ? 0.25 : 0.0;
        double leaderAnchor = in.isLeader() && in.bandSize() > 1 ? 0.18 : 0.0;
        return Math.max(0.0, 0.42 * decent + 0.22 * fed + 0.24 * defeats * (0.4 + 0.6 * timid) + alone - leaderAnchor);
    }

    public static boolean wantsToLeave(LeaveInputs in) {
        return leaveScore(in) >= LEAVE_THRESHOLD;
    }

    /**
     * Whether a hungry band member that sees or smells a raidable target outweighs moving camp right now.
     * Reuses the unified raid score and member hunger rather than holding the camp by a fixed delay.
     */
    public static boolean staysForFood(double bestRaidScore, float nutrition, boolean hasThreat) {
        if (hasThreat || bestRaidScore <= 0.0) return false;
        double hunger = 1.0 - ramp(nutrition, 15.0, GANG_HUNGRY + 10.0);
        return 0.65 * Math.clamp(bestRaidScore, 0.0, 1.0) + 0.35 * hunger >= STAY_FOR_FOOD_THRESHOLD;
    }

}

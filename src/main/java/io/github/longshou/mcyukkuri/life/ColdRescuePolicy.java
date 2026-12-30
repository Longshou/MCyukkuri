package io.github.longshou.mcyukkuri.life;

/**
 * Pure-Java weighing rules for rescuing a cold-stiffened child and calling for help when unable to carry it.
 * One continuous weighing covers parents, kin, friends, and strangers alike (no relation gates).
 * Contains no {@code net.minecraft.*} imports so every rule is unit-testable directly.
 */
public final class ColdRescuePolicy {
    /** Baseline reluctance subtracted from pull before costs (so indifferent strangers do not rescue). */
    public static final double BASE_RELUCTANCE = 14.0;
    /** Pull from relational bond (0..1), scaled so parents/mates strongly outrank strangers. */
    public static final double BOND_WEIGHT = 80.0;
    /** Pull from kindness/caring (0..1), weighted higher for strangers so kind strangers still rescue. */
    public static final double KIND_WEIGHT = 42.0;
    /** Nudge when someone actively called for help about this child. */
    public static final double CALL_BONUS = 10.0;
    /** Distance cost per block between helper and stiff child. */
    public static final double DIST_COST_PER_BLOCK = 1.4;
    /** Fear cost per point (0..100). */
    public static final double FEAR_COST_PER_POINT = 0.55;
    /** Own cold exposure share at which carrying/running back and forth stops for safety. */
    public static final double MAX_RESCUE_EXPOSURE = 0.90;
    /** Own cold exposure share at which a caller stops running for help and stays beside the child. */
    public static final double CALLER_GIVE_UP_EXPOSURE = 0.85;
    /** Own nutrition below which a body refuses to rescue a stiff child. */
    public static final float MIN_RESCUE_NUTRITION = 10.0f;
    /** Extra warmth search radius (blocks) beyond {@code TravelRange.NURSE_RADIUS} when rescuing. */
    public static final int RESCUE_WARM_RADIUS = 16;
    /** How far a helper or caller looks for a stiff child or someone to ask for help (blocks). */
    public static final double HELP_SEARCH_RANGE = 20.0;
    /** Extra range when a pet searches for its own owner first (blocks). */
    public static final double OWNER_SEARCH_RANGE = 24.0;
    /** Small familiarity floor when two non-kin share the same group/household. */
    public static final double SAME_GROUP_BOND = 0.25;
    /** Number of call-lead-wait rounds per candidate helper before moving to the next. */
    public static final int MAX_ROUNDS_PER_HELPER = 2;
    /** Max total helpers a caller approaches before giving up as refused. */
    public static final int MAX_HELPERS_TRIED = 3;

    private ColdRescuePolicy() {}

    /** Continuous inputs for one helper judging whether to rescue (or call for help for) a stiff child. */
    public record Input(
            double bond,
            double caring,
            boolean called,
            double ownExposureShare,
            float ownNutrition,
            int fear,
            double distance
    ) {}

    /** Combines relational bond strength (from {@code Bonds.bondStrength}) with shared-group familiarity. */
    public static double bondScore(double relationBond, boolean sameGroup) {
        double clamped = Math.clamp(relationBond, 0.0, 1.0);
        return sameGroup ? Math.max(clamped, SAME_GROUP_BOND) : clamped;
    }

    /** Cost from the helper's own cold exposure share (mild cold cheap, steep near stiffening). */
    public static double coldCost(double exposureShare) {
        double s = Math.max(0.0, exposureShare);
        if (s <= 0.25) return 0.0;
        if (s <= 0.65) return 45.0 * (s - 0.25); // 0 .. 18
        if (s < MAX_RESCUE_EXPOSURE) return 18.0 + 188.0 * (s - 0.65); // 18 .. 65
        return 120.0 + 100.0 * (s - MAX_RESCUE_EXPOSURE);
    }

    /** Cost from the helper's own hunger (well-fed free, hungry rising steeply near starving). */
    public static double hungerCost(float nutrition) {
        double n = Math.clamp(nutrition, 0.0, 100.0);
        if (n >= 55.0) return 0.0;
        if (n >= 25.0) return (55.0 - n) * (20.0 / 30.0); // 0 .. 20
        if (n >= MIN_RESCUE_NUTRITION) return 20.0 + (25.0 - n) * (40.0 / 15.0); // 20 .. 60
        return 90.0 + (MIN_RESCUE_NUTRITION - n) * 2.0;
    }

    /**
     * Net rescue willingness score: positive means willing to help, zero or negative means unwilling/unable safely.
     * Single continuous formula for parents, kin, friends, and strangers alike.
     */
    public static double weigh(Input in) {
        if (in.ownExposureShare() >= MAX_RESCUE_EXPOSURE || in.ownNutrition() < MIN_RESCUE_NUTRITION) {
            return -1.0;
        }
        double bond = Math.clamp(in.bond(), 0.0, 1.0);
        double caring = Math.clamp(in.caring(), 0.0, 1.0);
        double pull = BOND_WEIGHT * bond
                + KIND_WEIGHT * caring * (1.0 - 0.35 * bond)
                + (in.called() ? CALL_BONUS : 0.0);
        double cost = BASE_RELUCTANCE
                + coldCost(in.ownExposureShare())
                + hungerCost(in.ownNutrition())
                + FEAR_COST_PER_POINT * Math.clamp(in.fear(), 0, 100)
                + DIST_COST_PER_BLOCK * Math.max(0.0, in.distance());
        return pull - cost;
    }

    /** Convenience overload for direct arguments. */
    public static double weigh(double bond, double caring, boolean called, double ownExposureShare,
                               float ownNutrition, int fear, double distance) {
        return weigh(new Input(bond, caring, called, ownExposureShare, ownNutrition, fear, distance));
    }

    /** True when the weighing says this body wants to help (carry if able, or call for help if not). */
    public static boolean willing(Input in) {
        return weigh(in) > 0.0;
    }

    /** True when a body that cannot carry is willing and warm enough to run and call for help. */
    public static boolean wantsToCall(Input in) {
        return in.ownExposureShare() < CALLER_GIVE_UP_EXPOSURE && weigh(in) > 0.0;
    }

    /** Maps a positive rescue score to a {@code Drive} urgent desire in {@code [68..95]} (0 when unwilling). */
    public static double desire(double score) {
        if (score <= 0.0) return 0.0;
        return Math.clamp(68.0 + score * 0.45, 68.0, 95.0);
    }

    /** Maps a caller's willingness score to a {@code Drive} urgent desire in {@code [60..88]} (0 when unwilling). */
    public static double callDesire(double score) {
        if (score <= 0.0) return 0.0;
        return Math.clamp(60.0 + score * 0.40, 60.0, 88.0);
    }

    /**
     * Classifies a {@code ParentCarry.capacityProblem} refusal into whether calling for help is meaningful.
     * Dead/level/self problems are never callable; stage, too_big (weak/small), mouth_full, pregnant, occupied, etc. are.
     */
    public static boolean callableRefusal(String capacityProblem) {
        if (capacityProblem == null) return false;
        return switch (capacityProblem) {
            case "self", "dead", "level", "child_carrying", "child_boarded", "carrier_kind" -> false;
            default -> true;
        };
    }

    /** True when a caller must give up from its own cold and stay beside the stiff child instead. */
    public static boolean callerTooCold(double ownExposureShare) {
        return ownExposureShare >= CALLER_GIVE_UP_EXPOSURE;
    }

    /** Picks a helper ordering key: pet's own owner comes strictly first (0), then closer known helpers. */
    public static double helperRank(boolean isPetsOwner, double distance) {
        double d = Math.max(0.0, distance);
        return isPetsOwner ? -1000.0 + d : d;
    }
}

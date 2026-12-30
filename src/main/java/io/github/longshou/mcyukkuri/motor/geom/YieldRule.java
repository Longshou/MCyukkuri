package io.github.longshou.mcyukkuri.motor.geom;

/**
 * Who gives way when two walking bodies meet in a lane, as plain numbers: the cost of yielding is the walk to a passing place
 * plus how strongly the body keeps its line, and the lower cost yields. A body that keeps its line strongly (heavier, carrying a
 * child, urgent, bold, sure of itself) pays more; one with a place close behind pays less; one whose way back is a known dead end
 * pays the most.
 */
public final class YieldRule {
    /** How far behind a body a passing place is looked for (blocks), and the search spacing. */
    public static final double REACH = 12, STATION = .5;
    /** Blocks of walking one unit of {@link #score} is worth, and the cost difference inside which the lower id yields. */
    public static final double K = 2, DEAD_BAND = .25;
    /** How far (blocks) the body that gave up a walk may move and still count as keeping its place, at most: two small bodies need
     *  less (see {@link #refusalLifted}). */
    public static final double STAYED = 1.5;
    /** Max ticks one departing nest-mate yields to closer departing nest-mates in total before pushing on. */
    public static final int BED_EXIT_WAIT = 60;
    /** Ticks an urgent walker waits at a sleeper-blocked nest doorway before squeezing past (matching the hop wait). */
    public static final int BED_SQUEEZE_WAIT = 200;
    /** Ticks before an urgently blocked walker retries waking a wakeable sleeper that previously stayed put. */
    public static final int BED_RETRY_WAKE_WAIT = 400;

    private YieldRule() {}

    /** Positive: A keeps its line against B. Each term is a difference, so the score is antisymmetric. */
    public static double score(double massA, double massB, boolean carryingA, boolean carryingB, double urgencyA, double urgencyB,
                               int boldnessA, int boldnessB, double confidenceA, double confidenceB) {
        return Math.log(massA / massB)
                + .6 * (carryingA ? 1 : 0) - .6 * (carryingB ? 1 : 0)
                + .3 * (urgencyA - urgencyB)
                + .4 * (boldnessA - boldnessB) / 100.0
                + .3 * (confidenceA - confidenceB);
    }

    /**
     * The walk's cost: its length when a place was found; with none, an open way back (the clear run reached the search's end) costs
     * REACH + 4 and a way back that ends in a wall short of it 3 x REACH, so the body with the dead end behind it is never sent into it.
     */
    public static double walkCost(boolean found, double length, double clearRun) {
        if (found) return length;
        return clearRun >= REACH - STATION ? REACH + 4 : 3 * REACH;
    }

    /** A body's cost of yielding: the walk plus how strongly it keeps its line. */
    public static double cost(double walk, double keepScore) { return walk + K * keepScore; }

    public static boolean tie(double costA, double costB) { return Math.abs(costA - costB) < DEAD_BAND; }

    /** A yields when its cost is lower; inside the dead band the lower id yields. */
    public static boolean aYields(double costA, double costB, int idA, int idB) {
        return tie(costA, costB) ? idA < idB : costA < costB;
    }

    /**
     * The same decision when a body may be unable to yield at all (it keeps its place, is leashed or panicking): the one that can yields;
     * when both can, the lower cost does. Swapping the bodies swaps the answer, and with at least one able exactly one yields.
     */
    public static boolean aYields(boolean aCan, boolean bCan, double costA, double costB, int idA, int idB) {
        return aCan && (!bCan || aYields(costA, costB, idA, idB));
    }

    /**
     * A walk given up for a body is asked again only after a real change: that body is gone, dead or moved away from where it
     * stood: by more than {@code clearance}, the two bodies' widths together (the room it held is free, so the walk may pass now),
     * capped at {@link #STAYED}. Time alone never lifts it, and a walk to another place is not the refused one, so it goes without
     * lifting this.
     */
    public static boolean refusalLifted(boolean present, boolean alive, double moved, double clearance) {
        return !present || !alive || moved > Math.min(STAYED, clearance);
    }

    /** A waited-for yielder becomes an ordinary obstacle when it settles to watch or resumes its own walk after a veer. */
    public static boolean exemptFromDetour(boolean watching, boolean released) {
        return !watching && !released;
    }

    /** Strict total order for departing nest-mates: closer squared distance goes first, tie-broken by smaller entity id (acyclic). */
    public static boolean nestExitAhead(double blockerDistSq, int blockerId, double selfDistSq, int selfId) {
        int cmp = Double.compare(blockerDistSq, selfDistSq);
        return cmp < 0 || cmp == 0 && blockerId < selfId;
    }

    /**
     * Shared priority for departing nest-mates (any nest kind): life-threatening urgency (tier 2) outranks
     * physiological urgency (tier 1), which outranks ordinary departure (tier 0); among urgent exits, deeper
     * hunger weighs more than distance to the door, while ordinary and life-threat exits compare distance.
     */
    public static double nestExitPriority(int urgencyTier, double nutrition, double distSq) {
        double hunger = urgencyTier == 1 ? Math.clamp((30.0 - nutrition) / 30.0, 0.0, 1.0) * 2.0 : 0.0;
        return urgencyTier * 100.0 + hunger - Math.sqrt(Math.max(0.0, distSq)) * 0.5;
    }

    /** Strict, transitive total order for departing nest-mates: higher {@link #nestExitPriority} goes first; ties break by smaller id. */
    public static boolean nestExitAhead(int blockerTier, double blockerNutrition, double blockerDistSq, int blockerId,
                                        int selfTier, double selfNutrition, double selfDistSq, int selfId) {
        double b = nestExitPriority(blockerTier, blockerNutrition, blockerDistSq);
        double s = nestExitPriority(selfTier, selfNutrition, selfDistSq);
        int cmp = Double.compare(s, b);
        return cmp < 0 || cmp == 0 && blockerId < selfId;
    }

    /** True while a non-urgent departing nest-mate may wait for a mate ahead under the single shared exit-order cap. */
    public static boolean shouldWaitNestExitOrder(boolean urgent, long waitStarted, long now, boolean ahead) {
        return !urgent && ahead && (waitStarted < 0 || now - waitStarted < BED_EXIT_WAIT);
    }

    /** True once an urgent departing walker whose hop could not clear a sleeping doorway blocker may squeeze gently past it. */
    public static boolean shouldSqueezeBedExit(boolean urgent, long heldTicks, boolean birthInNest, boolean blockerSleeping) {
        return urgent && !birthInNest && blockerSleeping && heldTicks >= BED_SQUEEZE_WAIT;
    }

    /** True once an urgent departing walker pinned against an awake same-nest mate after hop failure may gently squeeze past it. */
    public static boolean shouldSqueezeAwakeNestMate(boolean urgent, long heldTicks, boolean birthInNest, boolean sameNest) {
        return urgent && !birthInNest && sameNest && heldTicks >= BED_SQUEEZE_WAIT;
    }

    /** True once a non-urgent departing walker whose doorway remained blocked past {@link #BED_EXIT_WAIT} may try a careful hop over. */
    public static boolean shouldHopOrdinaryNestExit(boolean urgent, long heldTicks, boolean birthInNest) {
        return !urgent && !birthInNest && heldTicks >= BED_EXIT_WAIT;
    }

    /**
     * A non-urgent nest exit given up for a doorway blocker reopens when the blocker is gone/dead/moved ({@code baseLifted}),
     * the actor left that nest ({@code !sameNest}), the actor's need grew urgent, the sleeper woke up, the sleeper became wakeable,
     * or a busy/newborn blocker became able to give way. Time alone never lifts it.
     */
    public static boolean nestExitRefusalLifted(boolean baseLifted, boolean sameNest, boolean urgentNow,
                                                boolean wasSleeping, boolean sleepingNow,
                                                boolean wasWakeable, boolean wakeableNow,
                                                boolean wasAble, boolean ableNow) {
        return !sameNest || baseLifted || urgentNow
                || wasSleeping && !sleepingNow
                || !wasWakeable && wakeableNow
                || !wasAble && ableNow;
    }

    /** True when a departing walker may attempt waking a wakeable doorway sleeper (urgent exits retry after {@link #BED_RETRY_WAKE_WAIT}). */
    public static boolean shouldRetryBedWake(boolean urgent, boolean birthInNest, boolean wakeable, long ticksSinceLastTry, int ordinaryRetryTicks) {
        if (birthInNest || !wakeable) return false;
        return ticksSinceLastTry >= (urgent ? BED_RETRY_WAKE_WAIT : ordinaryRetryTicks);
    }
}

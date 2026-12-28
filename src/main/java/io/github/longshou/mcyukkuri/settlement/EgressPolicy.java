package io.github.longshou.mcyukkuri.settlement;

/** Pure policy decisions for {@link EgressGoal}: when a trapped hungry body digs out, calls for help, or waits. */
public final class EgressPolicy {
    public enum StepKind { NONE, DIG, CALL }

    public static final float HUNGER_TRIGGER = 25f;
    public static final float STARVING_FALLBACK = 15f;
    public static final float MIN_DIG_ENERGY = 8f;
    public static final int STUCK_TRIGGER_TICKS = 160;

    /** Choose the self-help step available to this body right now. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasSoftBlock,
                                        boolean hasNearbyKin, float energy, float nutrition) {
        if (nutrition >= HUNGER_TRIGGER) return StepKind.NONE;
        if (canGrief && canDigBody && hasSoftBlock && energy >= MIN_DIG_ENERGY) return StepKind.DIG;
        if (hasNearbyKin || nutrition < STARVING_FALLBACK) return StepKind.CALL;
        return StepKind.NONE;
    }

    /** Continuous urgency for getting out: digging outranks graze (46..68); calling stays below graze (28..32). */
    public static double desire(float nutrition, int stuckTicks, boolean canDig) {
        if (nutrition >= HUNGER_TRIGGER) return 0;
        double hunger = Math.max(0.0, HUNGER_TRIGGER - nutrition);
        double stuck = Math.min(Math.max(stuckTicks, 0), 400);
        if (canDig) return Math.clamp(46.0 + hunger * 0.6 + stuck * 0.02, 46.0, 68.0);
        return Math.clamp(28.0 + hunger * 0.12 + stuck * 0.005, 28.0, 32.0);
    }

    /** True once the body has evidence it is cut off from ground-level outside air (empty food search, or starving and pinned). */
    public static boolean shouldAttemptEgress(boolean fruitless, int stuckTicks, float nutrition, boolean hasUnreachableOutside) {
        return hasUnreachableOutside && (fruitless || stuckTicks >= STUCK_TRIGGER_TICKS && nutrition < STARVING_FALLBACK);
    }

    /** Rotating cardinal-first probe indices (E, S, W, N, SE, SW, NW, NE) so bounded probes cover every side instead of only E/SE. */
    public static int[] probeOrder(int startStep, int count) {
        int[] base = { 0, 2, 4, 6, 1, 3, 5, 7 };
        int n = Math.clamp(count, 0, base.length);
        int offset = Math.floorMod(startStep, base.length);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = base[(offset + i) % base.length];
        return out;
    }

    private EgressPolicy() {}
}

package io.github.longshou.mcyukkuri.settlement;

/** Pure policy decisions for {@link EgressGoal}: when a trapped hungry body digs out, calls for help, or waits. */
public final class EgressPolicy {
    public enum StepKind { NONE, DIG, CALL }

    public static final float HUNGER_TRIGGER = 35f;
    public static final float MIN_DIG_ENERGY = 8f;
    public static final int STUCK_TRIGGER_TICKS = 160;

    /** Choose the self-help step available to this body right now. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasSoftBlock,
                                        boolean hasNearbyKin, float energy, float nutrition) {
        if (nutrition >= HUNGER_TRIGGER) return StepKind.NONE;
        if (canGrief && canDigBody && hasSoftBlock && energy >= MIN_DIG_ENERGY) return StepKind.DIG;
        if (hasNearbyKin || nutrition < 20f) return StepKind.CALL;
        return StepKind.NONE;
    }

    /** Continuous urgency for getting out, higher than ordinary graze while yielding to immediate danger. */
    public static double desire(float nutrition, int stuckTicks, boolean canDig) {
        if (nutrition >= HUNGER_TRIGGER) return 0;
        double base = canDig ? 46.0 : 40.0;
        return Math.clamp(base + (HUNGER_TRIGGER - nutrition) * 0.4 + Math.min(Math.max(stuckTicks, 0), 400) * 0.02, base, 68.0);
    }

    /** True once the body has evidence it is cut off from outside ground. */
    public static boolean shouldAttemptEgress(boolean fruitless, int stuckTicks, boolean hasUnreachableOutside) {
        return hasUnreachableOutside && (fruitless || stuckTicks >= STUCK_TRIGGER_TICKS);
    }

    private EgressPolicy() {}
}

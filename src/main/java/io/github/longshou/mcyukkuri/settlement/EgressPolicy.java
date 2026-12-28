package io.github.longshou.mcyukkuri.settlement;

/** Pure policy decisions for {@link EgressGoal}: when a trapped hungry body walks out, digs soft earth, calls for help, or waits. */
public final class EgressPolicy {
    public enum StepKind { NONE, EXIT, DIG, CALL }

    public static final float HUNGER_TRIGGER = 25f;
    public static final float STARVING_FALLBACK = 15f;
    public static final float MIN_DIG_ENERGY = 8f;
    public static final int STUCK_TRIGGER_TICKS = 160;
    /** Vertical reach when looking for open-sky ground above a cavern or ravine (e.g. y=60 beneath y=73). */
    public static final int MAX_SURFACE_DELTA_Y = 20;
    /** Max vertical difference allowed when scraping a soft earth wall horizontally (never dig into a tall cliff). */
    public static final int MAX_DIG_DELTA_Y = 3;

    /** Choose the self-help step available to this body right now (walkable exit -> soft earth dig -> call for help). */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, boolean hasNearbyKin, float energy, float nutrition) {
        if (nutrition >= HUNGER_TRIGGER) return StepKind.NONE;
        if (hasWalkableExit) return StepKind.EXIT;
        if (canGrief && canDigBody && hasSoftBlock && energy >= MIN_DIG_ENERGY) return StepKind.DIG;
        if (hasNearbyKin || nutrition < STARVING_FALLBACK) return StepKind.CALL;
        return StepKind.NONE;
    }

    /** Continuous urgency for getting out: walking out / digging outrank graze (46..70); calling stays below graze (28..32). */
    public static double desire(float nutrition, int stuckTicks, StepKind kind) {
        if (nutrition >= HUNGER_TRIGGER || kind == StepKind.NONE) return 0;
        double hunger = Math.max(0.0, HUNGER_TRIGGER - nutrition);
        double stuck = Math.min(Math.max(stuckTicks, 0), 400);
        if (kind == StepKind.EXIT) return Math.clamp(48.0 + hunger * 0.6 + stuck * 0.02, 48.0, 70.0);
        if (kind == StepKind.DIG) return Math.clamp(46.0 + hunger * 0.6 + stuck * 0.02, 46.0, 68.0);
        return Math.clamp(28.0 + hunger * 0.12 + stuck * 0.005, 28.0, 32.0);
    }

    /** Max repeated calls at the same stuck anchor when neither an exit nor a diggable block exists. */
    public static final int MAX_CALLS_WITHOUT_WAY = 3;

    /** Whether a body with no exit or diggable block should call again. */
    public static boolean canCall(int callsAtAnchor) {
        return callsAtAnchor < MAX_CALLS_WITHOUT_WAY;
    }

    /** Desperate walkers (starving, or very hungry with an exhausted food search) may cross a group pit at high cost instead of starving behind it. */
    public static boolean crossPit(float nutrition, boolean fruitless) {
        return nutrition < STARVING_FALLBACK || fruitless && nutrition < 30f;
    }

    /** True once the body has evidence it is cut off from open-sky ground (empty food search, or starving and pinned). */
    public static boolean shouldAttemptEgress(boolean fruitless, int stuckTicks, float nutrition, boolean hasSurfaceProbe) {
        return hasSurfaceProbe && (fruitless || stuckTicks >= STUCK_TRIGGER_TICKS && nutrition < STARVING_FALLBACK);
    }

    private EgressPolicy() {}
}

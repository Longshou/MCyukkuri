package io.github.longshou.mcyukkuri.settlement;

/** Pure policy decisions for {@link EgressGoal}: when a trapped hungry body walks out, digs soft earth, jumps down safely, wades one shallow step, waits for strength, or calls for help. */
public final class EgressPolicy {
    public enum StepKind { NONE, EXIT, DIG, JUMP, WADE, WAIT_ENERGY, CALL }

    public static final float HUNGER_TRIGGER = 25f;
    public static final float STARVING_FALLBACK = 15f;
    public static final float MIN_DIG_ENERGY = 8f;
    public static final float STARVING_MIN_DIG_ENERGY = 2f;
    public static final int STUCK_TRIGGER_TICKS = 160;
    /** Vertical reach when looking for open-sky ground above a cavern or ravine (e.g. y=60 beneath y=73). */
    public static final int MAX_SURFACE_DELTA_Y = 20;
    /** Max vertical difference allowed when scraping a soft earth wall horizontally (never dig into a tall cliff). */
    public static final int MAX_DIG_DELTA_Y = 3;

    /** Minimum energy required to scrape earth, falling from 8 down to 2 as hunger grows desperate. */
    public static float minDigEnergy(float nutrition) {
        double t = Math.clamp((nutrition - 5.0) / 15.0, 0.0, 1.0);
        return (float) (STARVING_MIN_DIG_ENERGY + (MIN_DIG_ENERGY - STARVING_MIN_DIG_ENERGY) * t);
    }

    /** Safe non-lethal ledge drop (blocks) this body dares try: 2 normally, 3 when hungry or bold. */
    public static int safeDropHeight(float nutrition, int boldness) {
        int bold = Math.clamp(boldness, 0, 100);
        return (nutrition < STARVING_FALLBACK || bold >= 65 || (nutrition < 20f && bold >= 40)) ? 3 : 2;
    }

    /** Choose the self-help step available to this body right now (walkable exit -> soft earth dig -> call for help). */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, boolean hasNearbyKin, float energy, float nutrition) {
        return chooseAction(canGrief, canDigBody, hasWalkableExit, hasSoftBlock, false, hasNearbyKin, energy, nutrition, 50, false);
    }

    /** Full weighing of self-help options: exit -> dig -> safe jump down -> call -> wait for strength. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, boolean hasJumpDown, boolean hasNearbyKin,
                                        float energy, float nutrition, int boldness, boolean callsExhausted) {
        return chooseAction(canGrief, canDigBody, hasWalkableExit, hasSoftBlock, hasJumpDown, false,
                hasNearbyKin, energy, nutrition, boldness, callsExhausted);
    }

    /** Full weighing including a last-resort 1-block shallow wade when no exit, dig, or dry drop remains. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, boolean hasJumpDown, boolean hasShallowWade,
                                        boolean hasNearbyKin, float energy, float nutrition,
                                        int boldness, boolean callsExhausted) {
        if (nutrition >= HUNGER_TRIGGER) return StepKind.NONE;
        if (hasWalkableExit) return StepKind.EXIT;
        float needEnergy = minDigEnergy(nutrition);
        if (canGrief && canDigBody && hasSoftBlock && energy >= needEnergy) return StepKind.DIG;
        int bold = Math.clamp(boldness, 0, 100);
        if (hasJumpDown && (bold >= 35 || nutrition < STARVING_FALLBACK || callsExhausted)) return StepKind.JUMP;
        if (hasShallowWade && (callsExhausted || nutrition < STARVING_FALLBACK)) return StepKind.WADE;
        if (canGrief && canDigBody && hasSoftBlock && energy < needEnergy && (callsExhausted || !hasNearbyKin))
            return StepKind.WAIT_ENERGY;
        if (!callsExhausted && (hasNearbyKin || nutrition < STARVING_FALLBACK)) return StepKind.CALL;
        if (canGrief && canDigBody && hasSoftBlock && energy < needEnergy) return StepKind.WAIT_ENERGY;
        return StepKind.NONE;
    }

    /** Continuous urgency for getting out: exit/dig/jump/wade outrank graze (40..70); calling stays below graze (28..32); waiting yields to rest (0). */
    public static double desire(float nutrition, int stuckTicks, StepKind kind) {
        if (nutrition >= HUNGER_TRIGGER || kind == StepKind.NONE || kind == StepKind.WAIT_ENERGY) return 0;
        double hunger = Math.max(0.0, HUNGER_TRIGGER - nutrition);
        double stuck = Math.min(Math.max(stuckTicks, 0), 400);
        if (kind == StepKind.EXIT) return Math.clamp(48.0 + hunger * 0.6 + stuck * 0.02, 48.0, 70.0);
        if (kind == StepKind.DIG) return Math.clamp(46.0 + hunger * 0.6 + stuck * 0.02, 46.0, 68.0);
        if (kind == StepKind.JUMP) return Math.clamp(42.0 + hunger * 0.6 + stuck * 0.02, 42.0, 64.0);
        if (kind == StepKind.WADE) return Math.clamp(40.0 + hunger * 0.6 + stuck * 0.02, 40.0, 62.0);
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

package io.github.longshou.mcyukkuri.settlement;

/** Pure policy decisions for {@link EgressGoal}: when a trapped hungry body walks out, digs soft earth, jumps down safely, wades one shallow step, waits for strength, or calls for help. */
public final class EgressPolicy {
    public enum StepKind { NONE, EXIT, DIG, JUMP, WADE, LEAP, EARTH, WAIT_ENERGY, CALL }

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

    /** Safe non-lethal ledge drop (blocks) this body dares try: scaled from {@code bodySafeDrop} by boldness and hunger interval, never above 3. */
    public static int safeDropHeight(double bodySafeDrop, float nutrition, int boldness) {
        double safe = Math.min(3.0, Math.max(0.0, bodySafeDrop));
        if (safe < 2.0) return (int) Math.floor(safe + 1e-6);
        double urge = Math.clamp((HUNGER_TRIGGER - nutrition) / HUNGER_TRIGGER, 0.0, 1.0);
        double bold = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double willing = safe * (0.75 + 0.35 * Math.clamp(0.5 * bold + 0.5 * urge, 0.0, 1.0));
        return (int) Math.floor(Math.min(safe, willing) + 1e-6);
    }

    /** Continuous boldness-and-hunger threshold deciding whether a body dares try a safe drop before calls run out. */
    public static boolean jumpWilling(float nutrition, int boldness) {
        double urge = Math.clamp((HUNGER_TRIGGER - nutrition) / HUNGER_TRIGGER, 0.0, 1.0);
        double bold = Math.clamp(boldness / 100.0, 0.0, 1.0);
        return 0.55 * bold + 0.45 * urge >= 0.32;
    }

    /** True when unroofed ground actually offers a way out: reachable food it perceives, or reachable ground with no higher unreachable rim.
     *  View length alone (a 12-block beach or pit floor under an unreachable bluff/rim) never counts as open ground. */
    public static boolean isOpenGround(boolean inside, boolean sawReachableFood, boolean sawReachableOpen, boolean hasHigherBlocked) {
        return !inside && (sawReachableFood || sawReachableOpen && !hasHigherBlocked);
    }

    /** Starving with an empty food search and a blocked rim still nearby: a lone reachable floor spot does not prove she is out. */
    public static boolean isOpenGround(boolean inside, boolean sawReachableFood, boolean sawReachableOpen,
                                       boolean hasHigherBlocked, boolean fruitless, float nutrition, boolean hasBlockedAim) {
        boolean open = isOpenGround(inside, sawReachableFood, sawReachableOpen, hasHigherBlocked);
        return open && !(fruitless && nutrition < STARVING_FALLBACK && !sawReachableFood && hasBlockedAim);
    }

    /** Max shallow-water cells a starving body will cross in one wade route. */
    public static final int MAX_WADE_STEPS = 6;

    /** Wetness ceiling (0..100) at which a wading body turns back to its starting bank (shifts 60 -> 85 with hunger, never soaking to 100). */
    public static float maxWadeWetness(float nutrition) {
        double urge = Math.clamp((HUNGER_TRIGGER - nutrition) / HUNGER_TRIGGER, 0.0, 1.0);
        return (float) (60.0 + 25.0 * urge);
    }

    /** True when a wading body must abort and turn back: deeper/unsafe water ahead, or wetness reached its hunger-shifted ceiling. */
    public static boolean wadeShouldTurnBack(boolean nextIsShallow, float wetness, float maxWetness) {
        return !nextIsShallow || wetness >= maxWetness;
    }

    /** Horizontal footprint span (blocks) that {@code WalkNodeEvaluator} requires for a body of {@code bbWidth}: 1 below 1.0, 2 from 1.0 to 1.99, matching vanilla rounding. */
    public static int stairSpan(double bbWidth) {
        return Math.max(1, (int) Math.floor(bbWidth + 1.0));
    }

    /** True when the aim lies above the body's foot level, so digging should carve upward stairs toward light instead of cutting a level tunnel. */
    public static boolean wantsUpwardDig(int hereY, int aimY) {
        return aimY > hereY;
    }

    /** Orders blocked open-sky aims deterministically: upward toward daylight first, then level, then downward; closer climb and distance win ties. */
    public static int compareAims(int hereX, int hereY, int hereZ, int ax, int ay, int az, int bx, int by, int bz) {
        int bandA = ay > hereY ? 0 : ay == hereY ? 1 : 2;
        int bandB = by > hereY ? 0 : by == hereY ? 1 : 2;
        if (bandA != bandB) return Integer.compare(bandA, bandB);
        int dy = Integer.compare(Math.abs(ay - hereY), Math.abs(by - hereY));
        if (dy != 0) return dy;
        long distA = (long) (ax - hereX) * (ax - hereX) + (long) (az - hereZ) * (az - hereZ);
        long distB = (long) (bx - hereX) * (bx - hereX) + (long) (bz - hereZ) * (bz - hereZ);
        return Long.compare(distA, distB);
    }

    /** Orders reachable open-sky exits from under cover: higher ground first (preferring a pit rim over its floor), then closer distance. */
    public static int compareExitAims(int hereX, int hereY, int hereZ, int ax, int ay, int az, int bx, int by, int bz) {
        int bandA = ay > hereY ? 0 : ay == hereY ? 1 : 2;
        int bandB = by > hereY ? 0 : by == hereY ? 1 : 2;
        if (bandA != bandB) return Integer.compare(bandA, bandB);
        if (bandA == 0 && ay != by) return Integer.compare(by, ay);
        long distA = (long) (ax - hereX) * (ax - hereX) + (long) (az - hereZ) * (az - hereZ);
        long distB = (long) (bx - hereX) * (bx - hereX) + (long) (bz - hereZ) * (bz - hereZ);
        return Long.compare(distA, distB);
    }

    /** True once the body has reached close enough to {@code aim} (within 2 blocks horizontally and at or within 1 block of its height). */
    public static boolean aimReached(int hereX, int hereY, int hereZ, int aimX, int aimY, int aimZ) {
        long dx = hereX - aimX, dz = hereZ - aimZ;
        return dx * dx + dz * dz <= 4 && hereY >= aimY - 1;
    }

    /** True only once the body's center is squarely over the upper step (not perched outside its rim where it slides back). */
    public static boolean stepReached(boolean onGround, double hereX, double hereY, double hereZ,
                                      int stepX, int stepY, int stepZ) {
        if (!onGround || hereY < stepY - 1e-3) return false;
        double dx = hereX - (stepX + 0.5), dz = hereZ - (stepZ + 0.5);
        return Math.abs(dx) <= 0.45 && Math.abs(dz) <= 0.45;
    }

    /** Keeps the current egress aim until it is reached, unloaded, or has no viable step left (preventing aim spinning across probes). */
    public static boolean keepPersistentAim(boolean hasAim, boolean loaded, boolean reached, boolean hasOption) {
        return hasAim && loaded && !reached && hasOption;
    }

    /** True when {@code bank} lies at least 2 blocks away horizontally from {@code here} (another bank across shallow water, never the same shore). */
    public static boolean isDifferentBank(int hereX, int hereZ, int bankX, int bankZ) {
        long dx = bankX - hereX, dz = bankZ - hereZ;
        return dx * dx + dz * dz >= 4;
    }

    /** True when a completed wade moved the body at least 3 blocks horizontally from its anchor (only then may calls/fruitless reset). */
    public static boolean leftWadeAnchor(int hereX, int hereZ, int anchorX, int anchorZ) {
        long dx = hereX - anchorX, dz = hereZ - anchorZ;
        return dx * dx + dz * dz >= 9;
    }

    /** A way another goal carries (a hull set down on the water) is taken before scraping, climbing, leaping or wading; only open
     *  ground this body can simply walk out to comes before it. */
    public static boolean leaveToOtherWay(boolean otherWayOpen, boolean walkableExit) {
        return otherWayOpen && !walkableExit;
    }

    /** Whether walking one cell on, level, is a way at all: only into ground this body opened itself. Walking up to the edge of
     *  what shuts it in gains nothing. */
    public static boolean levelStepLeads(boolean openedByDigging) {
        return openedByDigging;
    }

    /** Whether this young comes down a drop of {@code drop} blocks on its own feet. */
    public static boolean followsDown(boolean needsCarry, double youngSafeDrop, int drop) {
        return !needsCarry && youngSafeDrop >= drop;
    }

    /** Whether a parent goes by a way some child cannot take and it cannot carry: hunger weighed against attachment and road length.
     *  Even a maximally attached parent on a long road leaves before starvation frailty (nutrition 10) shuts off her strength. */
    public static boolean goesFromYoung(boolean anyLeftBehind, float nutrition, int attachment) {
        return goesFromYoung(anyLeftBehind, nutrition, attachment, 0);
    }

    /** Same as {@link #goesFromYoung(boolean, float, int)}, weighing {@code wayCost} (in walked cells) against hunger. */
    public static boolean goesFromYoung(boolean anyLeftBehind, float nutrition, int attachment, double wayCost) {
        if (!anyLeftBehind) return true;
        double att = Math.clamp(attachment / 100.0, 0.0, 1.0);
        double road = Math.clamp(wayCost / 40.0, 0.0, 1.0);
        double hold = 0.65 * att + 0.35 * road;
        double top = HUNGER_TRIGGER - 2.0;
        double floor = STARVING_FALLBACK - 3.0;
        return nutrition < top - (top - floor) * hold;
    }

    /** True when digging at the same height/anchor without getting out has spent enough effort relative to hunger to yield rank to other means. */
    public static boolean digYields(int fruitlessDigs, float nutrition) {
        if (fruitlessDigs <= 0) return false;
        double urge = Math.clamp((HUNGER_TRIGGER - nutrition) / HUNGER_TRIGGER, 0.0, 1.0);
        return fruitlessDigs * (1.0 + urge) >= 4.0;
    }

    /** Full weighing of self-help options: exit -> dig (unless unproductive) -> safe jump down -> shallow wade -> charged jump or a step of carried earth
     *  ({@code over}: whichever the shared chooser priced cheaper, or NONE) -> dig fallback -> wait for strength -> rare call. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, boolean hasJumpDown, boolean hasShallowWade, StepKind over,
                                        boolean hasNearbyKin, float energy, float nutrition,
                                        int boldness, boolean callsExhausted) {
        return chooseAction(canGrief, canDigBody, hasWalkableExit, hasSoftBlock, 0, hasJumpDown, hasShallowWade, over,
                hasNearbyKin, energy, nutrition, boldness, callsExhausted);
    }

    /** Same as {@link #chooseAction(boolean, boolean, boolean, boolean, boolean, boolean, StepKind, boolean, float, float, int, boolean)},
     *  yielding {@code DIG}'s top rank to another viable way once {@code fruitlessDigs} shows digging is not getting her higher or out. */
    public static StepKind chooseAction(boolean canGrief, boolean canDigBody, boolean hasWalkableExit,
                                        boolean hasSoftBlock, int fruitlessDigs, boolean hasJumpDown, boolean hasShallowWade, StepKind over,
                                        boolean hasNearbyKin, float energy, float nutrition,
                                        int boldness, boolean callsExhausted) {
        if (nutrition >= HUNGER_TRIGGER) return StepKind.NONE;
        if (hasWalkableExit) return StepKind.EXIT;
        float needEnergy = minDigEnergy(nutrition);
        boolean canDig = canGrief && canDigBody && hasSoftBlock && energy >= needEnergy;
        boolean digFirst = canDig && !digYields(fruitlessDigs, nutrition);
        if (digFirst) return StepKind.DIG;
        if (hasJumpDown && (jumpWilling(nutrition, boldness) || callsExhausted)) return StepKind.JUMP;
        if (hasShallowWade && (nutrition < STARVING_FALLBACK || callsExhausted)) return StepKind.WADE;
        if (over == StepKind.LEAP) return StepKind.LEAP;
        if (over == StepKind.EARTH && canDigBody && energy >= needEnergy) return StepKind.EARTH;
        if (canDig) return StepKind.DIG;
        if (canGrief && canDigBody && hasSoftBlock && energy < needEnergy
                && (nutrition < STARVING_FALLBACK || callsExhausted || !hasNearbyKin))
            return StepKind.WAIT_ENERGY;
        if (!callsExhausted && (hasNearbyKin || nutrition < STARVING_FALLBACK)) return StepKind.CALL;
        if (canGrief && canDigBody && hasSoftBlock && energy < needEnergy) return StepKind.WAIT_ENERGY;
        return StepKind.NONE;
    }

    /** Continuous urgency for getting out: exit/dig/earth/jump/leap/wade outrank graze (40..70); calling grows rarer/quieter with hunger (22..28); waiting yields to rest (0). */
    public static double desire(float nutrition, int stuckTicks, StepKind kind) {
        if (nutrition >= HUNGER_TRIGGER || kind == StepKind.NONE || kind == StepKind.WAIT_ENERGY) return 0;
        double hunger = Math.max(0.0, HUNGER_TRIGGER - nutrition);
        double stuck = Math.min(Math.max(stuckTicks, 0), 400);
        if (kind == StepKind.EXIT) return Math.clamp(48.0 + hunger * 0.6 + stuck * 0.02, 48.0, 70.0);
        if (kind == StepKind.DIG || kind == StepKind.EARTH) return Math.clamp(46.0 + hunger * 0.6 + stuck * 0.02, 46.0, 68.0);
        if (kind == StepKind.JUMP || kind == StepKind.LEAP) return Math.clamp(42.0 + hunger * 0.6 + stuck * 0.02, 42.0, 64.0);
        if (kind == StepKind.WADE) return Math.clamp(40.0 + hunger * 0.6 + stuck * 0.02, 40.0, 62.0);
        return Math.clamp(28.0 - hunger * 0.24 + stuck * 0.002, 22.0, 28.0);
    }

    /** Max repeated calls at the same stuck anchor before resting or hearing someone new. */
    public static final int MAX_CALLS_WITHOUT_WAY = 3;
    /** Ticks a starving body waits after exhausting its call cap before calling again in hope someone came within earshot. */
    public static final int STARVING_RECALL_TICKS = 1200;
    /** Ticks with no viable egress action before a starving body with strength left reopens failed steps and rotates sides. */
    public static final int STUCK_RETRY_TICKS = 600;

    public static int maxCalls(float nutrition) {
        if (nutrition >= 20f) return MAX_CALLS_WITHOUT_WAY;
        if (nutrition >= 12f) return 2;
        return 1;
    }

    /** Wait between help calls (ticks): lengthens from 160 to 400 as hunger deepens so calling grows rarer. */
    public static int callCooldown(float nutrition) {
        double urge = Math.clamp((HUNGER_TRIGGER - nutrition) / HUNGER_TRIGGER, 0.0, 1.0);
        return (int) Math.round(160.0 + 240.0 * urge);
    }

    /** Whether a body stuck at this anchor should call again. */
    public static boolean canCall(int callsAtAnchor, float nutrition) {
        return canCall(callsAtAnchor, nutrition, false, 0);
    }

    /** Whether a body stuck at this anchor should call again: starving bodies retry when hearing someone new or after resting. */
    public static boolean canCall(int callsAtAnchor, float nutrition, boolean heardSomeone, long ticksSinceLastCall) {
        if (callsAtAnchor < maxCalls(nutrition)) return true;
        return nutrition < STARVING_FALLBACK && (heardSomeone || ticksSinceLastCall >= STARVING_RECALL_TICKS);
    }

    /** True when a hungry body with strength left must reopen failed egress steps and probe a fresh side instead of freezing forever. */
    public static boolean shouldReopenAttempts(float nutrition, float energy, float minDigEnergy,
                                               boolean noAction, long ticksSinceProgress, boolean energyRecovered) {
        return nutrition < HUNGER_TRIGGER && energy >= minDigEnergy && noAction
                && (energyRecovered || ticksSinceProgress >= STUCK_RETRY_TICKS);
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

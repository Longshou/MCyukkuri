package io.github.longshou.mcyukkuri.entity.presentation;

/**
 * Pure gait-clip hysteresis for ordinary ground presentation. A walk clip belongs to real displacement (above a small per-gait
 * floor so sub-pixel drift and wall-scrape never play a walk). A body that has stopped keeps its walk clip only through a few ticks
 * of shuffle (STOP_TICKS, about 0.2 s) and then stands at once; one that pauses with its way still in hand (turns on the spot,
 * lets a body pass) keeps waddling up to PAUSE_TICKS (0.5 s) before standing. While the body is still moving, the showing gait clip
 * holds HOLD_TICKS (1.0 s) before another gait clip replaces it, damping a flickering speed request or idle/run request into one
 * gait. Starting to move from a stand shows its walk at once, and expressive clips are never held.
 */
public final class GaitHysteresis {
    /** Minimum horizontal displacement (blocks/tick) that counts as real walking progress. */
    static final double WALK_MIN_SPEED = 0.008;
    /** Slower floor for frail bodies so a genuine slow frail_walk still shows its steps while 0.001 b/t drift stands still. */
    static final double FRAIL_MIN_SPEED = 0.004;
    /** Floor for a ground crawl (weak_crawl median speed is ~0.0036 b/t). */
    static final double CRAWL_MIN_SPEED = 0.002;
    /** Ticks without horizontal movement before a walking body shows its standing clip at once (3-5 ticks told apart from a jitter). */
    static final int STOP_TICKS = 4;
    /** The same with a way still in hand: long enough for a half turn on the spot or shuffle at a door, then stands (0.5 s). */
    static final int PAUSE_TICKS = 10;
    /** Ticks a gait clip already showing holds before another gait clip replaces it while the body is still moving (1.0 s). */
    static final int HOLD_TICKS = 20;

    private GaitHysteresis() {}

    /** A walk clip: the gaits that carry the body across the ground. */
    static boolean isWalk(String clip) {
        return "waddle".equals(clip) || "run".equals(clip) || "swagger_walk".equals(clip)
                || "frail_walk".equals(clip) || "weak_crawl".equals(clip);
    }

    /** A plain standing or walking gait clip, the only kind the hold governs. */
    static boolean isGait(String clip) {
        return isWalk(clip) || "idle".equals(clip) || "swagger_idle".equals(clip);
    }

    /** Minimum horizontal displacement (blocks/tick) for {@code walkClip} to count as real movement. */
    public static double minSpeed(String walkClip) {
        if ("weak_crawl".equals(walkClip)) return CRAWL_MIN_SPEED;
        if ("frail_walk".equals(walkClip)) return FRAIL_MIN_SPEED;
        return WALK_MIN_SPEED;
    }

    /** Whether {@code distanceSquared} (blocks^2 in one tick) is real displacement for {@code walkClip}. */
    static boolean isMoving(double distanceSquared, String walkClip) {
        double min = minSpeed(walkClip);
        return distanceSquared >= min * min;
    }

    /** Whether the body shows a walk clip on the ground: it moves, or it was walking and only pauses ({@code onItsWay}: its way is still in hand). */
    static boolean showWalk(boolean moving, boolean showingWalk, int stillTicks, boolean onItsWay) {
        return moving || showingWalk && stillTicks < (onItsWay ? PAUSE_TICKS : STOP_TICKS);
    }

    /**
     * Full ground-walk eligibility: a carried body, a body in water, or a passive shove without travel never plays a walk clip.
     */
    static boolean chooseWalk(boolean moving, boolean showingWalk, int stillTicks, boolean onItsWay,
                              boolean carried, boolean inWater, boolean pushed) {
        if (carried || inWater) return false;
        return showWalk(moving && !pushed, showingWalk, stillTicks, onItsWay);
    }

    /** Ambient, weak or wary standing poses that yield to a brief walk-pause hold rather than flashing mid-stride. */
    static boolean yieldsToPause(String clip) {
        return "idle".equals(clip) || "swagger_idle".equals(clip) || "droop".equals(clip)
                || "look_around".equals(clip) || "crouch_watch".equals(clip) || "nervous".equals(clip)
                || "tremble".equals(clip) || "cower".equals(clip) || "beg".equals(clip)
                || "sway".equals(clip) || "sulk".equals(clip);
    }

    /** Expressive standing poses that wait for sustained travel (WALK_HOLD ticks) so a 1-2 tick nudge does not flash waddle. */
    static boolean waitsToWalk(String clip) {
        return "greet".equals(clip) || "nuzzle".equals(clip) || "droop".equals(clip)
                || "tremble".equals(clip) || "cower".equals(clip) || "beg".equals(clip)
                || "sway".equals(clip) || "sulk".equals(clip) || "crouch_watch".equals(clip)
                || "look_around".equals(clip) || "puff".equals(clip) || "puff_teary".equals(clip);
    }

    /**
     * The gait clip to show for {@code want}. Non-gait and unchanged clips pass. Starting to move from a stand shows its walk at
     * once. A real standstill ({@code moving} false) shows its standing clip at once, never a held walk. While moving, a gait
     * clip already showing holds for HOLD_TICKS before another gait replaces it.
     */
    static String hold(String shown, String want, boolean moving, long shownTicks) {
        if (shown == null || want == null || want.equals(shown) || !isGait(shown) || !isGait(want)) return want;
        if (!isWalk(shown) && isWalk(want)) return want;
        if (!moving) return isWalk(shown) && isWalk(want) ? shown : want;
        return shownTicks < HOLD_TICKS ? shown : want;
    }
}

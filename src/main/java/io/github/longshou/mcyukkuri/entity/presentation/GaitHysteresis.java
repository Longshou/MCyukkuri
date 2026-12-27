package io.github.longshou.mcyukkuri.entity.presentation;

/**
 * Pure gait-clip hysteresis for ordinary ground presentation. A body that has stopped keeps its walk clip only through a few ticks of
 * shuffle (STOP_TICKS, about 0.2 s) and then stands at once, so a stopped walker never foot-slides; one that pauses with its way still
 * in hand (it turns on the spot, lets a body pass) keeps waddling (PAUSE_TICKS). While the body is still moving,
 * the showing gait clip holds HOLD_TICKS (1.0 s) before another gait clip replaces it, damping a flickering speed request or
 * idle/run request into one gait. Starting to move from a stand shows its walk at once, and expressive clips are never held.
 */
final class GaitHysteresis {
    /** Ticks without horizontal movement before a walking body shows its standing clip at once (3-5 ticks told apart from a jitter). */
    static final int STOP_TICKS = 4;
    /** The same with a way still in hand: long enough for a half turn on the spot and a shuffle at a crowded door. */
    static final int PAUSE_TICKS = 15;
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

    /** Whether the body shows a walk clip on the ground: it moves, or it was walking and only pauses ({@code onItsWay}: its way is still in hand). */
    static boolean showWalk(boolean moving, boolean showingWalk, int stillTicks, boolean onItsWay) {
        return moving || showingWalk && stillTicks < (onItsWay ? PAUSE_TICKS : STOP_TICKS);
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
                || "look_around".equals(clip);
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

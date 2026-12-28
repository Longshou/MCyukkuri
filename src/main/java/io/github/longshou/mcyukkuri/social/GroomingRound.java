package io.github.longshou.mcyukkuri.social;

/** Start and continuation rules for a grooming round so its own relieved reaction never cancels the lick before contact. */
final class GroomingRound {
    static final float ROUND = 15;
    static final int COOLDOWN = 400, OWNER_PAUSE = 160;

    private GroomingRound() {}

    /** A foreign reaction blocks starting, not a round already running its own lick; real interruptions block both. */
    static boolean mayRun(boolean canContinue, boolean hasReaction, boolean starting) {
        return canContinue && (!starting || !hasReaction);
    }

    static long nextAt(long now) {
        return now + COOLDOWN;
    }
}

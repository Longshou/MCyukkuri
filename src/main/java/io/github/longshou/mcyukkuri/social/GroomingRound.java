package io.github.longshou.mcyukkuri.social;

/** Start, continuation, and desire weighing for a grooming round so its own relieved reaction never cancels the lick before contact. */
final class GroomingRound {
    static final float ROUND = 15, SELF_MINDS = 70, PEER_MINDS = 70;
    static final int COOLDOWN = 400, OWNER_PAUSE = 160;

    private GroomingRound() {}

    /** A foreign reaction blocks starting, not a round already running its own lick; real interruptions block both. */
    static boolean mayRun(boolean canContinue, boolean hasReaction, boolean starting) {
        return canContinue && (!starting || !hasReaction);
    }

    static double selfWant(float hygiene, float unease, int boldness, int selfControl) {
        if (hygiene >= SELF_MINDS) return 0;
        double ease = LeisureMath.leisureEaseFactor(unease, boldness, selfControl);
        if (ease <= 0) return 0;
        return Math.max(0, (16 + (SELF_MINDS - hygiene) * .4 - LeisureMath.worryPenalty(unease)) * ease);
    }

    static double peerWant(float hygiene, float unease, int boldness, int selfControl, double caring, int affinity) {
        if (hygiene >= PEER_MINDS) return 0;
        double ease = LeisureMath.leisureEaseFactor(unease, boldness, selfControl);
        if (ease <= 0) return 0;
        return Math.max(0, (18 + (PEER_MINDS - hygiene) * .35 + 8 * Math.clamp(caring, 0, 1)
                + 4 * Math.clamp(affinity / 40.0, 0, 1) - LeisureMath.worryPenalty(unease)) * ease);
    }

    static long nextAt(long now) {
        return now + COOLDOWN;
    }
}

package io.github.longshou.mcyukkuri.interaction;

/**
 * Pure decision rules for physical restraint holds, table/pin ownership consistency, and sedation preservation during contact.
 */
final class OperationRules {
    /** Physical restraints stay held through fright and stray damage; only unheld poses break off. */
    static boolean keptThroughInterrupt(boolean restrained) { return restrained; }

    /** Automatic table unstrapping (need, danger, staff unreachable) skips pinned bodies so table occupancy stays honest. */
    static boolean autoUnstraps(boolean pinned) { return !pinned; }

    /** Manual empty-hand table unstrap asks to pull the pin first while pinned. */
    static boolean allowsManualTableUnstrap(boolean pinned) { return !pinned; }

    /** Drug sleep stays limp and uninterrupted through physical handling; normal sleepers and awake bodies still settle life state. */
    static boolean interruptsLifeOnContact(boolean drugAsleep) { return !drugAsleep; }

    /** The length of a hold that has none: the player's own hand on a body, which only the player ends. */
    static final int UNTIL_LET_GO = Integer.MAX_VALUE;

    /**
     * The share of the way still left that a hand moves a body in this tick of a move of {@code ticks}, so that it starts softly, is quick in the
     * middle and comes to rest softly even while the goal moves; 1 once the move is over (the body is where the hand is).
     */
    static double glide(int tick, int ticks) {
        if (tick >= ticks) return 1;
        double before = smooth((tick - 1) / (double) ticks);
        return (smooth(tick / (double) ticks) - before) / (1 - before);
    }

    private static double smooth(double t) { return t <= 0 ? 0 : t * t * (3 - 2 * t); }

    /**
     * How long a body just lifted by a hand is "flying in the sky" before it takes the hand for what it is: about two seconds, a little
     * longer for one that collects itself slowly; shorter when it was in a hand a short while ago and knows the feeling, the more the
     * more recent. How long it takes to forget grows with wits. {@code sinceHeld} is negative for one never held.
     */
    static int skyTicks(long sinceHeld, int selfControl, int intelligence) {
        double fresh = SKY_TICKS + (50 - selfControl) * SKY_SPREAD / 50.0;
        double forgets = 1200 + 12.0 * intelligence;
        double strange = sinceHeld < 0 ? 1 : Math.min(1, sinceHeld / forgets);
        return (int) Math.round(fresh * (SKY_KNOWN + (1 - SKY_KNOWN) * strange));
    }
    private static final int SKY_TICKS = 40, SKY_SPREAD = 6;
    /** The share of it left in one lifted again at once. */
    private static final double SKY_KNOWN = .35;

    /** Fixed species reflex on lift: runs regardless of mood, temper, fear, pain or holder; skipped only when the body cannot answer. */
    static boolean canFlyReflex(boolean alive, boolean dying, boolean sleeping, boolean groggy, boolean drugAsleep, boolean coldStiff,
                                boolean mindBroken) {
        return alive && !dying && !sleeping && !groggy && !drugAsleep && !coldStiff && !mindBroken;
    }

    /** Beaming open delight face for the flying reflex, or closed-cheek {@code mouth_full} when the mouth is obstructed (M5). */
    static String flyFace(boolean mouthObstructed) {
        return mouthObstructed ? "mouth_full" : "sparkle";
    }

    private OperationRules() {}
}

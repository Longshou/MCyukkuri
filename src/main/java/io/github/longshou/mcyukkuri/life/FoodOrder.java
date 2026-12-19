package io.github.longshou.mcyukkuri.life;

import java.util.UUID;

/** Pure rules of a contested ground portion: who goes first (by how hungry each looks), and how long a free body inspects strange food. */
final class FoodOrder {
    /** From here down a body is starving: it never queues, never stands to contest a portion, and takes it. */
    static final float STARVING_BELOW = 15;
    /** From here down a body is too hungry to inspect anything. */
    static final float NO_INSPECTION_BELOW = 30;
    /** Inspect pause at the extremes: a bold clever body looks for 8 ticks, a timid dull one for 80. */
    private static final int BASE_TICKS = 20, TIMID_TICKS = 60;
    private static final double CLEVER_SHORTENS = .6;

    private FoodOrder() {}

    /** Antisymmetric: of two bodies at one portion exactly one yields to the other. A body that looks hungry (the tell every
     *  onlooker can read) goes before one that does not; equal looks split by id. Neither reads the other's meter. */
    static boolean yieldsTo(boolean mineLooksHungry, UUID myId, boolean rivalLooksHungry, UUID rivalId) {
        if (mineLooksHungry != rivalLooksHungry) return !mineLooksHungry;
        return rivalId.compareTo(myId) < 0;
    }

    /** timid and clever are the 0..1 temperament scores. */
    static int inspectTicks(double timid, double clever) {
        return (int) Math.round((BASE_TICKS + TIMID_TICKS * timid) * (1 - CLEVER_SHORTENS * clever));
    }
}

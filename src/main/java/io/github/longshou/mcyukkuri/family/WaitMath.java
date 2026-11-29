package io.github.longshou.mcyukkuri.family;

/** The pure numbers of a young that stays where it watched its parent leave (no entity types): how long it waits and how long it holds the spot. */
public final class WaitMath {
    private WaitMath() {}

    /** A parent who ordered the wait coldly ("stay put") leaves a shorter wait than one who left with a look back. */
    private static final double COLD_ORDER = .6;

    /** Ticks the young waits quietly after it last saw her, 900..3900 by its self-control (its patience); a cold order shortens it. */
    public static int patience(int selfControl, boolean coldOrder) {
        int ticks = 900 + 30 * Math.clamp(selfControl, 0, 100);
        return coldOrder ? (int) (ticks * COLD_ORDER) : ticks;
    }

    /** Ticks it keeps the spot after it last saw her: the patience it waited, then the same time again calling and crying (then it is a plain lost young). */
    public static int hold(int patience) { return 2 * patience; }

    /** Whether it still waits quietly {@code sinceSeen} ticks after it last saw her. */
    public static boolean waiting(long sinceSeen, int patience) { return sinceSeen <= patience; }

    /** Whether it still holds the spot. */
    public static boolean holding(long sinceSeen, int patience) { return sinceSeen <= hold(patience); }
}

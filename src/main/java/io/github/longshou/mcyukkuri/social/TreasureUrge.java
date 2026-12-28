package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.family.GrowthTiming;

/**
 * The weighing of treasures (user 12-27, 12-28: hunting and playing with them is for the young, grown ones take no part; an owner of
 * many is happier more easily). Pure numbers: traits are 0..1, needs 0..100.
 */
public final class TreasureUrge {
    /** Treasures that add to an owner's ease; a fourth would add nothing. */
    static final int CEILING = TreasureLife.MAX;
    /** The earliest a subadult has grown out of it (ticks after the subadult stage starts); a curious one keeps at it until grown. */
    private static final long GROWN_OUT_SOONEST = 30_000;

    private TreasureUrge() {}

    /** How much of a child's liking for pretty things a body still has: 1 as baby or juvenile, fading through subadulthood (later the
     *  more curious), 0 once grown. */
    static double youth(boolean adult, boolean subadult, long age, double curious) {
        if (adult) return 0;
        if (!subadult) return 1;
        double span = GROWN_OUT_SOONEST + (GrowthTiming.ADULT_START - GrowthTiming.SUBADULT_START - GROWN_OUT_SOONEST) * unit(curious);
        return Math.clamp(1 - (age - GrowthTiming.SUBADULT_START) / span, 0, 1);
    }

    /** A hungry or uneasy body has no eye for pretty things. */
    private static double ease(double nutrition, double unease) {
        return Math.clamp((nutrition - 30) / 25, 0, 1) * Math.clamp((60 - unease) / 25, 0, 1);
    }

    /** The chance one look around turns into going for a loose treasure. */
    static double findChance(double youth, double curious, double boredom, double nutrition, double unease) {
        return youth * ease(nutrition, unease) * (.15 + .3 * unit(curious) + .15 * unit(boredom / 100));
    }

    /** The chance one look at a kept treasure turns into playing with it: mostly a matter of boredom. */
    static double playChance(double youth, double curious, double boredom, double nutrition, double unease) {
        return youth * ease(nutrition, unease) * (.1 + .2 * unit(curious) + .5 * Math.clamp((boredom - 5) / 60, 0, 1));
    }

    static double playWant(double curious, double boredom) {
        return 28 + 10 * unit(curious) + 14 * unit(boredom / 100);
    }

    /** How far from its home a young with no family anchor goes for a pretty thing (blocks). */
    static double homeReach(double curious, double timid) {
        return 10 + 6 * unit(curious) - 4 * unit(timid);
    }

    /** How much the treasures it owns lift the mood a body rests at (the mood runs -1..1). */
    public static float content(int count, double attached) {
        return (float) (Math.clamp(count, 0, CEILING) * (.04 + .04 * unit(attached)));
    }

    private static double unit(double value) { return Math.clamp(value, 0, 1); }
}

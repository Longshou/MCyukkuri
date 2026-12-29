package io.github.longshou.mcyukkuri.headwear;

import java.util.Collection;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What a parent makes of her hull's load by looking at it ({@code docs/features/aquatic-marisa.md} 载重). Pure numbers: the error
 * of her read shrinks smoothly with intelligence, her risk margin grows with boldness and attachment, and the error is fixed per
 * (parent, riders aboard, overload draws survived) so a decision does not flicker. A capsize she survives makes her read this hull
 * more accurately.
 */
public final class LoadSense {
    /** The read error at intelligence 100 (the smallest any parent has) and the extra span a dim parent adds. */
    public static final double MIN_SIGMA = .04, DIM_SPAN = .26;
    /** The most extra load a bold, attached parent accepts past the warning line, and the cap on it for a clever one. */
    public static final double MAX_MARGIN = .30, CLEVER_MARGIN = .25;
    private static final int CLEVER = 75;

    /** One read of one load: the real ratio, what she perceived, and the limit she accepts it within. */
    public record Read(double real, double perceived, double sigma, double margin, double warning) {
        public double limit() { return warning + margin; }
        public boolean accepts() { return perceived <= limit(); }
    }

    private LoadSense() {}

    /** The overload draws each parent (any object standing for her body) has survived, in memory only: she keeps what she learnt when
     *  she picks up her hat and puts it down again, and forgets it with her body (a reload). */
    private static final Map<Object, Integer> MISSES = Collections.synchronizedMap(new WeakHashMap<>());

    public static int misses(Object parent) { return MISSES.getOrDefault(parent, 0); }

    /** She survived an overload draw. */
    public static int nearMiss(Object parent) { return MISSES.merge(parent, 1, Integer::sum); }

    /** She is gone (a test, a death): nothing to remember. */
    public static void forget(Object parent) { MISSES.remove(parent); }

    /** The relative error of her read: .30 at intelligence 0, .19 at 25, .105 at 50, .056 at 75, .04 at 100. */
    public static double sigma(int intelligence) {
        double dim = 1 - Math.clamp(intelligence / 100.0, 0, 1);
        return MIN_SIGMA + DIM_SPAN * dim * dim;
    }

    /** Her sigma for one hull once she has survived {@code misses} overload draws on it (halved each time, never below the floor). */
    public static double sigma(int intelligence, int misses) {
        return Math.max(MIN_SIGMA, sigma(intelligence) / (1 << Math.min(misses, 16)));
    }

    /** How much past the warning line she accepts: 0 to .30 from boldness and attachment, capped at .25 for a clever parent. */
    public static double margin(int intelligence, int boldness, int attachment) {
        double margin = .15 * ramp(boldness) + .15 * ramp(attachment);
        return intelligence >= CLEVER ? Math.min(margin, CLEVER_MARGIN) : margin;
    }

    /** How much past the warning line she accepts after {@code misses} survived overload draws (halved each time, matching {@link #sigma(int, int)}). */
    public static double margin(int intelligence, int boldness, int attachment, int misses) {
        return margin(intelligence, boldness, attachment) / (1 << Math.min(Math.max(misses, 0), 16));
    }

    /** A fixed number in [-1, 1] from a seed (SplitMix64's finaliser). */
    public static double unit(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53 * 2 - 1;
    }

    /** The seed of one read: the parent, how many overload draws the hull survived and who is aboard (in any order), so growth alone
     *  never redraws her error and a read is the same wherever the hull lies. */
    public static long seed(UUID parent, int misses, Collection<UUID> riders) {
        long h = parent.getMostSignificantBits() * 31 + parent.getLeastSignificantBits();
        h = h * 31 + misses;
        long aboard = 0;
        for (var id : riders) aboard += id.getMostSignificantBits() * 0x9E3779B97F4A7C15L + id.getLeastSignificantBits();
        return h * 31 + aboard;
    }

    /** One read: {@code real * (1 + e * sigma)}, e fixed by the seed; the warning line and her margin decide whether she accepts it. */
    public static Read read(double real, double warning, int intelligence, int boldness, int attachment, int misses, long seed) {
        double sigma = sigma(intelligence, misses);
        return new Read(real, real * (1 + unit(seed) * sigma), sigma, margin(intelligence, boldness, attachment, misses), warning);
    }

    private static double ramp(double value) { return Math.clamp((value - 20) / 60, 0, 1); }
}

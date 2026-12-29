package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.perception.Sight;

/**
 * Pure boldness-scaled intervals and presentation choices for thunder fright after a perceived lightning clap.
 * A body that never heard a clap (or just loaded from disk) is not frightened; once it hears one, fright holds for a
 * boldness-scaled minimum after the clap and while the thunderstorm persists overhead, capped so an endless silent storm
 * still closes cleanly.
 */
public final class ThunderFear {
    private static final int CLAP_BOLD = 80, CLAP_SPAN = 120;
    private static final int STORM_BOLD = 200, STORM_SPAN = 400;
    private static final double ASHORE_BOLD_DROP = .65;
    private static final int TIMID_MAX = 35, BOLD_MIN = 70;
    /** Silence after the last clap before habituation resets cleanly (ticks, 2 minutes). */
    public static final int HABITUATION_RESET_TICKS = 2400;
    /** Interval between ambient storm thunder claps (ticks: ~14..32s). */
    private static final int CLAP_GAP_MIN = 280, CLAP_GAP_SPAN = 360;

    private ThunderFear() {}

    /** True only during active rain-bearing thunder (never during dry/cloud-free storm buildup or calm rests). */
    public static boolean stormActive(boolean isRaining, boolean isThundering, float thunderLevel) {
        return isRaining && isThundering && thunderLevel >= 0.5f;
    }

    /** Spacing between ambient storm thunder claps from a [0, 1] roll. */
    public static int nextClapInterval(double roll01) {
        return CLAP_GAP_MIN + (int) Math.round(Math.clamp(roll01, 0.0, 1.0) * CLAP_GAP_SPAN);
    }

    /** Repeated claps wear off: adults decay faster (floor 0.20), young habituate slower (floor 0.45). */
    public static double habituation(int recentClaps, boolean young) {
        int repeats = Math.max(0, recentClaps - 1);
        double decay = young ? 0.80 : 0.65;
        double floor = young ? 0.45 : 0.20;
        return Math.max(floor, Math.pow(decay, repeats));
    }

    /** Perceived thunder fright loudness scaled by distance, courage, age, habituation, and indoor wall muffling. */
    public static float clapLoudness(double distance, double maxCarry, int boldness, boolean young, int recentClaps, boolean muffled) {
        double dist = Math.clamp(1.0 - distance / Math.max(1.0, maxCarry), 0.25, 0.95);
        double sensitivity = 0.55 + 0.55 * (1.0 - Sight.ramp(boldness, 20, 80)) + (young ? 0.20 : 0.0);
        double hab = habituation(recentClaps, young);
        return (float) Math.clamp(dist * sensitivity * hab * (muffled ? 0.55 : 1.0), 0.05, 0.95);
    }

    /** Whether a thunder-startled dependent young one runs toward its perceived parent. */
    public static boolean seeksParent(float loudness, int boldness, boolean young) {
        return young && loudness >= 0.45f && boldness < 75;
    }

    /** Minimum ticks a heard thunder clap frightens this body even if the sky clears right after (80 bold .. 200 timid). */
    public static int clapHold(int boldness) {
        return (int) Math.round(CLAP_BOLD + CLAP_SPAN * (1 - Sight.ramp(boldness, 20, 80)));
    }

    /** Longest ticks one clap holds fright while the storm keeps thundering overhead (200 bold .. 600 timid). */
    public static int stormCap(int boldness) {
        return (int) Math.round(STORM_BOLD + STORM_SPAN * (1 - Sight.ramp(boldness, 20, 80)));
    }

    /** Whether thunder fright is active at {@code now} given the tick of the last perceived clap. */
    public static boolean active(long now, long heardAt, boolean thundering, int boldness) {
        if (heardAt <= Long.MIN_VALUE / 4 || now < heardAt) return false;
        long elapsed = now - heardAt;
        return elapsed < clapHold(boldness) || thundering && elapsed < stormCap(boldness);
    }

    /** How strongly heard thunder pulls an adult ashore: full base desire for timid (<=20), down to 35% for bold (>=80). */
    public static double ashoreNeed(double base, int boldness) {
        return base * (1 - ASHORE_BOLD_DROP * Sight.ramp(boldness, 20, 80));
    }

    /** Scared face shown while hiding from heard thunder, scaled by boldness. */
    public static String hideFace(int boldness) {
        return boldness <= TIMID_MAX ? "horrified" : boldness >= BOLD_MIN ? "surprise" : "teary";
    }

    /** Dialogue event spoken when hiding from heard thunder, scaled by boldness. */
    public static String hideLine(int boldness) {
        return "thunder";
    }

    /** Relieved face shown once the thunder fright ends cleanly. */
    public static String calmFace(int boldness) {
        return boldness >= BOLD_MIN ? "happy" : "closed_smile";
    }
}

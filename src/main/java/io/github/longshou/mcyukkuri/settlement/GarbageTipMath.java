package io.github.longshou.mcyukkuri.settlement;

/** Pure rocking and tipping physics for street garbage bins: repeated rams by one or more strays lower effective resistance. */
public final class GarbageTipMath {
    /** Ticks over which accumulated rocking momentum fades back to rest (12 s). */
    public static final int ROCK_DECAY_TICKS = 240;
    /** Max rams a stray attempts when a heavy bin is visibly rocking or giving way. */
    public static final int MAX_RAMS = 6;
    /** Baseline ram attempts when the bin barely budges. */
    public static final int BASE_RAMS = 3;
    /** Minimum effective resistance even when heavily rocked. */
    public static final double MIN_RESIST = 0.45;

    private GarbageTipMath() {}

    /** Decayed rocking impulse left {@code elapsedTicks} after the last ram. */
    public static double remainingImpulse(double impulse, long elapsedTicks) {
        if (impulse <= 0 || elapsedTicks >= ROCK_DECAY_TICKS) return 0;
        long age = Math.max(0L, elapsedTicks);
        return impulse * (1.0 - (double) age / ROCK_DECAY_TICKS);
    }

    /** Resistance reduction earned by the bin's current rocking momentum (persistent adult rams rock heavy bins over; babies stay below MIN_RESIST). */
    public static double rockDrop(double decayedImpulse) {
        return Math.min(1.65, 0.68 * Math.max(0.0, decayedImpulse));
    }

    /** Effective tipping resistance given the bin's item load and accumulated rocking impulse. */
    public static double effectiveResist(int load, double decayedImpulse) {
        double base = 1.0 + 0.05 * Math.max(0, load);
        return Math.max(MIN_RESIST, base - rockDrop(decayedImpulse));
    }

    /** Whether a stray keeps ramming after {@code rams} hits: up to {@link #MAX_RAMS} if rocking or moving the bin. */
    public static boolean canKeepRamming(int rams, double decayedImpulse, double expectedPush, double effResist) {
        int cap = decayedImpulse > 0.1 || expectedPush >= 0.45 * effResist ? MAX_RAMS : BASE_RAMS;
        return rams < cap;
    }
}

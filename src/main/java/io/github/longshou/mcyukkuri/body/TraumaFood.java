package io.github.longshou.mcyukkuri.body;

/**
 * Pure arithmetic of the weak-line food balance ({@link BodyLife#remainsFood}): the filling a wounded body had when it crossed the
 * weak line, less what later bites swallowed and leaks let out. Whatever kills the body afterwards (including internal toxin, mould,
 * burn or core-dying paths) leaves that balance; attrition (starvation, freezing, magic, wither) does not record one.
 */
final class TraumaFood {
    private TraumaFood() {}

    /** Whether a non-terminal hit updates the weak-line balance: any physical strike, or any non-attrition internal hit (leak, toxin, mould, burn, spice). */
    static boolean tracks(boolean strike, boolean internal, boolean attrition) {
        return strike || internal && !attrition;
    }

    /**
     * @param entry     the balance kept since the crossing, or negative when the body has not crossed yet
     * @param before    health ratio before the hit
     * @param after     health ratio after the hit
     * @param bite      the hit is a bite (the crossing bite counts what it left)
     * @param taken     portions this hit took out of an already-crossed body (a swallowed bite, a leak), else 0
     * @return the new balance, negative while the body is above the weak line
     */
    static float next(float entry, float capacity, float before, float after, boolean bite, float taken, float weakRatio) {
        if (entry >= 0) return Math.max(0, entry - taken);
        if (after > weakRatio) return -1;
        return capacity * (bite ? after : Math.min(before, weakRatio));
    }

    /** Food balance frozen when a core-dying or terminal path begins: keeps the weak-line balance if already crossed. */
    static float freeze(float entry, float capacity, float healthRatio) {
        return entry >= 0 ? entry : capacity * healthRatio;
    }
}

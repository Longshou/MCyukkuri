package io.github.longshou.mcyukkuri.body;

/**
 * Pure arithmetic of the weak-line food balance ({@link BodyLife#remainsFood}): the filling a wounded body had when it crossed the
 * weak line, less what later bites swallowed and leaks let out. Whatever kills the body afterwards leaves that balance.
 */
final class TraumaFood {
    private TraumaFood() {}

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
}

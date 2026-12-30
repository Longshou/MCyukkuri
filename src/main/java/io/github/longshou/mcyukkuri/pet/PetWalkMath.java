package io.github.longshou.mcyukkuri.pet;

/** Pure walk-distance and mood math for owner-led pet walks (no Minecraft types). */
public final class PetWalkMath {
    /**
     * Blocks of owner-led walking before a pet first voices joy ({@code walk_enjoy}):
     * happy/warm/calm pets speak after a short stroll (~24-40 blocks); uneasy/stressed ones take longer (~64-96 blocks);
     * distressed pets stay quiet until calmer.
     */
    public static double enjoyDistance(boolean joy, float unease, float stress, double warm, int friendliness) {
        if (unease >= 65f || stress >= 65f) return Double.POSITIVE_INFINITY;
        double moodPenalty = Math.max(0.0, unease) * 0.6 + Math.max(0.0, stress) * 0.5;
        double temperBonus = (joy ? 14.0 : 0.0) + warm * 8.0 + Math.clamp((friendliness - 50) / 50.0, -1.0, 1.0) * 6.0;
        return Math.clamp(46.0 + moodPenalty - temperBonus, 24.0, 96.0);
    }

    private PetWalkMath() {}
}

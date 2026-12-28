package io.github.longshou.mcyukkuri.social;

/** Pure weighing math for everyday social leisure (singing, dancing, exercise, and calm nuzzle worries). No Minecraft types. */
public final class LeisureMath {
    /** Boredom from which ordinary idle leisure (singing, dancing, exercise) may be offered. */
    public static final int LEISURE_BOREDOM_FROM = 30;

    private LeisureMath() {}

    /** Mild worry penalty (0..14) that lowers optional leisure wishes without forbidding them while calm. */
    public static double worryPenalty(float unease) {
        return 14 * Math.clamp(unease / 70.0, 0, 1);
    }

    /** Ordinary desire strength for idle singing, dancing or exercise: rises with boredom, eases down with mild worry and at night. */
    public static double leisureWant(double boredom, float unease, boolean night) {
        if (boredom < LEISURE_BOREDOM_FROM) return 0;
        return Math.max(0, 14 + 0.32 * Math.clamp(boredom, 0, 100) - worryPenalty(unease) - (night ? 8 : 0));
    }

    /** Plain lonely nuzzle desire strength: affection and trust raise it, mild worry lowers it (comforting distressed kin uses its own path). */
    public static double nuzzleWant(double affection, double trust, float unease) {
        return Math.max(0, 35 + 0.30 * Math.clamp(affection, 0, 100) + 0.08 * Math.clamp(trust, 0, 100) - worryPenalty(unease));
    }
}

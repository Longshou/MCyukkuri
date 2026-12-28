package io.github.longshou.mcyukkuri.social;

/** Pure weighing math for everyday social leisure (singing, dancing, exercise, joining, and calm nuzzle worries). No Minecraft types. */
public final class LeisureMath {
    /** Boredom from which ordinary idle leisure (singing, dancing, exercise) may be offered. */
    public static final int LEISURE_BOREDOM_FROM = 30;
    /** Unease where optional leisure begins to fade out; reaches 0 at {@link #leisureUneaseEnd}. */
    public static final double UNEASE_FADE_START = 35.0;
    /** Leisure session cooldown duration used to ease joining weight back up. */
    public static final int JOIN_COOLDOWN_SPAN = 600;

    private LeisureMath() {}

    /** Upper end of unease where optional leisure fades out: about 35..55, shifted by boldness and self-control. */
    public static double leisureUneaseEnd(int boldness, int selfControl) {
        return Math.clamp(45.0 + 0.10 * (boldness - 50) + 0.10 * (selfControl - 50), 35.0, 55.0);
    }

    /** Smooth allowance factor in [0, 1]: full at or below 35, fading to 0 at {@link #leisureUneaseEnd}. */
    public static double leisureEaseFactor(float unease, int boldness, int selfControl) {
        double end = leisureUneaseEnd(boldness, selfControl);
        if (unease >= end) return 0.0;
        if (unease <= UNEASE_FADE_START) return 1.0;
        return (end - unease) / (end - UNEASE_FADE_START);
    }

    /** Mild worry drag (0..6) before the 35..55 fade-out interval. */
    public static double worryPenalty(float unease) {
        return 6.0 * Math.clamp(unease / UNEASE_FADE_START, 0, 1);
    }

    /** Ordinary desire strength for idle singing, dancing or exercise: rises with boredom, fades out with worry (35..55 by boldness/self-control), eases at night. */
    public static double leisureWant(double boredom, float unease, int boldness, int selfControl, boolean night) {
        if (boredom < LEISURE_BOREDOM_FROM) return 0;
        double ease = leisureEaseFactor(unease, boldness, selfControl);
        if (ease <= 0) return 0;
        return Math.max(0, (14 + 0.32 * Math.clamp(boredom, 0, 100) - worryPenalty(unease) - (night ? 8 : 0)) * ease);
    }

    /** Plain lonely nuzzle desire strength: affection and trust raise it, worry fades it out (comforting distressed kin uses its own path). */
    public static double nuzzleWant(double affection, double trust, float unease, int boldness, int selfControl) {
        double ease = leisureEaseFactor(unease, boldness, selfControl);
        if (ease <= 0) return 0;
        return Math.max(0, (35 + 0.30 * Math.clamp(affection, 0, 100) + 0.08 * Math.clamp(trust, 0, 100) - worryPenalty(unease)) * ease);
    }

    /** Falling join weight during an active leisure cooldown (welcome home ignores cooldown). */
    public static double joinWant(double attachment, int cooldown, boolean welcome) {
        double base = 65 + 0.15 * Math.clamp(attachment, 0, 100);
        if (welcome || cooldown <= 0) return base;
        double rest = Math.clamp(cooldown / (double) JOIN_COOLDOWN_SPAN, 0, 1);
        return Math.max(0, base * (1.0 - 0.70 * rest));
    }
}

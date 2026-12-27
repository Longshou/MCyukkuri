package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;

/**
 * Gradual read-time temper shift for any eligible Reimu growing fat ({@code fatness} in [0, 1]).
 * Never mutates innate or learned axes, so other species and offspring inheritance remain untouched,
 * and returning {@code fatness} to 0 restores the original reading at once.
 * A kind individual shifts less than an average or harsh one, yet noticeably.
 */
public final class FatReimuShift {
    private static final double FRIENDLINESS_DROP = 50.0;
    private static final double SELF_CONTROL_DROP = 45.0;
    private static final double BOLDNESS_RISE = 25.0;
    private static final double ATTACHMENT_DROP = 20.0;
    private static final double KINDNESS_SOFTENING = 0.40;

    private FatReimuShift() {}

    /** Strength in [0, 1] scaled by fatness and softened (never erased) by underlying friendliness. */
    public static double strength(double fatness, int baseFriendliness) {
        double fat = Math.clamp(fatness, 0.0, 1.0);
        if (fat <= 0.0) return 0.0;
        double kindness = Temperament.ramp(baseFriendliness, 20, 85);
        return fat * (1.0 - KINDNESS_SOFTENING * kindness);
    }

    /** Returns the shifted axis value clamped to [0, 100]; callers still clamp to form bounds. */
    public static int apply(Trait trait, int baseValue, double fatness, int baseFriendliness) {
        double s = strength(fatness, baseFriendliness);
        if (s <= 0.0) return baseValue;
        double delta = switch (trait) {
            case FRIENDLINESS -> -FRIENDLINESS_DROP * s;
            case SELF_CONTROL -> -SELF_CONTROL_DROP * s;
            case BOLDNESS -> BOLDNESS_RISE * s;
            case ATTACHMENT -> -ATTACHMENT_DROP * s;
            case INTELLIGENCE -> 0.0;
        };
        return (int) Math.clamp(Math.round(baseValue + delta), 0, 100);
    }
}

package io.github.longshou.mcyukkuri.social;

import java.util.Locale;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure competing weight for a kept pet's habitual distance from strays.
 * Reads only facts that actually exist today (age stage, general obedience, dirt/junk/badge, observer's own dirt,
 * existing closeness, temperament, baby loneliness and whether the stray approaches warmly). Persistent stray-specific
 * owner lessons and shop-stay duration are not stored yet.
 * Most pets keep away from most strays; kindness, curiosity, loneliness, friendly approach or existing bonds pull the
 * other way so friendships can still begin. Spoken disgust stays gated by temperament and pride.
 */
public final class StrayDislike {
    public enum Style {
        NONE, DISTANCE_ONLY, SPEAK;
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public record Inputs(boolean pet, boolean stray, boolean kinOrMate, int closeness, int observerDirt,
                         int peerDirt, boolean peerJunk, boolean peerNoBadge, int obedience, double grown,
                         boolean lonely, boolean friendlyApproach, Temperament temperament, double esteem) {}

    public record Result(double distaste, double keepDistance, Style style) {
        public static final Result NONE = new Result(0, 0, Style.NONE);
        public boolean avoids() { return style != Style.NONE; }
        public boolean speaks() { return style == Style.SPEAK; }
    }

    /** Below this distaste the pet neither keeps special distance nor speaks against the stray. */
    public static final double AVOID_FLOOR = 0.20;
    /** Closeness at which an existing bond completely outweighs the habitual distaste. */
    public static final double BOND_OUTWEIGHS = 16;

    private StrayDislike() {}

    /** Competing score for backing away (38..60): always below {@code answerWant()} (72..89) so greetings are answered. */
    public static double avoidScore(double distaste) { return 32 + 28 * Math.clamp(distaste, 0, 1); }

    /** Score reduction applied to initiating a friendly greeting toward a stray. */
    public static double greetPenalty(double distaste) { return 22 * Math.clamp(distaste, 0, 1); }

    public static Result weigh(Inputs in) {
        if (!in.pet() || !in.stray() || in.kinOrMate()) return Result.NONE;
        double bondKeep = 1.0 - ramp(in.closeness(), 0, BOND_OUTWEIGHS);
        if (bondKeep <= 0) return Result.NONE;
        var t = in.temperament();
        double habit = 0.55 + 0.25 * Math.clamp(in.grown(), 0, 1) + 0.20 * ramp(in.obedience(), 0, 100);
        double look = 0.35 + (in.peerNoBadge() ? 0.12 : 0) + 0.38 * ramp(in.peerDirt(), 0, 3)
                + (in.peerJunk() ? 0.20 : 0) - 0.22 * ramp(in.observerDirt(), 0, 3);
        double openness = 0.32 * ramp(t.friendliness(), 45, 95)
                + 0.16 * (1 - t.cocky()) * ramp(t.boldness(), 40, 90)
                + (in.lonely() ? 0.14 : 0)
                + (in.friendlyApproach() ? 0.18 : 0);
        double distaste = Math.max(0, habit * Math.clamp(look, 0, 1) - openness) * bondKeep;
        if (distaste < AVOID_FLOOR) return Result.NONE;
        double keepDistance = 2.5 + 3.0 * distaste + 0.8 * t.timid();
        double kindOrHigh = Math.max(ramp(t.friendliness(), 50, 75),
                Math.max(ramp(t.selfControl(), 55, 80), 0.5 * ramp(t.intelligence(), 60, 85) + 0.5 * ramp(t.selfControl(), 55, 80)));
        double pride = 0.45 * ramp(in.esteem(), 48, 68) + 0.35 * t.cocky() + 0.20 * ramp(t.boldness(), 45, 80);
        double speakScore = distaste * (0.40 + pride) - 0.85 * kindOrHigh;
        Style style = speakScore >= 0.35 ? Style.SPEAK : Style.DISTANCE_ONLY;
        return new Result(distaste, keepDistance, style);
    }
}

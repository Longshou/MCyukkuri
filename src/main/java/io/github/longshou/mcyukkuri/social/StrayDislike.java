package io.github.longshou.mcyukkuri.social;

import java.util.Locale;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure weight for a kept pet's upbringing toward strays: pets learn from owner and shop to keep away from strays and
 * view them as dirty, while existing bonds outweigh that habit. Whether distaste stays silent distance or is spoken aloud
 * follows the pet's own numbers (kind or high-control/high-intelligence pets only keep their distance; proud ones say it).
 */
public final class StrayDislike {
    public enum Style {
        NONE, DISTANCE_ONLY, SPEAK;
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public record Inputs(boolean pet, boolean stray, boolean kinOrMate, int closeness, int observerDirt,
                         int peerDirt, boolean peerJunk, boolean peerNoBadge, int obedience,
                         Temperament temperament, double esteem) {}

    public record Result(double distaste, double keepDistance, Style style) {
        public static final Result NONE = new Result(0, 0, Style.NONE);
        public boolean avoids() { return style != Style.NONE; }
        public boolean speaks() { return style == Style.SPEAK; }
    }

    /** Below this distaste the pet neither keeps special distance nor speaks against the stray. */
    public static final double AVOID_FLOOR = 0.20;
    /** Closeness at which an existing bond completely outweighs the taught distaste. */
    public static final double BOND_OUTWEIGHS = 16;

    private StrayDislike() {}

    public static Result weigh(Inputs in) {
        if (!in.pet() || !in.stray() || in.kinOrMate()) return Result.NONE;
        double bondKeep = 1.0 - ramp(in.closeness(), 0, BOND_OUTWEIGHS);
        if (bondKeep <= 0) return Result.NONE;
        double taught = 0.78 + 0.22 * ramp(in.obedience(), 0, 100);
        double look = 0.50 + (in.peerNoBadge() ? 0.10 : 0) + 0.25 * ramp(in.peerDirt(), 0, 3)
                + (in.peerJunk() ? 0.15 : 0) - 0.20 * ramp(in.observerDirt(), 0, 3);
        double distaste = taught * Math.clamp(look, 0, 1) * bondKeep;
        if (distaste < AVOID_FLOOR) return Result.NONE;
        var t = in.temperament();
        double keepDistance = 2.5 + 3.0 * distaste + 0.8 * t.timid();
        double kindOrHigh = Math.max(ramp(t.friendliness(), 50, 75),
                Math.max(ramp(t.selfControl(), 55, 80), 0.5 * ramp(t.intelligence(), 60, 85) + 0.5 * ramp(t.selfControl(), 55, 80)));
        double pride = 0.45 * ramp(in.esteem(), 48, 68) + 0.35 * t.cocky() + 0.20 * ramp(t.boldness(), 45, 80);
        double speakScore = distaste * (0.40 + pride) - 0.85 * kindOrHigh;
        Style style = speakScore >= 0.35 ? Style.SPEAK : Style.DISTANCE_ONLY;
        return new Result(distaste, keepDistance, style);
    }
}

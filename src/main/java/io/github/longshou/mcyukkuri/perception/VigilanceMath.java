package io.github.longshou.mcyukkuri.perception;

/** Pure math for {@link Vigilance}: how far looking around widens sight, and how long the widening lasts (project design, user 2026-12-05 张望=警戒). */
public final class VigilanceMath {
    private VigilanceMath() {}

    /**
     * Range-bonus window after the {@code look_around} clip ends (ticks): 80..200 (4..10 s), longer for a keener, more
     * skittish body. The cone widening uses the shorter {@link #coneHoldTicks}; this tail only carries the range bonus (M2).
     */
    public static int tailTicks(int boldness, int intelligence) {
        return (int) Math.round(80 + 70 * (1 - Sight.ramp(boldness, 20, 80)) + 50 * Sight.ramp(intelligence, 20, 80));
    }

    /** How long the cone stays widened once the clip ends (ticks): a brief 1-2 s hold, not the longer range tail. */
    public static int coneHoldTicks(int boldness) {
        return (int) Math.round(20 + 20 * (1 - Sight.ramp(boldness, 20, 80)));
    }

    /** Range multiplier while vigilant: 1.15..1.30, a keener and more skittish body watches farther; {@link Sight} itself caps the result. */
    public static double rangeMult(int boldness, int intelligence) {
        return 1.15 + 0.10 * (1 - Sight.ramp(boldness, 20, 80)) + 0.05 * Sight.ramp(intelligence, 20, 80);
    }

    /**
     * How long an idle wild body waits before its next look-around (ticks): 180..420 (9..21 s) shifted by boldness
     * (bold bodies scan rarely, timid ones often), shortened up to 35% while on edge ({@code unease}, 0..100).
     */
    public static int idleInterval(int boldness, double unease) {
        double base = 180 + 240 * Sight.ramp(boldness, 20, 80);
        return (int) Math.round(base * (1 - 0.35 * Math.clamp(unease / 100.0, 0, 1)));
    }
}

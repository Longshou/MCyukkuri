package io.github.longshou.mcyukkuri.perception;

/** Pure math for {@link Vigilance}: how far looking around widens sight, and how long the widening lasts (project design, user 2026-12-05 张望=警戒). */
public final class VigilanceMath {
    private VigilanceMath() {}

    /**
     * Range-bonus window after the {@code look_around} clip ends (ticks): 80..200 (4..10 s), longer for a keener, more
 * skittish body. The tail carries the range bonus ahead (see {@link Sight#watching}); no cone is ever widened.
     */
    public static int tailTicks(int boldness, int intelligence) {
        return (int) Math.round(80 + 70 * (1 - Sight.ramp(boldness, 20, 80)) + 50 * Sight.ramp(intelligence, 20, 80));
    }

    /**
     * How far the head swings to either side of where the look started during a look-around (degrees): 45 (bold) to 70
     * (timid), under the 75 the head may turn off the body. The swing moves the forward watch triangle, so a timid body
     * covers about 260 degrees over a look and a bold one about 170; the back is never covered.
     */
    public static double sweepAmplitude(int boldness) {
        return 70 - 25 * Sight.ramp(boldness, 20, 80);
    }

    /** One left-right-left sweep takes this long (ticks): 50 (timid, quick) to 76 (bold, unhurried), slower than the head turns (10 degrees a tick) at the widest swing. */
    public static int sweepPeriod(int boldness) {
        return (int) Math.round(50 + 26 * Sight.ramp(boldness, 20, 80));
    }

    /**
     * Head yaw offset (degrees) from the look's starting heading {@code elapsed} ticks in; {@code side} is +1 or -1, which way it
     * swings first. One sweep, then the head rests on the starting heading for what is left of the look, so a look ends facing
     * where it began (the body does not end up turned half way round).
     */
    public static double sweepOffset(int elapsed, int boldness, int side) {
        int period = sweepPeriod(boldness);
        return elapsed >= period ? 0 : side * sweepAmplitude(boldness) * Math.sin(2 * Math.PI * elapsed / period);
    }

    /** Seen nearer than this (blocks), a danger leaves no time for a startle beat (a hunting flier closes about 0.2 block a tick, so
     *  the longest beat, 16 ticks, costs about 3 blocks and a dive faster than that): the body bolts at once. */
    public static final double STARTLE_MIN_DISTANCE = 10;

    /** How long a body stands startled on first spotting a danger while watching (ticks): 10 (timid, flinches off at once) to 16 (bold, stares a moment). */
    public static int startleTicks(int boldness) {
        return (int) Math.round(10 + 6 * Sight.ramp(boldness, 20, 80));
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

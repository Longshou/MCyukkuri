package io.github.longshou.mcyukkuri.motor.geom;

/**
 * The way of a body thrown off its balance: it totters after its own speed, every step as long as the speed it still has, and every
 * planted step takes its footing off that speed until it stands. Blocks a step; no Minecraft types.
 */
public final class Stumble {
    /** This many footings of speed a body always takes on its feet; past it the odds of losing them rise with every further one. */
    private static final double STEADY = 2.5, HELPLESS = 5.5;

    private Stumble() {}

    /** The length of every step it takes before its footing holds; none when the first already does. */
    public static double[] steps(double speed, double footing) {
        int count = speed <= 0 ? 0 : (int) Math.ceil(speed / footing - 1E-9);
        var steps = new double[count];
        for (int i = 0; i < count; i++) steps[i] = speed - i * footing;
        return steps;
    }

    /** How likely it is to end on its rump instead of on its feet, 0..1. */
    public static double fall(double speed, double footing) {
        return Math.clamp((speed / footing - STEADY) / (HELPLESS - STEADY), 0, 1);
    }

    /** The share of a step covered when {@code part} (0..1) of its time has passed: off the ground softly, planted softly. */
    public static double stride(double part) { return .5 - .5 * Math.cos(Math.PI * Math.clamp(part, 0, 1)); }
}

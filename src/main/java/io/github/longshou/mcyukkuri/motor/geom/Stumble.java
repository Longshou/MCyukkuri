package io.github.longshou.mcyukkuri.motor.geom;

/**
 * The way of a body that was shoved: it slides on its sole, fastest at first, and its footing brakes it to a stand. Speeds and footings
 * are blocks a step ({@link #STEP} ticks); no Minecraft types.
 */
public final class Stumble {
    /** This many footings of speed a body takes standing; past it it is thrown off its balance, and the odds of losing it rise with every further one. */
    private static final double STEADY = 2.5, HELPLESS = 5.5;
    /** Ticks in which the footing takes one footing off the speed. */
    private static final int STEP = 4;
    /** How much harder a body brakes once it has thrown itself forward again or sits on its rump. */
    private static final double BRACED = 2.5;

    private Stumble() {}

    /** Whether such a shove throws the body off its balance; a weaker one only rocks it. */
    public static boolean thrown(double speed, double footing) { return speed > STEADY * footing; }

    /** How likely a body ends on its rump instead of on its feet, 0..1. */
    public static double fall(double speed, double footing) {
        return Math.clamp((speed / footing - STEADY) / (HELPLESS - STEADY), 0, 1);
    }

    /** Blocks a tick at the start. */
    public static double launch(double speed) { return speed / STEP; }

    /** Blocks a tick after one more tick of braking. */
    public static double brake(double pace, double footing, boolean braced) {
        return Math.max(0, pace - footing / (STEP * STEP) * (braced ? BRACED : 1));
    }

    /** How far (blocks) a shove carries a body that braces itself after {@code brace} ticks. */
    public static double way(double speed, double footing, int brace) {
        double way = 0, pace = launch(speed);
        for (int tick = 1; pace > 0; tick++) { way += pace; pace = brake(pace, footing, tick >= brace); }
        return way;
    }
}

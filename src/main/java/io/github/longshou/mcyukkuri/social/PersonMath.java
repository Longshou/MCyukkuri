package io.github.longshou.mcyukkuri.social;

/**
 * What a person near by is to one body, as plain numbers: the attitude it takes, how much room it wants and how far the person is on its
 * mind. Every input is an existing value of the body (its wariness of this very person, its boldness, its bond) or something it perceives.
 */
public final class PersonMath {
    /** {@code EASY}: a familiar one, or nobody to mind. */
    public enum Attitude { EASY, CURIOUS, WARY, KEEP_OFF, GUARD, INGRATIATE }

    /**
     * @param wary     its wariness of this person now ({@link SocialDisposition#humanWariness}), 0-1
     * @param quiet    how used it has grown to a person that does nothing, 0-1
     * @param familiar the bond to this person, 0-1
     * @param care     how much it has to look after near the person (its own young, its home), 0-1, weighed with its attachment
     * @param offered  food in the person's hand, weighed with its hunger, 0-1
     */
    public record Reading(double wary, double quiet, double familiar, double bold, double curious, double care, double offered, double distance) {
        double felt() { return wary * (1 - .55 * quiet); }
    }

    /** The attitude it already takes gives way only to one this much stronger, so a value on the edge does not flicker. */
    private static final double HOLD = .07;
    /** The least felt wariness or mindedness at which a body is treated as afraid of a person. */
    public static final double FEARED = .45;
    /** The room (blocks) the most wary body wants round itself. */
    private static final double ROOM = 7;
    /** Past its room a person fades from the mind over this distance (blocks). */
    private static final double FADES = 9;

    private PersonMath() {}

    public static Attitude attitude(Reading r, Attitude held) {
        Attitude best = held;
        double most = held == null ? Double.NEGATIVE_INFINITY : want(held, r) + HOLD;
        for (var a : Attitude.values()) {
            double want = want(a, r);
            if (want > most) { best = a; most = want; }
        }
        return best;
    }

    static double want(Attitude a, Reading r) {
        double felt = r.felt();
        return switch (a) {
            case EASY -> .22 + .75 * r.familiar - .45 * felt + .12 * r.quiet;
            case CURIOUS -> .18 + .40 * r.curious - .55 * felt - .20 * r.quiet;
            case WARY -> .12 + .50 * felt * (1 - .4 * r.familiar);
            case KEEP_OFF -> .95 * felt - .22 * r.bold - .08;
            case GUARD -> r.care <= 0 ? -1 : r.care * (.25 + .60 * r.bold) + .15 * felt * r.care - .35 * r.familiar;
            case INGRATIATE -> r.offered <= 0 ? -1 : .15 + .75 * r.offered - .30 * felt;
        };
    }

    /** How near (blocks) the person may come before it wants more room: nothing for a trusted one, most for the frightened. */
    public static double room(double wary, double quiet) {
        return ROOM * SocialDisposition.ramp(wary, .35, .9) * (1 - .55 * quiet);
    }

    /**
     * How much the person holds its attention, 0-1: all of its wariness inside its room, less with distance and with quiet, and a person
     * it has lost from sight and cannot place stays on its mind.
     */
    public static double alert(double wary, double quiet, double distance) {
        double room = room(wary, quiet);
        return Math.clamp(wary * (1 - .55 * quiet) * (1 - SocialDisposition.ramp(distance, room + 1, room + 1 + FADES)), 0, 1);
    }

    /** What is left of a want while a person is on its mind: {@code openness} says how safe the body has to feel for that act. */
    public static double ease(double openness, double alert) { return 1 - Math.clamp(openness, 0, 1) * alert; }

    /** How strongly it wants its room back; pressed hard, that comes before its errands ({@link #URGENT_PRESS}). */
    public static double keepOffWant(double press) { return 48 + 44 * press; }
    public static final double URGENT_PRESS = .5;

    /** Ticks a still person needs until the body is used to it: half a minute for a bold one, two and a half for a timid one. */
    public static int settling(double bold) { return (int) Math.round(3000 - 2400 * bold); }

    /** Advances habituation ticks only while the same person is perceived awake; absence or sleep cools it back toward zero. */
    public static long advanceQuiet(long quietTicks, long elapsed, boolean perceivedAwake, int settling) {
        if (elapsed <= 0) return Math.clamp(quietTicks, 0, settling);
        long next = perceivedAwake ? quietTicks + elapsed : quietTicks - elapsed;
        return Math.clamp(next, 0, settling);
    }

    /** How long it stands and looks at a person it has just noticed (ticks). */
    public static int look(double wary) { return 20 + (int) Math.round(50 * wary); }

    /** True while a known harmer has not yet settled into calm presence. */
    public static boolean activeHarm(boolean knowsHarmer, double quiet) { return knowsHarmer && quiet < 1; }

    /** Whether a body's current attitude and felt wariness toward a person amount to fear (blocks play and contests). */
    public static boolean afraid(Attitude attitude, double wary, double quiet, double press) {
        return attitude == Attitude.KEEP_OFF
                || attitude == Attitude.WARY && (wary * (1 - .55 * quiet) >= FEARED || press > 0);
    }
}

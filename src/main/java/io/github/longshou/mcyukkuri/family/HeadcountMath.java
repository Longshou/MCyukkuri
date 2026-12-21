package io.github.longshou.mcyukkuri.family;

/**
 * The pure numbers of a parent's headcount (no entity types): how long a child she saw stays counted, how long a missing one goes
 * unnoticed, whether the count she can make notices a gap, and what she does about it. Every value is an interval moved by
 * personality, none a switch; the three bounds are in {@code FEATURES} (家庭清点).
 */
public final class HeadcountMath {
    public enum Choice { WAIT, SEARCH, LEAVE }

    /** What a decision read: the weight of the child to her, the pressure she is under, the will left, the choice and the wait it asks. */
    public record Decision(Choice choice, double weight, double pressure, double will, int waitTicks) {}

    /** The bit of {@code tried} for a wait already spent on a child. */
    public static final int TRIED_WAIT = 1, TRIED_SEARCH = 2;

    private HeadcountMath() {}

    /** Ticks a child she saw stays counted after it leaves her view, while it was last at her side: 60..160. */
    public static int grace(int intelligence) { return 60 + (100 - clamp(intelligence)); }

    /** Ticks before a child she counted and no longer sees is missed: 100..400, shorter for the attached and the clever. */
    public static int notice(int attachment, int intelligence) { return 100 + 2 * (100 - clamp(attachment)) + (100 - clamp(intelligence)); }

    /** She can tell that the number has changed only up to what she can count: past {@code cap} every number is "many". */
    public static boolean noticed(int perceived, int expected, int cap) { return Math.min(perceived, cap + 1) < Math.min(expected, cap + 1); }

    /** She can name who is missing only while the whole family is within what she can count. */
    public static boolean exact(int expected, int cap) { return expected <= cap; }

    public enum Gap { NONE, UNNAMED, NAMED }

    public static Gap gap(int perceived, int expected, int cap) {
        if (!noticed(perceived, expected, cap)) return Gap.NONE;
        return exact(expected, cap) ? Gap.NAMED : Gap.UNNAMED;
    }

    /** A cry can predate the first count. Consuming it never refreshes the underlying observation. */
    public static boolean cryDue(long now, long cry, long noticed) {
        return cry >= 0 && cry > noticed && now - cry < 900;
    }

    /** The original utterance must still be remembered and later than the previous watch. */
    public static boolean edgeCallDue(long now, long heard, long watched, long retention) {
        return heard > watched && now - heard < retention;
    }

    /** A wait order given side by side is not a reunion. Resolution consumes the separation. */
    public static boolean reunited(boolean apart, boolean contact, boolean clear, boolean near, boolean riding) {
        return apart && (contact || clear && near && !riding);
    }

    /** How much the child weighs on her: her attachment, more for one that cannot follow on its own. */
    public static double weight(int attachment, boolean needsCarry) { return clamp(attachment) + (needsCarry ? 25 : 0); }

    /** What is left of her weight once the pressure of the day is set against it; self-control keeps part of the weight from yielding. */
    public static double will(double weight, double pressure, int selfControl) { return weight - pressure * (1 - clamp(selfControl) / 200.0); }

    /** Friendly and clever parents act on a smaller will: the bounds move, they are not exact lines. */
    private static double shift(int friendliness, int intelligence) { return ((clamp(friendliness) - 50) + (clamp(intelligence) - 50)) * .1; }

    /**
     * The choice for one missing child: search when her will is high, wait while it is middling, leave when it is low. A wait already spent
     * (a bit of {@code tried}) is not chosen again and the will after it is lower by 15; a search already walked is not walked again.
     */
    public static Decision choose(int attachment, boolean needsCarry, double pressure, int selfControl, int friendliness, int intelligence, int tried) {
        double weight = weight(attachment, needsCarry);
        double will = will(weight, pressure, selfControl) - ((tried & TRIED_WAIT) != 0 ? 15 : 0);
        double shift = shift(friendliness, intelligence);
        Choice choice = will >= 70 - shift && (tried & TRIED_SEARCH) == 0 ? Choice.SEARCH
                : will >= 35 - shift && (tried & TRIED_WAIT) == 0 ? Choice.WAIT : Choice.LEAVE;
        return new Decision(choice, weight, pressure, will, waitTicks(selfControl));
    }

    /** How long she stands and calls before she chooses again: 300..900 ticks. */
    public static int waitTicks(int selfControl) { return 300 + 6 * clamp(selfControl); }

    /** How long a parent who saw her child leave exploring waits before worrying: 1800..5600 ticks, shorter for the attached, timid or uneasy. */
    public static int exploreWaitTicks(int attachment, int selfControl, int boldness, float unease) {
        double calm = (clamp(selfControl) + clamp(boldness)) / 200.0;
        double worry = clamp(attachment) / 100.0 * 0.6 + Math.clamp(unease / 100.0, 0, 1) * 0.4;
        return (int) Math.clamp(Math.round(3200 + 2400 * calm - 1400 * worry), 1800, 5600);
    }

    /** Where in the ramp the pull to go back stands, 0 before {@code lo} and 1 from {@code hi} on (not a timer: it only rises). */
    public static double ramp(long elapsed, int lo, int hi) {
        if (elapsed <= lo) return 0;
        return elapsed >= hi ? 1 : (double) (elapsed - lo) / (hi - lo);
    }

    /** The ramp starts after 160..360 ticks and tops out 600 ticks later: the attached turn back sooner, without stalling minutes on a ferry. */
    public static int returnLo(int attachment) { return 160 + 2 * (100 - clamp(attachment)); }

    public static int returnHi(int attachment) { return returnLo(attachment) + 600; }

    /** The 4x4 block region a position lies in, as one key: a sound from another region is new evidence, the same one is not. */
    public static long region(int x, int z) { return ((long) (x >> 2) << 32) ^ (z >> 2 & 0xffffffffL); }

    private static int clamp(int value) { return Math.clamp(value, 0, 100); }
}

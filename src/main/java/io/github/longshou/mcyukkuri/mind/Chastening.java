package io.github.longshou.mcyukkuri.mind;

/**
 * The numbers of a discipline aftermath (docs/FEATURES.md 管教余波), pure: how a scold, slight or blow from its owner opens on this
 * individual, how strong and how long the course it leaves is, where its recovery ladder ({@link CourseFaces#LADDER}) starts and how
 * long each rung holds before a kindness may lift it one rung. {@code recovery} is FaceRules.recovery (.49 carefree to 2.37 clinging,
 * impulsive and uneasy).
 */
final class Chastening {
    private Chastening() {}

    /** Ticks a rung holds at least before a kindness lifts it, for an individual of usual recovery (1): 3 s, 1.5-7 s across characters. */
    static final int HOLD = 60;
    /** How much each further scold in a row adds to the strength of the course. */
    static final float ESCALATION = .15f;
    /** From this intelligence a pet scolded out of its happiness understands why at once (shame) instead of staring blankly. */
    static final int UNDERSTANDS = 60;
    /** The usual whole length of an aftermath at the weakest and the strongest discipline (30 s to 3 min before the character shift). */
    static final float SHORTEST = 600, LONGEST = 3600;
    /** The cautious tail after a forgiven penance: 20 s to 80 s by the owner dread, before the character shift. */
    static final float TAIL_CALM = 400, TAIL_DREAD = 1600;

    /**
     * How much the scolded pet shrinks rather than endures, 0-1: its timidity (boldness 20-80) and its dread of the owner (0-.6) in
     * equal parts. From .5 it shrinks and the aftermath is a fright; below it braces and the aftermath is sorrow.
     */
    static float shrink(int boldness, double dread) {
        float timid = 1 - ramp(boldness, 20, 80);
        return .5f * timid + .5f * ramp((float) dread, 0, .6f);
    }

    static boolean shrinks(int boldness, double dread) { return shrink(boldness, dread) >= .5f; }

    /**
     * The rung the course starts on: a second scold, a blow after a scold or any blow is the wail (0); a first scold leaves the
     * enduring one teary at the side (1) and the shrinking one by its own sorrow ({@code sadLean} from CourseFaces.STRONG cries).
     */
    static int entry(int beat, boolean blow, boolean shrinks, float sadLean) {
        if (blow || beat >= 2) return 0;
        return shrinks && sadLean >= CourseFaces.STRONG ? 0 : 1;
    }

    /** Strength of the course after one more scold in a row: never below the act itself, one step up from where it was. */
    static float escalate(float strength, float act) { return Math.min(1, Math.max(strength + ESCALATION, act)); }

    /** The whole course in ticks before its own +-10%: the strength picks 30 s-3 min, the character shifts it. */
    static float length(float power, float recovery) { return (SHORTEST + (LONGEST - SHORTEST) * Math.clamp(power, 0, 1)) * recovery; }

    /** The cautious tail after forgiveness in ticks: longer the more the pet dreads its owner, shifted by its character. */
    static float tail(double dread, float recovery) {
        return (TAIL_CALM + (TAIL_DREAD - TAIL_CALM) * (float) Math.clamp(dread, 0, 1)) * recovery;
    }

    /** The least ticks a rung shows before the next kindness may lift it. */
    static int hold(float recovery) { return Math.round(HOLD * recovery); }

    /**
     * The rung a kindness leaves the body on: one up when the rung has held its minimum, else the same; never more than one, never
     * down, never past the top.
     */
    static int step(int rung, long held, int minHold) {
        return held >= minHold && rung < CourseFaces.LADDER.size() - 1 ? rung + 1 : rung;
    }

    /** A pet scolded out of its happiness: does it see why at once? */
    static boolean understands(int intelligence) { return intelligence >= UNDERSTANDS; }

    private static float ramp(float x, float a, float b) { return Math.clamp((x - a) / (b - a), 0f, 1f); }
}

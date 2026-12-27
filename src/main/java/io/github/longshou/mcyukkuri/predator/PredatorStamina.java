package io.github.longshou.mcyukkuri.predator;

/**
 * The three energy lines of a hungry hunter, as ranges that personality and hunger move. Above the hunt line it pounces; between the
 * rest line and the hunt line it is hungry but too spent to pounce and prowls; below the rest line it lies down where it stands
 * until it can pounce again. A hunter already finishing a wounded prey within reach pushes below the flight landing line down to its
 * finish floor, then lands with enough stamina left to touch down safely instead of flying to zero. Pure arithmetic (no entity types),
 * so it can be tested.
 */
final class PredatorStamina {
    /** Unhurried hunt line: the ordinary hunter's stamina floor for a new hunt. */
    static final double HUNT_BASE = 30;
    /** How far a starving, bold hunter lowers it: it pounces a little more spent, never below the 20 energy floor of the idle pass. */
    static final double HUNT_SHIFT = 6;
    /** Rest line of the most timid hunter; the boldest rests {@link #REST_SPAN} lower, never under the landing line of its flights. */
    static final double REST_TIMID = 20, REST_SPAN = 5;
    /** Finish floor of the most timid hunter; the boldest presses {@link #FINISH_SPAN} lower, keeping margin above zero for a bite and safe landing. */
    static final double FINISH_TIMID = 10, FINISH_SPAN = 4;

    private PredatorStamina() {}

    /** @param boldness 0-100; @param hunger 0 when not urgent .. 1 when starving. */
    static double huntLine(int boldness, double hunger) {
        return HUNT_BASE - HUNT_SHIFT * Math.clamp(hunger, 0, 1) * (.4 + .6 * boldShare(boldness));
    }

    static double restLine(int boldness) { return REST_TIMID - REST_SPAN * boldShare(boldness); }

    /** Lowest energy at which a hunter keeps finishing a wounded prey in reach before landing cleanly (timid 10 .. bold 6). */
    static double finishFloor(int boldness) { return FINISH_TIMID - FINISH_SPAN * boldShare(boldness); }

    private static double boldShare(int boldness) { return Math.clamp(boldness, 0, 100) / 100.0; }
    /** Stoops in a row without reaching it before a hunter gives a prey up: a bold one tries longer. */
    static int stoopPatience(int boldness) { return 4 + Math.round(Math.clamp(boldness, 0, 100) * .04f); }
}

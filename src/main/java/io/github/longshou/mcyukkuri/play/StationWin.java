package io.github.longshou.mcyukkuri.play;

/**
 * Pure rule for how long a won playground station stays the winner's first choice. The win is a fact the winner perceived, not a
 * reservation: it is only read when the body picks its next station, and the station's ordinary occupancy, wait budget and
 * give-up rules still apply. No Minecraft or entity types: unit-tested directly.
 */
public final class StationWin {
    /** Ticks after the gloat ends during which the win still counts (a walk back to the station plus its entry). */
    public static final int CARRY_AFTER_GLOAT = 600;

    private StationWin() {}

    /** Game time until which a win scored at {@code now} counts. */
    public static long until(long now, int gloatTicks) {
        return now + gloatTicks + CARRY_AFTER_GLOAT;
    }

    /** Whether the won station is still the first choice: in time, and still present, wanted and not given up on. */
    public static boolean carries(long now, long until, boolean present, boolean wanted, boolean givenUp) {
        return present && wanted && !givenUp && now <= until;
    }
}

package io.github.longshou.mcyukkuri.play;

/**
 * Pure rule for how long a won playground station stays the winner's first choice. The win is a fact the winner perceived, not a
 * reservation: it is only read when the body picks its next station, and the station's ordinary occupancy, wait budget and
 * give-up rules still apply. No Minecraft or entity types: unit-tested directly.
 */
public final class StationWin {
    /** Upper bound after gloating: habitat work can hold the body for 400 ticks before it can walk back to the station. */
    public static final int CARRY_AFTER_GLOAT = 600;

    private StationWin() {}

    /** Game time until which a win scored at {@code now} counts. */
    public static long until(long now, int gloatTicks) {
        return now + gloatTicks + CARRY_AFTER_GLOAT;
    }

    /** Whether the station is still wanted and available to try within the win's window. */
    public static boolean carries(long now, long until, boolean present, boolean wanted, boolean skipped) {
        return present && wanted && !skipped && now <= until;
    }
}

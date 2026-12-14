package io.github.longshou.mcyukkuri.life;

/** Pure rules for a den raid's waiting crew and for reading a keeper's warning. */
final class RaidCrew {
    private RaidCrew() {}

    /** Whether a waiting crew ends its watch: the scout's raid is over, or the raid's own deadline passed even if the scout stopped ticking. */
    static boolean watchOver(boolean scoutStillRaid, long now, long deadline) {
        return !scoutStillRaid || now >= deadline;
    }

    /** Whether a warning really outmatches the raider: the guard's puff is strictly bigger, or the defenders the raider can count
     *  outnumber the raider plus its visible crew; both counts are bounded by the raider's counting capacity. */
    static boolean outmatched(boolean puffBigger, int defenders, int crew, int countCap) {
        return puffBigger || Math.min(defenders, countCap) > Math.min(1 + crew, countCap);
    }
}

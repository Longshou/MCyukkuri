package io.github.longshou.mcyukkuri.family;

/** The pure rules of what a young believes about where a caregiver is, from its own sightings only (no entity types, no ledger). */
public final class KinSightingMath {
    private KinSightingMath() {}

    /** Within this many blocks of the door a sighting is on the doorstep: inside or out is told by the way she was heading (blocks). */
    public static final double DOOR_ZONE = 2;
    /** A sighting that moved less than this squared distance toward or away from the door is a stand-still (blocks squared). */
    private static final double STILL = .04;
    /** A young this close to its door (blocks) knows the way back and where she was last seen: the reach of its own comfort band, as {@link FamilySeparation#near}. */
    public static final double HOME_NEAR = 8;

    /**
     * Whether a sighting places her at home. Inside the home is at home and out of it is not, except on the doorstep, where the way
     * she was heading from the previous sighting decides: inside and walking toward the door she is going out, outside and walking
     * toward it she is coming in. A stand-still on the doorstep keeps the earlier belief. {@code doorThen} is NaN without a previous
     * sighting; both are squared distances to the door.
     */
    public static boolean placesAtHome(boolean inside, boolean onDoorstep, double doorNow, double doorThen, boolean believedHome) {
        if (!onDoorstep || Double.isNaN(doorThen)) return inside;
        if (Math.abs(doorNow - doorThen) < STILL) return inside || believedHome;
        return (doorNow < doorThen) == !inside;
    }

    /**
     * Whether a caregiver is not known to be gone and is not placed at the home a young stands at or near: the young then expects her
     * and, if no caregiver is near it, is lost. Its own memory is the only evidence: a death it never perceived does not make her gone.
     */
    public static boolean expectsAway(boolean gone, boolean placedAtHome, boolean youngNearHome) {
        return !gone && !(placedAtHome && youngNearHome);
    }

    /** She is gone to a young only after it came upon her remains or witnessed her death (confirmed) or gave up searching (moved on), and cannot see her now. */
    public static boolean gone(boolean seenNow, boolean confirmed, boolean movedOn) {
        return !seenNow && (confirmed || movedOn);
    }

    /**
     * An orphan to the young: it knows at least one caregiver is gone and every other recorded one is gone or one it never perceived
     * (that one does not exist for its decisions, so a father who died before it was born or far away does not keep it from being
     * orphaned or adopted).
     */
    public static boolean orphaned(boolean[] gone, boolean[] unknown) {
        boolean anyGone = false;
        for (int i = 0; i < gone.length; i++) {
            if (!gone[i] && !unknown[i]) return false;
            anyGone |= gone[i];
        }
        return anyGone;
    }

    /** Cut-stalk young with no perceived parent are orphaned until one is seen/heard; once perceived, the normal rule holds. */
    public static boolean orphaned(boolean bornDetached, boolean[] gone, boolean[] unknown) {
        if (bornDetached) {
            boolean allUnknown = true;
            for (boolean u : unknown) allUnknown &= u;
            if (allUnknown) return true;
        }
        return orphaned(gone, unknown);
    }

    /** A young is waiting for kin only when it last saw her leave: not for one it placed at home, and not for one it never saw. */
    public static boolean awaiting(boolean unseen, boolean confirmed, boolean movedOn, boolean placedAtHome) {
        return unseen && !confirmed && !movedOn && !placedAtHome;
    }
}

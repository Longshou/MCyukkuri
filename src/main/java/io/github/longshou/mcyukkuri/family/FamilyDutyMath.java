package io.github.longshou.mcyukkuri.family;

public final class FamilyDutyMath {
    private FamilyDutyMath() {}

    static double patrolRadius(int boldness, int attachment) {
        return 2 + .03 * boldness * (1 - .005 * attachment);
    }

    static int stationDwell(int selfControl) { return 60 + (int) Math.round(1.4 * selfControl); }
    static int lookEvery(int intelligence) { return 120 - (int) Math.round(.6 * intelligence); }
    static int insideCheckEvery(int attachment) { return 3 - (int) Math.round(.02 * attachment); }
    static int hungerBreak(int selfControl) { return 50 - (int) Math.round(.2 * selfControl); }
    static double watchStart(int attachment) { return .5 - .003 * attachment; }

    /** Ticks a newborn waits on an unattended catch hat before hopping out: a curious one soon, a timid one long. */
    public static int unattendedExitTicks(double curious, double timid) {
        return (int) Math.round(200 * (1 - .4 * curious + .6 * timid));
    }

    /** Pure unload ordering: newborns are lifted out first while a catcher can lift them; older young hop out first. */
    public static boolean assistFirst(boolean prefersLift, boolean canLift) {
        return prefersLift && canLift;
    }

    /** Only newborns keep the near follow limit when following a parent's call; every young still answers so the parent hears where it is. */
    public static boolean followsCall(boolean prefersLift, boolean heldBack) {
        return !prefersLift || !heldBack;
    }

    /** A parent may empty a placed catch hat only if it owns the hat or the ledger records its owner as dead. */
    public static boolean mayEmptyHat(boolean placedHat, boolean isOwner, boolean ownerDead) {
        return !placedHat || isOwner || ownerDead;
    }

    /** A homeless parent going on an errand beyond a newborn's reach takes it along unless another caregiver stays or the mouth hold blocks eating. */
    public static boolean carriesOnErrand(boolean hasHome, boolean needsCarry, boolean fetchedByOther,
                                          boolean otherParentStays, boolean beyondReach, boolean mouthBlocksMeal) {
        return !hasHome && needsCarry && !fetchedByOther && !otherParentStays && beyondReach && !mouthBlocksMeal;
    }

    public static int searchWaypoints(int attachment, int selfControl) {
        return 2 + (int) Math.round(.04 * (.6 * attachment + .4 * selfControl));
    }

    public static double searchSpread(int intelligence) { return 20 + .4 * intelligence; }
    /** Expanding search radius as a parent misses a child longer: grows continuously from {@code baseRadius} to {@code 3 * baseRadius}. */
    public static double searchRadius(double baseRadius, int worryTicks, int limitTicks, double exploreMultiplier) {
        double progress = limitTicks <= 0 ? 1.0 : Math.clamp((double) worryTicks / limitTicks, 0.0, 1.0);
        return Math.max(baseRadius, baseRadius * (1.0 + 2.0 * progress)) * Math.max(0.5, exploreMultiplier);
    }
    public static int beckonPatience(int attachment, int selfControl) { return 200 + 3 * attachment + 2 * selfControl; }

    static double[][] patrolOffsets(double radius, boolean hasMouth) {
        var angles = hasMouth ? new int[]{60, -60, 90, -90} : new int[]{45, 135, 225, 315};
        var offsets = new double[angles.length][2];
        for (int i = 0; i < angles.length; i++) {
            double angle = Math.toRadians(angles[i]);
            offsets[i] = new double[]{radius * Math.cos(angle), radius * Math.sin(angle)};
        }
        return offsets;
    }

    /** How far on from the last sighting she looks first (blocks), and how far the round about it turns before it begins again (degrees). */
    private static final double AHEAD = 8, TURN = 137.5;

    /**
     * The {@code n}th place to look for one that is not where it was last seen, as an offset from there: on the way it faced
     * ({@code yaw}), then to both sides of that and farther out, {@code fan} places in all; then null for home; then the same round
     * turned on. {@code radius}: the farthest she goes from the sighting.
     */
    static double[] searchPlace(float yaw, int n, int fan, double spread, double radius) {
        int round = n / (fan + 1), place = n % (fan + 1);
        if (place == fan) return null;
        double heading = Math.toRadians(yaw + 90 + TURN * round);
        return searchSweep(AHEAD * Math.cos(heading), AHEAD * Math.sin(heading), 0, radius, fan, spread)[place];
    }

    /** Desire score (0..74) for a relative hearing a trapped kin's help call, weighed against own hunger, energy, danger and bond. */
    public static double helpCallDesire(float nutrition, double energy, boolean endangered, boolean caregiverOrMate,
                                        boolean canMoveIndependently, double distance) {
        if (!canMoveIndependently || endangered || nutrition < 15f || energy < 15.0 || distance <= 3.0) return 0.0;
        double base = caregiverOrMate ? 72.0 : 52.0;
        double nutEase = Math.clamp((nutrition - 15.0) / 25.0, 0.0, 1.0);
        double energyEase = Math.clamp((energy - 15.0) / 25.0, 0.0, 1.0);
        return base * (0.45 + 0.55 * nutEase) * (0.55 + 0.45 * energyEase);
    }

    /** Headings and fan angles use the horizontal +X axis as zero. */
    public static double[][] searchSweep(double seenX, double seenZ, double fallbackHeading, double radius, int count, double spreadDeg) {
        double distance = Math.hypot(seenX, seenZ);
        double sightScale = distance > radius ? radius / distance : 1;
        double heading = distance < 1 ? fallbackHeading : Math.toDegrees(Math.atan2(seenZ, seenX));
        var offsets = new double[count][];
        offsets[0] = new double[]{seenX * sightScale, seenZ * sightScale};
        for (int i = 1; i < count; i++) {
            int step = (i + 1) / 2;
            int side = i % 2 == 1 ? 1 : -1;
            double angle = Math.toRadians(heading + side * spreadDeg * step / (count / 2));
            double reach = Math.min(radius, distance + 3 * step);
            offsets[i] = new double[]{reach * Math.cos(angle), reach * Math.sin(angle)};
        }
        return offsets;
    }
}

package io.github.longshou.mcyukkuri.interaction;

/**
 * The care wheel's hit testing in design units from the wheel centre (the screen scales design units to the window), shared by drawing
 * and by the pointer. Sector 0 is straight up and the sectors run clockwise; the actions of the open category fan out over the outer
 * ring around the category's own angle. The centre is a dead zone: the pointer there (or on a category, or on empty ring) selects nothing.
 */
public final class WheelGeometry {
    /** Dead zone radius, the inner ring (categories), the outer ring (actions). */
    public static final double DEAD = 26, INNER_FROM = 30, INNER_TO = 70, OUTER_FROM = 74, OUTER_TO = 118;
    private static final double FAN_STEP_MAX = 38, FAN_TOTAL_MAX = 174;

    /** NONE: nothing selected (dead zone, empty ring). GROUP: a category (opens its fan, never acts). ENTRY: an action. */
    public enum Kind { NONE, GROUP, ENTRY }

    public record Hit(Kind kind, int group, int entry) {
        public static final Hit NONE = new Hit(Kind.NONE, -1, -1);
    }

    private WheelGeometry() {}

    /** The centre angle of a sector in degrees: 0 is right, positive clockwise on screen, sector 0 straight up (-90). */
    public static double sectorMid(int index, int count) { return -90 + index * 360.0 / count; }

    public static double fanStep(int count) { return Math.min(FAN_STEP_MAX, FAN_TOTAL_MAX / count); }

    /** The centre angle of one of an open category's actions. */
    public static double fanMid(double groupMid, int count, int index) {
        double step = fanStep(count);
        return groupMid - step * count / 2 + step * (index + .5);
    }

    private static double apart(double a, double b) {
        return Math.abs(((a - b) % 360 + 540) % 360 - 180);
    }

    private static int sectorAt(double degrees, int count) {
        double step = 360.0 / count;
        double from = ((degrees + 90) % 360 + 360) % 360;
        return (int) Math.floor(from / step + .5) % count;
    }

    /**
     * @param sizes     the number of actions in each category, in drawing order
     * @param open      the category whose actions are fanned out, or -1 (the pointer's own category when it is on the inner ring)
     * @param twoRings  false for a single ring of direct actions
     */
    public static Hit hit(double dx, double dy, int[] sizes, int open, boolean twoRings) {
        double r = Math.hypot(dx, dy);
        int groups = sizes.length;
        if (r < DEAD || groups == 0 || r > OUTER_TO) return Hit.NONE;
        double degrees = Math.toDegrees(Math.atan2(dy, dx));
        if (!twoRings) return new Hit(Kind.ENTRY, sectorAt(degrees, groups), 0);
        if (r <= (INNER_TO + OUTER_FROM) / 2) return new Hit(Kind.GROUP, sectorAt(degrees, groups), -1);
        if (open < 0) return Hit.NONE;
        int count = sizes[open];
        double mid = sectorMid(open, groups), halfStep = fanStep(count) / 2;
        for (int i = 0; i < count; i++) {
            if (apart(degrees, fanMid(mid, count, i)) <= halfStep) return new Hit(Kind.ENTRY, open, i);
        }
        return Hit.NONE;
    }
}

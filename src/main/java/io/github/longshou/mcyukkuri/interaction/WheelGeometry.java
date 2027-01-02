package io.github.longshou.mcyukkuri.interaction;

/**
 * The care wheel's shape. Two kinds of length live here, on purpose apart: the pointer's <em>travel</em> (what the mouse has to move; it
 * alone decides what is chosen) and the <em>drawn</em> radii on a window 360 GUI pixels high, which leave the middle open so that the
 * body and its face stay visible. Sector 0 is straight up and the sectors run clockwise; the actions of the open category fan out over the
 * outer ring around the category's own angle. Off the open fan in the outer ring the direction chooses the category anew.
 */
public final class WheelGeometry {
    /** Travel: nothing is chosen inside the dead zone; categories up to the step, actions beyond it; the pointer stops at the rim. */
    public static final double DEAD = 26, STEP = 72, MAX = 117;
    /** Drawn: the open middle, the ring of categories, the ring of actions, and the outer edge of a single ring. */
    public static final double HOLE = 75, CATEGORY_FROM = 77, CATEGORY_TO = 113, ACTION_FROM = 115.5, ACTION_TO = 158, SINGLE_TO = 133;
    private static final double FAN_STEP_MAX = 34, FAN_TOTAL_MAX = 200, FAN_LONE = 50;

    /** NONE: nothing selected (dead zone). GROUP: a category (opens its fan, never acts). ENTRY: an action. */
    public enum Kind { NONE, GROUP, ENTRY }

    public record Hit(Kind kind, int group, int entry) {
        public static final Hit NONE = new Hit(Kind.NONE, -1, -1);
    }

    private WheelGeometry() {}

    /** The centre angle of a sector in degrees: 0 is right, positive clockwise on screen, sector 0 straight up (-90). */
    public static double sectorMid(int index, int count) { return -90 + index * 360.0 / count; }

    /** The angle one action of an open category takes. */
    public static double fanStep(int count) { return count == 1 ? FAN_LONE : Math.min(FAN_STEP_MAX, FAN_TOTAL_MAX / count); }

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

    /** The action of category {@code group} whose slice of the fan holds this direction, or -1. */
    private static int fanAt(double degrees, int group, int[] sizes) {
        int count = sizes[group];
        if (count == 0) return -1;
        double mid = sectorMid(group, sizes.length), half = fanStep(count) / 2;
        for (int i = 0; i < count; i++) if (apart(degrees, fanMid(mid, count, i)) <= half) return i;
        return -1;
    }

    /**
     * What the pointer is on, {@code (dx, dy)} in travel units from the centre.
     *
     * @param sizes    the number of actions in each category, in drawing order (0 for a category with nothing to offer)
     * @param open     the category whose actions are fanned out, or -1
     * @param twoRings false for a single ring of direct actions
     * @return a {@link Kind#GROUP} hit names the category that is open from now on
     */
    public static Hit hit(double dx, double dy, int[] sizes, int open, boolean twoRings) {
        double r = Math.hypot(dx, dy);
        int groups = sizes.length;
        if (r < DEAD || groups == 0) return Hit.NONE;
        double degrees = Math.toDegrees(Math.atan2(dy, dx));
        if (!twoRings) return new Hit(Kind.ENTRY, sectorAt(degrees, groups), 0);
        if (r < STEP) return new Hit(Kind.GROUP, sectorAt(degrees, groups), -1);
        int entry = open < 0 ? -1 : fanAt(degrees, open, sizes);
        if (entry >= 0) return new Hit(Kind.ENTRY, open, entry);
        int group = sectorAt(degrees, groups);
        entry = fanAt(degrees, group, sizes);
        return entry >= 0 ? new Hit(Kind.ENTRY, group, entry) : new Hit(Kind.GROUP, group, -1);
    }
}

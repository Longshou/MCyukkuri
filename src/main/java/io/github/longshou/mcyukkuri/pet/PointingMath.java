package io.github.longshou.mcyukkuri.pet;

/**
 * Pure stillness and target math for owner finger pointing (user 12-27: a spot counts only once the finger has been still for more than
 * one second). No Minecraft imports, so unit tests run directly.
 */
public final class PointingMath {
    /** Strictly more than one second (20 ticks) at rest before the pet takes the pointed place seriously. */
    public static final int SETTLE_TICKS = 21;
    /** Jitter allowance (blocks) around the resting spot before the timer starts over. */
    public static final double STILL_RADIUS = 0.45;
    /** How far the pointing ray reaches (matches the wheel's voice reach in open air). */
    public static final double POINT_REACH = 16.0;
    /** Centre distance at which the pet has reached the pointed place and looks back at its owner. */
    public static final double ARRIVE_RADIUS = 1.0;

    /** How fast a circling finger is forgotten: the share kept from one tick to the next (it fades to a third in about two seconds). */
    private static final double SWIRL_KEPT = Math.exp(-1 / 44.0);

    private PointingMath() {}

    /** The turn a finger has lately made round the pet (radians, signed), after it moved on by {@code step} as seen from the pet. */
    public static double swirl(double before, double step) { return before * SWIRL_KEPT + Math.atan2(Math.sin(step), Math.cos(step)); }

    public record Spot(double x, double y, double z) {
        public double distanceSq(Spot other) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /** Immutable stillness tracker step; {@code settledNow} is true on the single tick a resting spot crosses {@link #SETTLE_TICKS}. */
    public record State(Spot anchor, int stillTicks, boolean dispatched, boolean settledNow) {
        public static final State EMPTY = new State(null, 0, false, false);

        public State step(Spot aim) {
            if (aim == null) return EMPTY;
            if (anchor == null || anchor.distanceSq(aim) > STILL_RADIUS * STILL_RADIUS)
                return new State(aim, 1, false, false);
            int next = stillTicks + 1;
            boolean fire = !dispatched && next >= SETTLE_TICKS;
            return new State(anchor, next, dispatched || fire, fire);
        }
    }

    /**
     * Turns a block-face hit into the stand spot beside/on it; undersides (ceilings) return null since a pet cannot stand on them.
     */
    public static Spot offsetFromHit(double hx, double hy, double hz, int nx, int ny, int nz, double halfWidth) {
        if (ny < 0) return null;
        if (ny > 0) return new Spot(hx, hy, hz);
        return new Spot(hx + nx * halfWidth, hy, hz + nz * halfWidth);
    }
}

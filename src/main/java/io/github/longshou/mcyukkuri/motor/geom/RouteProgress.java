package io.github.longshou.mcyukkuri.motor.geom;

/**
 * What a walk still has ahead, measured on from one route to the next: a new route takes over the figure of the one it replaces, so a
 * detour neither earns progress nor erases the steps already made, and only going along the route in hand counts.
 */
public final class RouteProgress {
    /** A body that comes nothing nearer (blocks) for this many ticks on end has no way. */
    private static final int STUCK = 40;
    private static final double NEARER = .05;
    /** Farther in one tick than neighbours make way for each other: a blow or a shove threw the body. */
    private static final double THROWN = SeparationStep.SHOVE * SeparationStep.MAX_YIELD;
    private Object route;
    private double left, offset, nearest;
    private Vec at;
    private boolean begun;
    private long nearerAt, asked;

    /** The remaining length {@code left} of {@code route} (null: no route, a straight line) as this walk's progress figure. */
    public double along(Object route, double left) {
        if (begun && route != this.route) offset += left - this.left;
        begun = true;
        this.route = route;
        this.left = left;
        return left();
    }

    /** As above for a body now {@code at} this point: thrown back, it walks on from there with the figure it had. A way that grew by more
     *  than the body moved is another way, not a throw. */
    public double along(Object route, double left, Vec at) {
        double back = left - this.left;
        if (this.at != null && back > THROWN) {
            var moved = at.sub(this.at);
            if (back <= Math.hypot(moved.hlen(), moved.y()) + 1e-6) leave();
        }
        this.at = at;
        return along(route, left);
    }

    /** The body is moved off its route, to let another pass: it walks on from the figure it had. */
    public void leave() { route = this; }

    /** Whether it has come nothing nearer for {@link #STUCK} ticks on end, asked every tick it walks. The count begins afresh with this
     *  answer, so a walk asked for all the same is tried again, and after a pause or while {@code passing} another body. */
    public boolean stuck(long now, boolean passing) {
        boolean stuck = now - asked <= 2 && !passing && left() >= nearest - NEARER;
        asked = now;
        if (stuck && now - nearerAt < STUCK) return false;
        nearest = left();
        nearerAt = now;
        return stuck;
    }

    /** The figure as last measured. */
    public double left() { return left - offset; }
}

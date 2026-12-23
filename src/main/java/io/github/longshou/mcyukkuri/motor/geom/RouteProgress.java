package io.github.longshou.mcyukkuri.motor.geom;

/**
 * What a walk still has ahead, measured on from one route to the next: a new route takes over the figure of the one it replaces, so a
 * detour neither earns progress nor erases the steps already made, and only going along the route in hand counts.
 */
public final class RouteProgress {
    private Object route;
    private double left, offset;
    private boolean begun;

    /** The remaining length {@code left} of {@code route} (null: no route, a straight line) as this walk's progress figure. */
    public double along(Object route, double left) {
        if (begun && route != this.route) offset += left - this.left;
        begun = true;
        this.route = route;
        this.left = left;
        return left();
    }

    /** The body is moved off its route, to let another pass: it walks on from the figure it had. */
    public void leave() { route = this; }

    /** The figure as last measured. */
    public double left() { return left - offset; }
}

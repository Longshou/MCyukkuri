package io.github.longshou.mcyukkuri.motor.geom;

/** The shared actions' effort maths: body push shares and turns. No Minecraft types. */
public final class Effort {
    private Effort() {}

    /** The share of a push that moves the other one: the pusher's mass over both (box volumes). */
    /** Consecutive strokes inside a waypoint radius with no closer progress before a pinned hull counts as arrived. */
    public static final int PINNED_STROKES = 20;

    /** How near a paddle to a point {@code from} blocks off has to come: its radius, but never so wide that a point inside it is
     *  "reached" without a stroke (the next leg of a route is often the neighbouring cell). */
    public static double arrival(double from, double radius) { return from > radius ? radius : Math.max(from / 2, .06); }

    /** True once the hull moved across the plane perpendicular to the initial leg ({@code start -> target}). */
    public static boolean crossed(double startX, double startZ, double x, double z, double targetX, double targetZ) {
        double legX = targetX - startX, legZ = targetZ - startZ;
        if (legX * legX + legZ * legZ < 1e-6) return false;
        return (x - targetX) * legX + (z - targetZ) * legZ >= 0;
    }

    /**
     * Waypoint arrival for a paddle with {@code radius > 0}:
     * - never arrives outside {@code radius};
     * - a long leg ({@code from > radius}) arrives on entering {@code radius};
     * - a short leg ({@code from <= radius}) never arrives stationary with zero strokes, arrives when coasting or stroking crosses
     *   the waypoint inside {@code radius} (no overshoot spin), when stroking closes to {@link #arrival}, or when pinned inside
     *   {@code radius} for {@link #PINNED_STROKES} consecutive non-closing strokes (avoiding {@code NO_PROGRESS}).
     */
    public static boolean waypointArrived(double from, double radius, double distance, double moved,
                                          boolean crossed, int strokes, int staleStrokes) {
        if (distance > radius) return false;
        if (from > radius) return true;
        if (crossed && (moved > .05 || strokes > 0)) return true;
        if (strokes <= 0) return false;
        return distance <= arrival(from, radius) || staleStrokes >= PINNED_STROKES;
    }

    public static double share(double pusher, double other) { return pusher + other <= 0 ? 0 : pusher / (pusher + other); }

    /** Fraction of block resistance spent by one whole stroke; no fixed hit count. */
    public static double bash(double power, double resistance) {
        return resistance < 0 || power <= 0 ? 0 : resistance == 0 ? 1 : Math.min(1, power / resistance);
    }

    /** Timid bodies decline; above neutral courage, strength continuously increases willingness. */
    public static double bashChance(double boldness, double power, double resistance) {
        return Math.clamp((boldness - 50) / 50, 0, 1) * Math.min(1, bash(power, resistance) * 4);
    }

    /** The yaw step (degrees) toward {@code heading}, the short way round, at most {@code rate}. */
    public static double turn(double yaw, double heading, double rate) { return Math.clamp(((heading - yaw) % 360 + 540) % 360 - 180, -rate, rate); }

    /** The share of the full turn rate a body's swing gains or loses in one tick. */
    private static final double SWING = .25;
    /** Past this error (degrees) both ways round are about as long: a body that already turns goes on the way it turns. */
    private static final double EITHER_WAY = 150;

    /**
     * The yaw step of a body with a mass: from last tick's step {@code spin} it gathers swing up to {@code rate} and loses it in time to end
     * on {@code heading}, so a turn starts and stops softly.
     */
    public static double swing(double yaw, double heading, double rate, double spin) {
        if (rate <= 0) return 0;
        double off = turn(yaw, heading, 180), gain = rate * SWING;
        spin = Math.clamp(spin, -rate, rate);
        if (off * spin < 0 && Math.abs(off) > EITHER_WAY) off += Math.copySign(360, spin);
        // The fastest step whose own slowing (one gain less a tick) still ends on the heading.
        double wanted = gain * (Math.sqrt(1 + 8 * Math.abs(off) / gain) - 1) / 2;
        return Math.clamp(Math.copySign(Math.min(Math.min(wanted, rate), Math.abs(off)), off), spin - gain, spin + gain);
    }

    /** Compare both hull positions with this tick's target; its own motion neither earns nor erases progress. */
    public static double approach(double fromX, double fromZ, double x, double z, double targetX, double targetZ) {
        return Math.hypot(targetX - fromX, targetZ - fromZ) - Math.hypot(targetX - x, targetZ - z);
    }

}

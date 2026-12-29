package io.github.longshou.mcyukkuri.motor.geom;

/** Locomotion rates are in blocks per tick at 20 ticks/s. */
public final class Gait {
    public static final double HUMAN_WALK = 4.317 / 20;
    private static final double FAST_REQUEST = 1.15;
    private static final double FAST_EXIT = .95;
    public static final double GROUND_ATTRIBUTE = .18, FLIGHT_ATTRIBUTE = .30;
    /** Ordinary dry ground: vanilla uses the control value for both acceleration and forward input. */
    static final double GROUND_TRAVEL = .98 / (1 - .60 * Ballistic.AIR_DRAG);
    private static final double FLIGHT_CRUISE = .16;

    private Gait() {}

    /** Fast ground requests (between ordinary 1.0 and retreat 1.2) use the hop-run clip. */
    public static boolean isRunning(boolean crawling, boolean canJump, double requestedModifier, boolean explicitRun) {
        return !crawling && canJump && (fast(requestedModifier) || explicitRun);
    }

    /** Hysteresis overload for presentation: enters run at FAST_REQUEST (1.15) and keeps running until below FAST_EXIT (.95). */
    public static boolean isRunning(boolean crawling, boolean canJump, double requestedModifier, boolean explicitRun, boolean wasRunning) {
        return !crawling && canJump && (explicitRun || (wasRunning ? requestedModifier >= FAST_EXIT : fast(requestedModifier)));
    }

    public static boolean fast(double request) { return request >= FAST_REQUEST; }

    /** The ordinary-sized stroke below a fast command's full pace. */
    public static double ordinaryStroke(double fastStroke) { return fastStroke / FAST_REQUEST; }

    /** A cautious or bold body shifts its pace by up to six percent. */
    public static double temperament(int boldness) {
        return .94 + .12 * boldness / 100;
    }

    public static double groundControl(double request, double paceFactor) {
        double pace = request * request * GROUND_TRAVEL * paceFactor;
        return Math.sqrt(ease(pace, HUMAN_WALK * .58, HUMAN_WALK * .86) / GROUND_TRAVEL);
    }

    /** The dry ground one tick covers at a control value {@code control} (= attribute * request) with {@code paceFactor}, blocks. */
    public static double travel(double control, double paceFactor) {
        double value = groundControl(control, paceFactor);
        return value * value * GROUND_TRAVEL;
    }

    /**
     * The share of its control a body walks at while it still turns {@code error} degrees toward a point {@code left} blocks off: all of it facing
     * its way. A body that comes about keeps shuffling on, round a curve narrower than itself; only a point inside that curve is turned to first.
     */
    public static double facingShare(double error, double left) {
        return Math.max(.55 * Math.min(1, left / .6), Math.cos(Math.toRadians(error)));
    }

    /** When pressed against a wall/jamb, pivot toward the waypoint before pushing forward so wide bodies do not ping-pong across corners. */
    public static double blockedFacingShare(double error) {
        return Math.max(0, Math.cos(Math.toRadians(error)));
    }

    /** Short give-way sidesteps under one block step sideways directly without turning first. */
    public static final double SHORT_SIDE_STEP = 1.0;

    /** True when a horizontal displacement squared is strictly shorter than {@link #SHORT_SIDE_STEP}. */
    public static boolean isShortSideStep(double distanceSq) {
        return distanceSq < SHORT_SIDE_STEP * SHORT_SIDE_STEP;
    }

    /** Geometric turning circle radius (blocks) for a step of {@code pace} turning at {@code turnRateDeg} degrees/tick. */
    public static double turnRadius(double pace, double turnRateDeg) {
        if (pace <= 0 || turnRateDeg <= 0) return 0;
        return pace / (2 * Math.sin(Math.toRadians(Math.clamp(turnRateDeg, 1, 90)) * .5));
    }

    /** True when a forward step must pivot in place to avoid orbiting a close target; short sideways steps never pivot. */
    public static boolean mustPivot(double left, double pace, double turnRateDeg, double errorDeg, boolean sideStep) {
        return !sideStep && turnRateDeg > 0 && left < turnRadius(pace, turnRateDeg) && Math.abs(errorDeg) > turnRateDeg;
    }

    public static double walk(double pace, double temperament) {
        return ease(pace * temperament, .12, HUMAN_WALK * .82);
    }

    public static double swim(double pace, double temperament) {
        return ease(pace * temperament, .05, HUMAN_WALK * .38);
    }

    public static double flight(double attribute, double request, double growth, double temperament) {
        double pace = FLIGHT_CRUISE * (attribute / FLIGHT_ATTRIBUTE) * request * Math.sqrt(growth) * temperament;
        return ease(pace, FLIGHT_CRUISE, HUMAN_WALK * .98);
    }

    /** Wingbeat period of the {@code predator_fly} clip, seconds. */
    public static final double FLAP_PERIOD = .6;

    /**
     * Height of a flier's body above its glide line, in model blocks of the body's own scale, at {@code seconds} into
     * the wingbeat: lowest where the wing tips are highest (the end of the upstroke, a quarter period in) and rising
     * through the downstroke.
     */
    public static double flapBob(double seconds) {
        return .045 * Math.sin(2 * Math.PI * (seconds / FLAP_PERIOD - .5));
    }

    /** Vertical scale of a spent body's walk: a slow heave about a lowered carriage, one heave per walk cycle. */
    public static double tiredSag(double seconds) {
        return .94 + .015 * Math.sin(2 * Math.PI * seconds / 1.2);
    }

    /** A growing body's reach and its peak horizontal launch pace are separate budgets. */
    public static double hop(double size, double temperament) {
        return HUMAN_WALK * Math.min(.94, (.24 + .60 * size) * temperament);
    }

    /** Peak horizontal launch speed of a single aimed leap onto or off another surface (a brim, a ledge, a gap). */
    public static double leap(double size, double temperament) {
        return HUMAN_WALK * Math.min(.94, (.48 + .36 * size) * temperament);
    }

    /** Keep light requests linear and leave headroom for stronger ones, even above the usual request range. */
    private static double ease(double value, double knee, double ceiling) {
        double excess = value - knee;
        if (excess <= 0) return value;
        double span = ceiling - knee;
        return knee + span * excess / (span + excess);
    }
}

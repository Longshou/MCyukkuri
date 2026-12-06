package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.UUID;
import java.util.function.BooleanSupplier;

final class PredatorFlight {
    static final int OTHER_TASK_LIMIT = 800;
    /** Share of the withdraw's distance spent continuing the body's own heading, and banking to one side, so a
     *  pull-out reads as one wide loop rather than a reversal (user 12-07: "立马一百八十度回头转身...不像生物"). */
    private static final double WITHDRAW_FORWARD_SHARE = .7, WITHDRAW_SIDE_SHARE = .55;
    /** The hunter's own rest line: below it a flying task lands, because only rest brings the energy back. A hunt in progress is
     *  allowed down to this line and no further (PredatorLife.stillHunting). */
    static final int REST_ENERGY = 15;
    enum Task {
        NONE, TAKEOFF, CHASE, DIVE, SCAVENGE, RETURN, LAND, PATROL, EAT, FOUND, PERCH, FLAP, BRANCH_HOP, FIRST_FLIGHT, BROOD_FLIGHT, DELIVER, VISIT_YOUNG,
        WARN, THREAT_APPROACH, THREAT_DIVE, YIELD_TERRITORY, CLEAR_PAD,
        /** A hungry hunter too spent to pounce walks slowly on the ground looking for prey or fresh remains, one leg to a nearby spot (a slow leg may outlast the task clock). */
        PROWL;

        boolean needsLanding(double energy) {
            return energy < REST_ENERGY && switch (this) {
                case TAKEOFF, CHASE, DIVE, SCAVENGE, RETURN, PATROL, BROOD_FLIGHT, DELIVER, VISIT_YOUNG,
                        THREAT_APPROACH, THREAT_DIVE, CLEAR_PAD -> true;
                default -> false;
            };
        }
        boolean pursuit() { return this==TAKEOFF || this==CHASE || this==DIVE; }
        boolean timedOut(int ticks) {
            return this!=NONE && this!=LAND && this!=FOUND && this!=PERCH && this!=PROWL && ticks>(pursuit()?1200:OTHER_TASK_LIMIT);
        }
    }
    enum NestSurvey {
        UNAVAILABLE, CLAIMED_HOME, FOUNDING_SITE;

        Task chooseWork(BooleanSupplier chooseLeftovers) {
            return switch (this) {
                case UNAVAILABLE -> Task.NONE;
                case CLAIMED_HOME -> chooseLeftovers.getAsBoolean() ? Task.CLEAR_PAD : Task.NONE;
                case FOUNDING_SITE -> Task.FOUND;
            };
        }
    }
    record Visit(UUID child, long groundCell, long standCell) {}

    static long visitRetryAt(long now, int elapsed) {
        // An early failure waits out this attempt. A timed-out attempt gives the same route a full pause.
        int wait = Task.VISIT_YOUNG.timedOut(elapsed) ? OTHER_TASK_LIMIT : OTHER_TASK_LIMIT - elapsed + 1;
        return now + wait;
    }

    /** The horizontal withdraw goal (relative to the body's own position; the caller adds its own real climb
     *  height) after a stoop: continues {@code heading} forward and banks to one side, never reversing it. A
     *  near-zero heading (e.g. withdrawing from a stationary pin) falls back to {@code facing}. {@code side} is
     *  +1 or -1; its sign alone picks which way the loop banks. */
    static Vec withdrawArcPoint(Vec heading, Vec facing, int side, double distance) {
        Vec h = heading.hlen() < 1e-4 ? facing : heading;
        double len = h.hlen();
        Vec unit = len < 1e-4 ? new Vec(1, 0, 0) : new Vec(h.x() / len, 0, h.z() / len);
        Vec lateral = new Vec(-unit.z() * side, 0, unit.x() * side);
        return unit.scale(distance * WITHDRAW_FORWARD_SHARE).add(lateral.scale(distance * WITHDRAW_SIDE_SHARE));
    }

    private PredatorFlight() {}
}

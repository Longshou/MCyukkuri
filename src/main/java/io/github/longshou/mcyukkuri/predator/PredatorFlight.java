package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.DoubleUnaryOperator;

final class PredatorFlight {
    static final int OTHER_TASK_LIMIT = 800;
    /** A first flight flies the whole ring and then the landing approach: the widest ring is under 50 blocks, a fledgling
     *  covers about a tenth of a block a tick, so the ordinary limit would cut the circle short. */
    static final int FIRST_FLIGHT_LIMIT = 1200;
    /** Share of the withdraw's distance spent continuing the body's own heading, and banking to one side, so a
     *  pull-out reads as one wide loop rather than a reversal (user 12-07: "立马一百八十度回头转身...不像生物"). */
    private static final double WITHDRAW_FORWARD_SHARE = .7, WITHDRAW_SIDE_SHARE = .55;
    /** The hunter's own rest line: below it a flying task lands, because only rest brings the energy back. A hunt in progress is
     *  allowed down to this line and no further (PredatorLife.stillHunting). */
    static final int REST_ENERGY = 15;
    /** Rain exposure thresholds for aborting a flight mid-air before soaking turns lethal. */
    static final double RAIN_ABORT_WETNESS = 75, RAIN_ABORT_HEALTH_WETNESS = 50, RAIN_ABORT_HEALTH_RATIO = .6;
    enum Task {
        NONE, TAKEOFF, CHASE, DIVE, SCAVENGE, RETURN, LAND, PATROL, EAT, FOUND, PERCH, FLAP, BRANCH_HOP, FIRST_FLIGHT, BROOD_FLIGHT, DELIVER, VISIT_YOUNG, CARRY_YOUNG, GUARD_YOUNG, SEARCH_YOUNG,
        WARN, THREAT_APPROACH, THREAT_DIVE, YIELD_TERRITORY, CLEAR_PAD,
        /** A hungry hunter too spent to pounce walks slowly on the ground looking for prey or fresh remains, one leg to a nearby spot (a slow leg may outlast the task clock). */
        PROWL,
        /** Aerial circling scan around the spot where living prey was last made out, peering down into foliage cover (WT-27). */
        SEARCH_PREY;

        boolean needsLanding(double energy) {
            return energy < REST_ENERGY && switch (this) {
                case TAKEOFF, CHASE, DIVE, SCAVENGE, RETURN, PATROL, BROOD_FLIGHT, DELIVER, VISIT_YOUNG, CARRY_YOUNG, SEARCH_YOUNG,
                        SEARCH_PREY, THREAT_APPROACH, THREAT_DIVE, CLEAR_PAD -> true;
                default -> false;
            };
        }
        static boolean rainLethal(double wetness, double healthRatio) {
            return wetness >= RAIN_ABORT_WETNESS || wetness >= RAIN_ABORT_HEALTH_WETNESS && healthRatio <= RAIN_ABORT_HEALTH_RATIO;
        }
        boolean rainAbortable() {
            return switch (this) {
                case TAKEOFF, CHASE, DIVE, SCAVENGE, RETURN, PATROL, BROOD_FLIGHT, DELIVER, VISIT_YOUNG, CARRY_YOUNG,
                        SEARCH_YOUNG, SEARCH_PREY, THREAT_APPROACH, THREAT_DIVE, CLEAR_PAD, FOUND, PERCH -> true;
                default -> false;
            };
        }
        boolean needsRainAbort(boolean exposedToRain, double wetness, double healthRatio) {
            return exposedToRain && rainLethal(wetness, healthRatio) && rainAbortable();
        }
        boolean pursuit() { return this==TAKEOFF || this==CHASE || this==DIVE; }
        /** A walk or watch with nothing owed to anyone: any real want may take the body from it. */
        boolean idle() { return this==PERCH || this==PROWL || this==SEARCH_PREY || this==GUARD_YOUNG; }
        /** A flight with nothing owed at its end: prey or a carcass in sight takes her from it on the wing. */
        boolean open() { return this==RETURN || this==PATROL; }
        /** The beats nothing may cut in the middle, each bounded by its own physics or limit: a dive, a meal, young held in the beak. */
        boolean indivisible() { return this==DIVE || this==THREAT_DIVE || this==EAT || this==CARRY_YOUNG || this==DELIVER; }
        boolean timedOut(int ticks) {
            if (this==NONE || this==FOUND || this==PERCH || this==PROWL || this==GUARD_YOUNG) return false;
            return ticks>(this==FIRST_FLIGHT?FIRST_FLIGHT_LIMIT:pursuit()?1200:OTHER_TASK_LIMIT);
        }
    }

    /** Rain is a cost of flying, not a ban: under cover a wet/hurt hunter waits; uncovered it may fly or hop to cover (home first). */
    static boolean rainFlightBlocked(boolean raining, boolean coveredHere, boolean rainLethal, boolean shelterFlight) {
        if (!raining || !rainLethal) return false;
        return coveredHere || !shelterFlight;
    }

    enum RainShelterAction { WAIT, FLY_COVER, REST_THEN_COVER }

    /** Minimum flight energy to hop to a covered stand {@code distance} blocks away at {@code pace}, leaving a small buffer above zero. */
    static double coverHopEnergy(double distance, double pace) {
        return perchSeconds(distance, pace) + 1.0;
    }

    /** Action for an uncovered hunter in rain: wait under cover or without reachable cover; fly/hop if energy covers it, else rest just long enough. */
    static RainShelterAction rainShelterAction(boolean raining, boolean coveredHere, boolean hasCover,
                                               double energy, double coverDist, double pace) {
        if (!raining || coveredHere || !hasCover) return RainShelterAction.WAIT;
        return energy >= coverHopEnergy(coverDist, pace) ? RainShelterAction.FLY_COVER : RainShelterAction.REST_THEN_COVER;
    }

    record Visit(UUID child, long groundCell, long standCell) {}

    /** Ticks a parent lingers beside a calmed fallen chick before lifting it home: personality shapes timing
     *  (more attached lifts sooner, more self-controlled lingers longer), never whether it happens (20..80 ticks). */
    static int carryDelay(int attachment, int selfControl) {
        double urgency = Math.clamp(attachment, 0, 100) / 100.0;
        double patience = Math.clamp(selfControl, 0, 100) / 100.0;
        return (int) Math.round(20 + 60 * Math.clamp(.5 * (1 - urgency) + .5 * patience, 0, 1));
    }

    /** Highest Y needed by a body standing at {@code feetY}, including any headwear taller than the body itself. */
    static double headroomTop(double feetY, double bodyHeight, double headHeight) {
        return feetY + Math.max(bodyHeight, headHeight);
    }

    /** The horizontal heading that seeds a pull-out arc: prefer the recorded stoop approach heading so braking or
     *  holding on contact never flips the withdraw backward through the prey; fall back to live velocity. */
    static Vec pullOutHeading(Vec stoopHeading, Vec velocity) {
        return stoopHeading != null && stoopHeading.hlen() >= 1e-4 ? stoopHeading : velocity;
    }

    /** How far behind the predicted impact flank point to start the swat clip so the predator reaches the flank on the
     *  impact tick at its real sweep pace (clamped to a real approach window). */
    static double swatLeadDistance(double flightPace, int impactTicks) {
        return Math.clamp(flightPace * impactTicks * .90, 1.1, 2.5);
    }

    /** Horizontal unit heading from {@code from} that passes at signed distance {@code apart} to the left of
     *  {@code target} (so {@code target} rides on the flier's right wing with zero lateral error). When {@code from} is
     *  already inside {@code apart}, keeps {@code fallback} (or points toward {@code target}). */
    static Vec flankHeading(Vec from, Vec target, double apart, Vec fallback) {
        Vec d = new Vec(target.x() - from.x(), 0, target.z() - from.z());
        double dist = d.hlen();
        if (dist <= Math.max(apart + .05, 1e-4)) {
            if (fallback != null && fallback.hlen() >= 1e-4) {
                double fl = fallback.hlen();
                return new Vec(fallback.x() / fl, 0, fallback.z() / fl);
            }
            return dist >= 1e-4 ? new Vec(d.x() / dist, 0, d.z() / dist) : new Vec(0, 0, 1);
        }
        Vec u = new Vec(d.x() / dist, 0, d.z() / dist);
        Vec uLeft = new Vec(u.z(), 0, -u.x());
        double sinA = apart / dist;
        double cosA = Math.sqrt(Math.max(0, 1 - sinA * sinA));
        return u.scale(cosA).add(uLeft.scale(sinA));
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

    /** A first flight is a real circuit of the aerie, not a hop to the next branch: a barely ready fledgling rings the
     *  nest 3 blocks out and 1 block up, a practised one 7 blocks out and 2.2 up, so a stronger flier visibly flies
     *  farther. Ring points run from the takeoff heading all the way round; the caller checks the real air and lands the
     *  bird after the last one. */
    static List<Vec> firstFlightCircuit(Vec centre, Vec heading, double capability) {
        double cap = Math.clamp(capability, 0, 1);
        double radius = firstFlightRadius(cap), lift = firstFlightLift(cap);
        int legs = 4 + (int) Math.round(2 * cap);
        double start = Math.atan2(heading.z() - centre.z(), heading.x() - centre.x());
        var circuit = new ArrayList<Vec>(legs);
        for (int leg = 1; leg <= legs; leg++) {
            double angle = start + 2 * Math.PI * leg / legs;
            circuit.add(new Vec(centre.x() + Math.cos(angle) * radius, centre.y() + lift,
                    centre.z() + Math.sin(angle) * radius));
        }
        return circuit;
    }

    /** Seconds' worth of wing the fledgling has left, at the plain cost of 1 energy a second: how far its energy can fall
     *  before {@code holdAt} (lift over gravity at an energy) no longer beats gravity. It is its own sense of its wings,
     *  never the world's truth. */
    static double wingReserve(double energy, DoubleUnaryOperator holdAt) {
        double at = energy;
        while (at > 0 && holdAt.applyAsDouble(at) > 1) at -= .5;
        return Math.max(0, energy - Math.max(0, at));
    }

    /** Extra margin a fledgling wants over the bare flight to its perch: a bold one (100) plans with 1.15 times the time
     *  it needs, a timid one (0) with 1.9 times, so the timid turns for home sooner and the bold stays out until it is thin. A
     *  first flight costs at most {@code 1 + (1 - practice)} energy a second (wingCost), so a bold, poorly practised wing can
     *  be caught out by a hard flight; a practised or timid one cannot. */
    static double caution(int boldness) { return 1.15 + .75 * (1 - Math.clamp(boldness, 0, 100) / 100.0); }

    /** Time (seconds) to reach a perch {@code distance} blocks away at {@code pace} blocks a tick, plus the last second of
     *  braking and touching down. */
    static double perchSeconds(double distance, double pace) { return distance / Math.max(pace * 20, .5) + 1; }

    /** The wings are tiring when the reserve no longer covers the way to the perch with the margin its boldness asks for. */
    static boolean tiring(double reserve, double distance, double pace, int boldness) {
        return reserve < caution(boldness) * perchSeconds(distance, pace);
    }

    /** The energy a grown one would come down with after a flight of {@code distance}, at the plain cost of 1 a second. */
    static double arrival(double energy, double distance, double pace) { return energy - perchSeconds(distance, pace); }

    /** What a flight home that came to nothing is refused on: in the open the patch of ground (a step aside is the same way, and each try
     *  costs strength she needs for the weather), under a roof the roof, for the way out is the same from every spot below it; and whether she was tired, for a rested one flies farther. */
    static Object returnFacts(boolean roofed, Object spot, double energy) {
        return List.of(roofed ? "roofed" : spot, energy < PredatorNeeds.TIRED);
    }

    /** Whether her wings carry a grown one that far before her rest line lands her, with the margin her boldness asks for. */
    static boolean carries(double energy, double distance, double pace, int boldness) {
        return !tiring(energy - REST_ENERGY, distance, pace, boldness);
    }

    /** Energy a second a first flight really costs: unpractised wings waste effort, up to double at no practice, by a share
     *  ({@code strain}, 0..1) drawn once per flight for how hard the air and its own nerve make it. */
    static double wingCost(double practice, double strain) {
        return 1 + Math.clamp(strain, 0, 1) * (1 - Math.clamp(practice, 0, 1));
    }

    /** Aerial search orbit around {@code spot} where living prey was last made out: 4 spiraling waypoints starting
     *  on the hunter's approach side so the flier curves smoothly into a scanning sweep without reversing (WT-27). */
    static List<Vec> searchOrbit(Vec spot, Vec approachFrom, double height) {
        double start = Math.atan2(approachFrom.z() - spot.z(), approachFrom.x() - spot.x());
        double[] radii = {4.2, 3.4, 4.0, 3.0};
        var orbit = new ArrayList<Vec>(radii.length);
        for (int i = 0; i < radii.length; i++) {
            double angle = start + (Math.PI / 2) * (i + 1);
            orbit.add(new Vec(spot.x() + Math.cos(angle) * radii[i], spot.y() + height, spot.z() + Math.sin(angle) * radii[i]));
        }
        return orbit;
    }

    /** Whether a grounded or swimming flying predator should take off into {@link Task#LAND} to clear water. */
    static boolean shouldEscapeWater(boolean predator, boolean flying, boolean inWater,
                                     boolean readyForLanding, boolean passenger,
                                     boolean leashed, boolean onFire, boolean nonYukkuri, boolean nestling) {
        return predator && !flying && inWater && readyForLanding && !passenger && !leashed && !onFire && !nonYukkuri && !nestling;
    }

    static double firstFlightRadius(double capability) { return 3 + 4 * Math.clamp(capability, 0, 1); }
    static double firstFlightLift(double capability) { return 1 + 1.2 * Math.clamp(capability, 0, 1); }

    private PredatorFlight() {}
}

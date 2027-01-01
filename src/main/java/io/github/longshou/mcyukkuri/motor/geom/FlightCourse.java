package io.github.longshou.mcyukkuri.motor.geom;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleBinaryOperator;

/** Escape geometry, independent of the world and navigation lookup. */
public final class FlightCourse {
    public record Direction(double x, double z) {
        public double dot(Direction other) { return x * other.x + z * other.z; }
        public Direction rotate(double degrees) {
            double angle = Math.toRadians(degrees), cos = Math.cos(angle), sin = Math.sin(angle);
            return new Direction(x * cos - z * sin, x * sin + z * cos);
        }
    }

    public static Direction awayUnit(double x, double z, double threatX, double threatZ, double yaw) {
        double dx = x - threatX, dz = z - threatZ, length = Math.hypot(dx, dz);
        return length == 0 ? new Direction(-Math.sin(yaw), Math.cos(yaw)) : new Direction(dx / length, dz / length);
    }

    public static boolean passesNearThreat(double x, double z, double endX, double endZ,
                                           double threatX, double threatZ, double clearance) {
        double start = Math.hypot(x - threatX, z - threatZ);
        if (Math.hypot(endX - threatX, endZ - threatZ) <= start + .5) return true;
        return segmentDistance(x, z, endX, endZ, threatX, threatZ) < corridorClearance(start, clearance);
    }

    public static double corridorClearance(double start, double clearance) {
        // Allow for the first grid node without letting a route cross the threat at close quarters.
        return Math.min(clearance, start - Math.min(.35, start * .5)) - .001;
    }

    public static double safeDrop(double damageFreeDistance, double bodyScale, double stepHeight) {
        return Math.min(damageFreeDistance, Math.max(stepHeight, damageFreeDistance * bodyScale));
    }

    @FunctionalInterface
    public interface ShoveProbe {
        boolean clear(double stepX, double stepZ, double driftX, double driftZ);
    }

    /** Per-body contact scratch. Prefer a turned shove, then its open axis along a wall or brink. */
    public static final class Shove {
        private static final double COS = Math.cos(.5), SIN = Math.sin(.5);
        private final ShoveProbe probe;
        private double x, z;
        private long tick = Long.MIN_VALUE;
        private double spent;

        public Shove(ShoveProbe probe) { this.probe = probe; }
        public double x() { return x; }
        public double z() { return z; }

        public boolean choose(long now, double dx, double dz, double vx, double vz) {
            if (tick != now) {
                tick = now;
                spent = 0;
            }
            double length = Math.hypot(dx, dz);
            double remaining = remaining(now, length);
            if (remaining <= 0) {
                x = z = 0;
                return false;
            }
            if (length > remaining) {
                dx *= remaining / length;
                dz *= remaining / length;
            }
            double rx = dx * COS - dz * SIN, rz = dx * SIN + dz * COS;
            double lx = dx * COS + dz * SIN, lz = -dx * SIN + dz * COS;
            if (tryStep(rx, rz, vx, vz) || tryStep(lx, lz, vx, vz)
                    || tryAxes(rx, rz, dx, dz, vx, vz) || tryAxes(lx, lz, dx, dz, vx, vz)) {
                spent += Math.min(remaining, Math.hypot(x, z));
                return true;
            }
            x = z = 0;
            return false;
        }

        /** All callbacks together get at most the strongest incident impulse this tick. */
        public double remaining(long now, double strength) {
            return Math.min(strength, SeparationStep.SHOVE * SeparationStep.MAX_YIELD) - (now == tick ? spent : 0);
        }

        private boolean tryAxes(double x, double z, double awayX, double awayZ, double vx, double vz) {
            return (z * awayZ >= 0 && tryStep(0, z, vx, vz)) || (x * awayX >= 0 && tryStep(x, 0, vx, vz));
        }

        private boolean tryStep(double dx, double dz, double vx, double vz) {
            if ((dx == 0 && dz == 0) || !probe.clear(dx, dz,
                    (vx + dx) / (1 - Ballistic.AIR_DRAG), (vz + dz) / (1 - Ballistic.AIR_DRAG))) return false;
            x = dx;
            z = dz;
            return true;
        }
    }

    /** A touching neighbour may remain in the destination box only while the centres separate. */
    public static boolean clearsNeighbour(boolean overlapsNow, double awayX, double awayZ, double dx, double dz) {
        return overlapsNow && 2 * (awayX * dx + awayZ * dz) + dx * dx + dz * dz > 0;
    }

    /**
     * Whether a step leads over an edge the body does not take. A body whose middle already hangs past one, held up by part of its
     * sole, has that drop under every step it could try, the way back included: it is held to its sole instead.
     */
    public static boolean leadsOff(double x, double y, double z, double endX, double endZ, double safeDrop,
                                   DoubleBinaryOperator dryFloor, BooleanSupplier soleStays) {
        if (Double.isFinite(landingAfter(x, y, z, endX, endZ, safeDrop, dryFloor))) return false;
        return Double.isFinite(landingAfter(x, y, z, x, z, safeDrop, dryFloor)) || !soleStays.getAsBoolean();
    }

    /** Follow the supporting surface across the segment. A missing or wet landing has height -infinity. */
    public static double landingAfter(double x, double y, double z, double endX, double endZ,
                                      double safeDrop, DoubleBinaryOperator dryFloor) {
        // Quarter-block samples also see partial-block supports between vanilla's node centres.
        int steps = Math.max(1, (int)Math.ceil(Math.hypot(endX - x, endZ - z) * 4));
        for (int i = 1; i <= steps; i++) {
            double t = (double)i / steps;
            double floor = dryFloor.applyAsDouble(x + (endX - x) * t, z + (endZ - z) * t);
            if (y - floor > safeDrop) return Double.NEGATIVE_INFINITY;
            y = floor;
        }
        return y;
    }

    public static double segmentDistance(double x, double z, double endX, double endZ, double threatX, double threatZ) {
        double dx = endX - x, dz = endZ - z;
        if (dx == 0 && dz == 0) return Math.hypot(x - threatX, z - threatZ);
        double t = Math.clamp(((threatX - x) * dx + (threatZ - z) * dz) / (dx * dx + dz * dz), 0, 1);
        return Math.hypot(x + t * dx - threatX, z + t * dz - threatZ);
    }

    /** Default retreat ray angles (degrees from straight away). */
    public static final int[] FAN = {0, 25, -25, 50, -50, 80, -80, 100, -100};
    /** Wider fan for clearing a fixed smell source inside a walled pen without stepping through the source itself. */
    public static final int[] CLEAR_FAN = {0, 25, -25, 50, -50, 80, -80, 100, -100, 110, -110, 130, -130};
    /** Stride fractions of reach tried along each ray. */
    public static final double[] STRIDES = {1, .6, .3};

    public record Stand(double x, double y, double z) {}
    public record Routed<P>(P route, double targetX, double targetY, double targetZ) {}

    @FunctionalInterface
    public interface FloorProbe { Stand stand(double nearX, double nearZ); }

    @FunctionalInterface
    public interface RouteProbe<P> { Routed<P> route(Stand stand); }

    /**
     * Evaluate the angle/stride fan and return the highest-scoring routed candidate. When {@code minClear > 0},
     * filters on the routed target's actual 3D distance to {@code (dangerX, dangerY, dangerZ)} so grid rounding
     * or vertical separation never discards a valid exit prematurely.
     */
    public static <P> P pickFan(double fromX, double fromZ, double dangerX, double dangerY, double dangerZ,
                                double reach, Direction direction, int[] angles, double minClear,
                                FloorProbe floors, RouteProbe<P> routes) {
        P best = null;
        double score = Double.NEGATIVE_INFINITY;
        double minClearSq = minClear * minClear;
        for (int angle : angles) {
            var ray = direction.rotate(angle);
            for (double stride : STRIDES) {
                double distance = reach * stride;
                var stand = floors.stand(fromX + ray.x() * distance, fromZ + ray.z() * distance);
                if (stand == null) continue;
                double candidate = scoreCandidate(fromX, fromZ, stand.x(), stand.z(), dangerX, dangerZ, direction);
                if (candidate <= score) continue;
                var routed = routes.route(stand);
                if (routed == null) continue;
                if (minClear > 0) {
                    double dx = routed.targetX() - dangerX, dy = routed.targetY() - dangerY, dz = routed.targetZ() - dangerZ;
                    if (dx * dx + dy * dy + dz * dz < minClearSq) continue;
                }
                best = routed.route();
                score = candidate;
            }
        }
        return best;
    }

    public static double scoreCandidate(double x, double z, double endX, double endZ, double threatX, double threatZ,
                                        Direction committed) {
        if (passesNearThreat(x, z, endX, endZ, threatX, threatZ, 3.8)) return Double.NEGATIVE_INFINITY;
        Direction step = awayUnit(endX, endZ, x, z, 0);
        double gain = Math.hypot(endX - threatX, endZ - threatZ) - Math.hypot(x - threatX, z - threatZ);
        return .55 * step.dot(committed) + .30 * step.dot(awayUnit(x, z, threatX, threatZ, 0))
                + .15 * Math.clamp(gain / 8, 0, 1);
    }

    public static boolean shouldReplan(long age, boolean arrived, boolean stalled, Direction committed, Direction away) {
        return age >= 40 || arrived || stalled || committed.dot(away) < .25;
    }

    private FlightCourse() {}
}

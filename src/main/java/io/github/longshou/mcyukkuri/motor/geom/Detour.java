package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Walking round flat footprints (a placed hat's brim, a standing body's box): a body heading for a point steers for the
 * silhouette corner of the first footprint its straight line crosses, on the shorter side, with its own foot radius clear,
 * and keeps the side it took until the other is clearly shorter; a point it may not stand on moves to the nearest one clear.
 */
public final class Detour {
    /** How much shorter (blocks) the other side must be before a body leaves the side it took. */
    public static final double KEEP = .5;
    /** How far (blocks, along both axes) past a corner a body aims, and past the clearance a moved target lies. */
    public static final double PAST = .05;
    private static final double EPS = 1e-3;
    /** Footprints followed in a row when the way to one corner crosses another. */
    private static final int DEPTH = 3;

    private Detour() {}

    /** A footprint: centre, half extents along its axis (ux, uz) and across it, and whose it is. */
    public record Box(long id, double x, double z, double a, double b, double ux, double uz) {
        public static Box aligned(long id, double minX, double minZ, double maxX, double maxZ) {
            return new Box(id, (minX + maxX) / 2, (minZ + maxZ) / 2, (maxX - minX) / 2, (maxZ - minZ) / 2, 1, 0);
        }
        /** This footprint grown by {@code c} on every side (a body of foot radius c stands outside it where its centre is clear of the grown one). */
        public Box grown(double c) { return new Box(id, x, z, a + c, b + c, ux, uz); }
        private double u(double px, double pz) { return (px - x) * ux + (pz - z) * uz; }
        private double v(double px, double pz) { return (pz - z) * ux - (px - x) * uz; }
        private double[] at(double u, double v) { return new double[]{x + u * ux - v * uz, z + u * uz + v * ux}; }
        /** How far a point lies outside, square-wise (the larger axis distance), negative inside: a body of foot radius r clears it at gap r. */
        public double gap(double px, double pz) { return Math.max(Math.abs(u(px, pz)) - a, Math.abs(v(px, pz)) - b); }
        /** Where along from-to (0 to 1) the segment enters it grown by c; NaN when it misses or only touches. */
        double enter(double fx, double fz, double tx, double tz, double c) {
            double pu = u(fx, fz), pv = v(fx, fz), du = u(tx, tz) - pu, dv = v(tx, tz) - pv, lo = 0, hi = 1;
            for (int axis = 0; axis < 2; axis++) {
                double p = axis == 0 ? pu : pv, d = axis == 0 ? du : dv, half = (axis == 0 ? a : b) + c;
                if (Math.abs(d) < 1e-12) { if (Math.abs(p) >= half) return Double.NaN; continue; }
                double t0 = (-half - p) / d, t1 = (half - p) / d;
                lo = Math.max(lo, Math.min(t0, t1));
                hi = Math.min(hi, Math.max(t0, t1));
                if (lo >= hi) return Double.NaN;
            }
            return lo;
        }
    }

    /** The point to head for now, the footprint and side (+1, -1) it turns round (side 0 heads straight for the target), the
     *  length of that way to the target, and {@code shut}: no corner of the footprint in the way is in sight, or neighbours close
     *  one on either side, so there is no way round to steer by and a planned route must find one. */
    public record Turn(double x, double z, long id, int side, double way, boolean shut) {
        static Turn straight(double fx, double fz, double tx, double tz) { return new Turn(tx, tz, 0, 0, Math.hypot(tx - fx, tz - fz), false); }
    }

    /**
     * From (fx, fz) toward (tx, tz) with foot radius {@code clear}. A footprint is kept no clearer than the body and the target
     * now leave it, so a body pressed close or a target beside it is still reached; one either of them is inside is left to
     * collision. {@code keepId}, {@code keepSide}: the footprint and side taken last.
     */
    public static Turn steer(double fx, double fz, double tx, double tz, double clear, List<Box> boxes, long keepId, int keepSide) {
        return steer(fx, fz, tx, tz, clear, boxes, keepId, keepSide, DEPTH);
    }

    private static Turn steer(double fx, double fz, double tx, double tz, double clear, List<Box> boxes, long keepId, int keepSide, int depth) {
        Box hit = null;
        double first = Double.POSITIVE_INFINITY;
        for (var b : boxes) {
            double c = room(b, fx, fz, tx, tz, clear), t = c < 0 ? Double.NaN : b.enter(fx, fz, tx, tz, c);
            if (t < first) { first = t; hit = b; }
        }
        if (hit == null || depth == 0) return Turn.straight(fx, fz, tx, tz);
        // corners as far out as the body now is, up to its foot radius
        double toTarget = room(hit, fx, fz, tx, tz, clear), c = Math.max(toTarget, Math.min(clear, hit.gap(fx, fz) - EPS));
        double[][] k = corners(hit, c);
        boolean[] seen = new boolean[4];
        int left = -1, right = -1;
        double most = Double.NEGATIVE_INFINITY, least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 4; i++) seen[i] = Double.isNaN(hit.enter(fx, fz, k[i][0], k[i][1], c));
        for (int i = 0; i < 4; i++) {
            // the corner between two in sight is the one the body stands off or at: it turns on the next
            if (!seen[i] || seen[(i + 1) % 4] && seen[(i + 3) % 4]) continue;
            // the way round is told by the footprint, not by the target: a corner passed lies behind the body and the sides would swap
            double dx = hit.x - fx, dz = hit.z - fz, kx = k[i][0] - fx, kz = k[i][1] - fz;
            double angle = Math.atan2(dx * kz - dz * kx, dx * kx + dz * kz);
            if (angle > most) { most = angle; left = i; }
            if (angle < least) { least = angle; right = i; }
        }
        if (left < 0) return new Turn(tx, tz, hit.id(), 0, Math.hypot(tx - fx, tz - fz), true);
        var byLeft = around(hit, k, seen, left, tx, tz, toTarget);
        var byRight = around(hit, k, seen, right, tx, tz, toTarget);
        // a corner inside a neighbour closes its side, the ones still out of sight too: a side taken as far as its closed second corner
        // was left for the other and taken again from there, round and round. A side closed that far out is turned as near as the target
        // itself is kept (it stands in that passage). With both closed there is no way round.
        boolean openLeft = open(byLeft, boxes, hit, fx, fz, tx, tz, clear), openRight = open(byRight, boxes, hit, fx, fz, tx, tz, clear);
        var near = corners(hit, toTarget);
        if (!openLeft) openLeft = open(byLeft = around(hit, near, seen, left, tx, tz, toTarget), boxes, hit, fx, fz, tx, tz, clear);
        if (!openRight) openRight = open(byRight = around(hit, near, seen, right, tx, tz, toTarget), boxes, hit, fx, fz, tx, tz, clear);
        if (!openLeft && !openRight) return new Turn(tx, tz, hit.id(), 0, Math.hypot(tx - fx, tz - fz), true);
        double viaLeft = length(fx, fz, byLeft, tx, tz), viaRight = length(fx, fz, byRight, tx, tz);
        int side = viaLeft <= viaRight ? 1 : -1;
        if (keepId == hit.id() && keepSide != 0 && (keepSide > 0 ? viaLeft : viaRight) <= Math.min(viaLeft, viaRight) + KEEP) side = keepSide;
        if (!(side > 0 ? openLeft : openRight)) side = -side;
        var aim = (side > 0 ? byLeft : byRight).getFirst();
        var next = steer(fx, fz, aim[0], aim[1], clear, boxes, keepId, keepSide, depth - 1);
        return new Turn(next.x(), next.z(), hit.id(), side, side > 0 ? viaLeft : viaRight, next.shut());
    }

    /**
     * The shortest way from (fx, fz) to (tx, tz) among all these footprints at once, corner to corner, on a floor closed in on every side (a
     * nest's hollow): no block route leads there, so it is found here or {@code shut}. Each footprint is kept by its {@link #room} on this leg.
     */
    public static Turn through(double fx, double fz, double tx, double tz, double clear, List<Box> boxes) {
        var kept = new ArrayList<Box>();
        var points = new ArrayList<double[]>(List.of(new double[]{tx, tz}));
        var owners = new ArrayList<Box>();
        owners.add(null);
        for (var b : boxes) {
            double c = room(b, fx, fz, tx, tz, clear);
            if (c < 0) continue;
            kept.add(b.grown(c));
            double out = Math.max(c, Math.min(clear, b.gap(fx, fz) - EPS));
            for (var corner : corners(b, out)) {
                points.add(corner);
                owners.add(b);
            }
        }
        if (clear(kept, fx, fz, tx, tz)) return Turn.straight(fx, fz, tx, tz);
        // the way left from each point, settled outward from the target
        double[] left = new double[points.size()];
        Arrays.fill(left, 1, left.length, Double.POSITIVE_INFINITY);
        boolean[] done = new boolean[left.length];
        int next = -1;
        double way = Double.POSITIVE_INFINITY;
        while (true) {
            int at = -1;
            for (int i = 0; i < left.length; i++) if (!done[i] && (at < 0 || left[i] < left[at])) at = i;
            if (at < 0 || left[at] >= way) break;
            done[at] = true;
            var p = points.get(at);
            double here = left[at] + Math.hypot(p[0] - fx, p[1] - fz);
            if (at > 0 && here < way && clear(kept, fx, fz, p[0], p[1])) { way = here; next = at; }
            for (int i = 1; i < left.length; i++) {
                var q = points.get(i);
                double via = left[at] + Math.hypot(q[0] - p[0], q[1] - p[1]);
                if (!done[i] && via < left[i] && clear(kept, q[0], q[1], p[0], p[1])) left[i] = via;
            }
        }
        if (next < 0) return new Turn(tx, tz, 0, 0, Math.hypot(tx - fx, tz - fz), true);
        var corner = points.get(next);
        var round = owners.get(next);
        double cross = (round.x - fx) * (corner[1] - fz) - (round.z - fz) * (corner[0] - fx);
        return new Turn(corner[0], corner[1], round.id(), cross >= 0 ? 1 : -1, way, false);
    }

    /** Whether nothing of these lies on the line. */
    private static boolean clear(List<Box> kept, double fx, double fz, double tx, double tz) {
        for (var b : kept) if (!Double.isNaN(b.enter(fx, fz, tx, tz, 0))) return false;
        return true;
    }

    /** The corners of a footprint (anticlockwise in its own axes) {@code out} from it, and a little past. */
    private static double[][] corners(Box b, double out) {
        double[][] k = new double[4][];
        for (int i = 0; i < 4; i++) k[i] = b.at((i == 0 || i == 3 ? 1 : -1) * (b.a + out + PAST), (i < 2 ? 1 : -1) * (b.b + out + PAST));
        return k;
    }

    /** The corners turned on one side: the one in sight, then corner to corner away from the body until the target shows. */
    private static List<double[]> around(Box hit, double[][] k, boolean[] seen, int i, double tx, double tz, double c) {
        var corners = new ArrayList<double[]>(4);
        corners.add(k[i]);
        int step = seen[(i + 1) % 4] ? 3 : 1;
        for (int n = 0; n < 3 && !Double.isNaN(hit.enter(k[i][0], k[i][1], tx, tz, c)); n++) corners.add(k[i = (i + step) % 4]);
        return corners;
    }

    /** The way from (fx, fz) by these corners to (tx, tz). */
    private static double length(double fx, double fz, List<double[]> corners, double tx, double tz) {
        double length = 0;
        for (var corner : corners) {
            length += Math.hypot(corner[0] - fx, corner[1] - fz);
            fx = corner[0];
            fz = corner[1];
        }
        return length + Math.hypot(tx - fx, tz - fz);
    }

    /** The clearance a footprint is kept by on a leg from (fx, fz) to (tx, tz): the foot radius, or less where the body or the
     *  target is closer (a body pressed close is never sealed in, a target beside it is reached); -1 when either is inside it. */
    public static double room(Box b, double fx, double fz, double tx, double tz, double clear) {
        double from = b.gap(fx, fz), to = b.gap(tx, tz);
        return from <= 0 || to <= 0 ? -1 : Math.max(0, Math.min(clear, Math.min(from, to)) - EPS);
    }

    /** No other footprint covers one of these corners by the clearance it is kept by on this leg. A corner lies {@link #PAST} beyond where the
     *  body turns: a neighbour that reaches only that far into it leaves a passage as wide as the body needs. */
    private static boolean open(List<double[]> corners, List<Box> boxes, Box except, double fx, double fz, double tx, double tz, double clear) {
        for (var p : corners)
            for (var b : boxes) if (b != except && b.gap(p[0], p[1]) < room(b, fx, fz, tx, tz, clear) - (b.id() < 0 ? 0 : PAST)) return false;
        return true;
    }

    /**
     * Where a body of foot radius {@code clear} stands nearest (tx, tz) with its foot clear of every footprint: the point itself
     * when it already is, else the exits straight out across each footprint it overlaps, nearest first (empty when none is clear).
     */
    public static List<double[]> outside(double tx, double tz, double clear, List<Box> boxes) {
        return outside(tx, tz, clear, boxes, tx, tz);
    }

    /** As {@link #outside(double, double, double, List)}, the exits ordered by the way from (fromX, fromZ) and, twice as heavy, by how far
     *  they lie off the target: a target in the middle of a footprint is stood at on the side the body comes from, not on a side picked by
     *  the target's own offset, but one at an edge (a body standing by a corpse) at that edge, also from across. */
    public static List<double[]> outside(double tx, double tz, double clear, List<Box> boxes, double fromX, double fromZ) {
        var out = new ArrayList<double[]>();
        for (var b : boxes) {
            if (b.gap(tx, tz) >= clear) continue;
            double u = b.u(tx, tz), v = b.v(tx, tz);
            for (int s = -1; s <= 1; s += 2) {
                out.add(b.at(s * (b.a + clear + PAST), v));
                out.add(b.at(u, s * (b.b + clear + PAST)));
            }
        }
        if (out.isEmpty()) return List.of(new double[]{tx, tz});
        out.removeIf(p -> boxes.stream().anyMatch(b -> b.gap(p[0], p[1]) < clear));
        out.sort(Comparator.comparingDouble(p -> Math.hypot(p[0] - fromX, p[1] - fromZ) + 2 * Math.hypot(p[0] - tx, p[1] - tz)));
        return out;
    }
}

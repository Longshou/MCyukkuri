package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.motor.geom.SeparationStep.Turn;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** A sleeper's square body and the circle swept by its headwear when turning. */
public final class NestLayout {
    /** {@code grown}: one of the two big ones, which lie on opposite sides with the young between them. */
    public record Place(double x, double z, float width, double reach, boolean grown) {
        Place at(double x, double z) { return new Place(x, z, width, reach, grown); }
        /** The daylight between the two bodies' boxes. Their headwear may meet: it gives way (pose/BrimTip). */
        public double gap(Place other) { return Math.max(Math.abs(x-other.x),Math.abs(z-other.z))-(width+other.width)*.5; }
        /** How deep the headwear of the two reaches into each other. */
        double brims(Place other) { return Math.max(0, reach+other.reach-Math.hypot(x-other.x,z-other.z)); }
    }
    private NestLayout() {}

    /** How far a sleeper turns from the bed's centre toward the bed's open front (user 12-08: the two parents' faces at an obtuse
     *  angle with the young asleep between them, not face to face): 22.5 degrees, so two sleepers on opposite sides lie at
     *  180 - 2 x 22.5 = 135 degrees, the middle of the 120-150 the user's "钝角" was read as. */
    public static final double SLEEP_TURN = Math.toRadians(22.5);

    /** The way a sleeper lies in a bed: toward the bed's centre ({@code toward}, from its feet), turned toward the bed's open front
     *  ({@code front}, a unit vector) by {@link #SLEEP_TURN} but never past the front itself. Two sleepers on opposite sides then open
     *  a V toward the front with the young in its hollow; a sleeper already facing the front keeps it, one at the centre faces it.
     *  Horizontal unit vector in (x, z). */
    public static Vec sleepFacing(double towardX, double towardZ, double frontX, double frontZ) {
        double length = Math.hypot(towardX, towardZ);
        if (length < 1e-6) return new Vec(frontX, 0, frontZ);
        double x = towardX / length, z = towardZ / length;
        double cross = x * frontZ - z * frontX, between = Math.atan2(Math.abs(cross), x * frontX + z * frontZ);
        double turn = Math.signum(cross) * Math.min(SLEEP_TURN, between);
        return new Vec(x * Math.cos(turn) - z * Math.sin(turn), 0, x * Math.sin(turn) + z * Math.cos(turn));
    }

    /** Whether these bodies can lie down in the empty bed one after another. */
    public static boolean fits(NestResting.Bed bed, List<Place> bodies, double arrival, BiPredicate<Integer,Place> supported) {
        var lying = new ArrayList<Place>();
        for (var body : bodies) {
            int index = lying.size();
            var place = choose(bed.levelHalf(), body, null, lying, null, bodies.size() == 1 && bed.centreFirst(), p -> supported.test(index, p), arrival);
            if (place == null) return false;
            lying.add(place);
        }
        return true;
    }

    /** Squared horizontal distance ranks active entrants. A sleeper already at its stand holds it. */
    public static final float SETTLED = -1, INACTIVE = Float.POSITIVE_INFINITY;
    public static Turn turn(float distance, float peerDistance, int order) {
        if (distance == INACTIVE) return peerDistance == INACTIVE ? Turn.ORDINARY : Turn.YIELD;
        if (distance == SETTLED || peerDistance == INACTIVE) return Turn.PASS;
        if (peerDistance == SETTLED) return Turn.AROUND;
        return distance < peerDistance || distance == peerDistance && order < 0 ? Turn.PASS : Turn.WAIT;
    }

    /** Of two spots alike a body takes the one farther from the way in: whoever comes later finds that free. */
    private static final double DEEP = .05;
    /** Headwear that meets costs a spot more than any snugness gains it: hats touch only where the bed has no other room. */
    private static final double BRIMS = 3;

    /**
     * Where a body lies down in a bed {@code half} wide from its middle, with those {@code there} lying or standing still in it: the snuggest
     * spot, against the rim and near its {@link #company} (for one that wants the {@code middle}, the nearest to it), that is clear of them and
     * {@code good}: it lies whole in the bed there and there is a way to it. A spot it has {@code kept} in mind stays while it is both.
     * {@code front}: a unit vector to the bed's open side, null for a bed without one. Null when there is no room.
     */
    static Place choose(double half, Place body, Place kept, Collection<Place> there, Vec front, boolean middle, Predicate<Place> good, double arrival) {
        Predicate<Place> open = p -> there.stream().allMatch(other -> p.gap(other) >= 2 * arrival);
        for (var first : new Place[]{middle ? body.at(0, 0) : null, kept == null ? null : body.at(kept.x, kept.z)})
            if (first != null && open.test(first) && good.test(first)) return first;
        double limit = half - body.width * .5 - arrival;
        if (limit < 0) return null;
        // Include both extremes and the centre. Each grid step is at most half a model pixel: two broad-brimmed adults and the
        // limit of a bed differ by a few hundredths, and a coarser grid can step over the one seat that clears both.
        int steps = Math.max(1, (int)Math.ceil(limit * 32));
        var in = front != null ? front : wayIn(half, body);
        Place best = null;
        double score = Double.NEGATIVE_INFINITY;
        for (int i = -steps; i <= steps; i++) for (int j = -steps; j <= steps; j++) {
            var p = body.at(i * limit / steps, j * limit / steps);
            if (!open.test(p)) continue;
            double out = (double)(i * i + j * j) / (steps * steps), deep = -p.x * in.x() - p.z * in.z();
            double rank = middle ? -out : out + DEEP * deep + company(p, there, front) - BRIMS * there.stream().mapToDouble(p::brims).sum();
            if (rank > score && good.test(p)) { best = p; score = rank; }
        }
        return best;
    }

    /** A bed open all round is entered from where the body comes; one that stands in it already stays on its side. */
    private static Vec wayIn(double half, Place body) {
        double far = Math.hypot(body.x, body.z), side = Math.max(Math.abs(body.x), Math.abs(body.z)) > half ? 1 : -1;
        return far < 1e-6 ? Vec.ZERO : new Vec(side * body.x / far, 0, side * body.z / far);
    }

    /** How well a body lies here beside the others: a grown one opposite the other grown one, a young one face to face with the nearest grown
     *  one, or while there is none with the nearest: the young lie in the hollow before their parents' faces and not behind them. */
    private static double company(Place p, Collection<Place> there, Vec front) {
        boolean grown = there.stream().anyMatch(Place::grown);
        // One that comes to the young alone leaves them, and the other grown one, the room in the middle.
        if (there.isEmpty() || p.grown && !grown) return 0;
        var face = face(p, front);
        return -there.stream().filter(other -> other.grown == grown).mapToDouble(other -> {
            var theirs = face(other, front);
            return p.grown ? Math.hypot(p.x + other.x, p.z + other.z) : Math.hypot(face.x() - theirs.x(), face.z() - theirs.z());
        }).min().orElseThrow();
    }

    /** The middle of a sleeper's face: it looks to the bed's centre, turned to the open side ({@link #sleepFacing}). */
    private static Vec face(Place p, Vec front) {
        double length = Math.hypot(p.x, p.z);
        var way = front != null ? sleepFacing(-p.x, -p.z, front.x(), front.z()) : length < 1e-6 ? Vec.ZERO : new Vec(-p.x / length, 0, -p.z / length);
        return new Vec(p.x + way.x() * p.width * .5, 0, p.z + way.z() * p.width * .5);
    }
}

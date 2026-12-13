package io.github.longshou.mcyukkuri.social;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Where the treasures of one nest lie: the places the owner may stand to set one down, and from each the direction its mouth puts the
 * picture on the floor. Pure floor-plan geometry (x, z); the world supplies only whether a point is floor ({@code supported}).
 */
final class TreasureSpots {
    /** A point on the floor plan. */
    record Point(double x, double z) {
        Point plus(Point o) { return new Point(x + o.x, z + o.z); }
        Point times(double k) { return new Point(x * k, z * k); }
        double to(Point o) { return Math.hypot(x - o.x, z - o.z); }
    }

    /** The least distance between two pictures' centres: each is 0.4 wide and lies flat, so they never cover one another. */
    static final double APART = .45;
    /** How far the other standing places lie from the rest spot. */
    static final double RING = .7;
    private static final float[] TURNS = {0, 50, -50, 100, -100, 150, -150};
    private static final float[] AROUND = {0, 72, -72, 144, -144, 180};

    /** The standing places in order of preference: the rest spot itself, then a ring round it starting toward the doorway. */
    static List<Point> stands(Point rest, float inward) {
        var all = new ArrayList<Point>();
        all.add(rest);
        for (float turn : AROUND) all.add(rest.plus(heading(inward + turn).times(RING)));
        return all;
    }

    /**
     * The unit direction in which a body at {@code body} puts a treasure down with its mouth {@code reach} ahead: the first one whose
     * landing point is floor and clear of every picture already {@code lying}; null when no direction from here is free.
     */
    @Nullable static Point direction(Point body, double reach, float inward, List<Point> lying, Predicate<Point> supported) {
        for (float turn : TURNS) {
            var dir = heading(inward + turn);
            var landing = body.plus(dir.times(reach));
            if (lying.stream().noneMatch(d -> d.to(landing) < APART) && supported.test(landing)) return dir;
        }
        return null;
    }

    private static Point heading(double yawDegrees) {
        double angle = Math.toRadians(yawDegrees);
        return new Point(-Math.sin(angle), Math.cos(angle));
    }

    private TreasureSpots() {}
}

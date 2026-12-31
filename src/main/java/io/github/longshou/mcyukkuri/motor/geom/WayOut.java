package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayDeque;
import java.util.HashSet;

/**
 * Whether a body of some size could get away from where it stands: a bounded flood of half-block moves, so an opening it only
 * fits off a block's middle still counts. It has got away under open sky, or farther off than any hollow reaches.
 */
public final class WayOut {
    /** The floor under the body centred at (x, z), reached from a floor at {@code y}; NaN where it does not fit. */
    @FunctionalInterface public interface Ground { double floor(double x, double z, double y); }
    @FunctionalInterface public interface Sky { boolean open(double x, double y, double z); }

    private static final double STRIDE = .5;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private WayOut() {}

    public static boolean leads(double x, double y, double z, double reach, Ground ground, Sky sky) {
        if (sky.open(x, y, z)) return true;
        int far = (int) Math.ceil(reach / STRIDE);
        record Step(int dx, int dz, double y) {}
        var seen = new HashSet<Long>();
        var queue = new ArrayDeque<Step>();
        seen.add(0L);
        queue.add(new Step(0, 0, y));
        while (!queue.isEmpty()) {
            var from = queue.poll();
            for (var side : SIDES) {
                int dx = from.dx() + side[0], dz = from.dz() + side[1];
                long key = (long) dx << 32 | dz & 0xffffffffL;
                if (seen.contains(key)) continue;
                double px = x + dx * STRIDE, pz = z + dz * STRIDE, py = ground.floor(px, pz, from.y());
                // A place refused from one height may still be stepped onto from another.
                if (Double.isNaN(py)) continue;
                if (Math.max(Math.abs(dx), Math.abs(dz)) >= far || sky.open(px, py, pz)) return true;
                seen.add(key);
                queue.add(new Step(dx, dz, py));
            }
        }
        return false;
    }
}

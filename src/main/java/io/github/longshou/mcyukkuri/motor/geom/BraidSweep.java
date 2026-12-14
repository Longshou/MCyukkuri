package io.github.longshou.mcyukkuri.motor.geom;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Marisa's braid carried through the captain's drifting and rowing clips
 * ({@code data/mcyukkuri/braid_sweep.json}, written by {@code scripts/motion_braid_sweep.py}): each pose is the
 * braid chain in captain model units, and the sweep is the union of its capsule segments. A hull-local vertical
 * disc is tested against it after the captain's seat, turn and scale are undone, so a brim place can be refused
 * before a young's own body or worn hat could be crossed by the moving braid.
 */
public final class BraidSweep {
    private static final BraidSweep MARISA = read("/data/mcyukkuri/braid_sweep.json");
    private static final int GOLDEN_STEPS = 12;
    private final double radius;
    private final double[][] segments;

    private BraidSweep(double radius, double[][] segments) {
        this.radius = radius;
        this.segments = segments;
    }

    public static BraidSweep marisa() { return MARISA; }

    public double radius() { return radius; }

    /**
     * Whether {@code disc}, a vertical cylinder in hull-local units, meets the swept braid when the captain's feet
     * rest at {@code seat} (hull-local units), turned {@code yaw} radians relative to the hull and drawn at
     * {@code scale} hat-local units per captain model unit.
     */
    public boolean hits(double seatX, double seatY, double seatZ, double yaw, double scale, Disc disc) {
        double c = Math.cos(yaw), s = Math.sin(yaw);
        double dx = (disc.x() - seatX) / scale, dz = (disc.z() - seatZ) / scale;
        double x = dx * c + dz * s, z = -dx * s + dz * c;
        double r = disc.r() / scale, bottom = (disc.bottom() - seatY) / scale, top = (disc.top() - seatY) / scale;
        double reach = radius + r;
        for (var seg : segments) {
            if (x + reach < Math.min(seg[0], seg[3]) || x - reach > Math.max(seg[0], seg[3])
                    || z + reach < Math.min(seg[2], seg[5]) || z - reach > Math.max(seg[2], seg[5])
                    || top + radius < Math.min(seg[1], seg[4]) || bottom - radius > Math.max(seg[1], seg[4])) continue;
            if (closest(seg, x, z, r, bottom, top) <= radius) return true;
        }
        return false;
    }

    /** Least distance from the segment to the vertical cylinder (axis x,z, radius r, height bottom..top). The distance to a convex set is convex along a line, so golden-section search finds the minimum. */
    private static double closest(double[] seg, double x, double z, double r, double bottom, double top) {
        double low = 0, high = 1;
        double one = low + (high - low) * .382, two = low + (high - low) * .618;
        double f1 = distance(seg, one, x, z, r, bottom, top), f2 = distance(seg, two, x, z, r, bottom, top);
        for (int i = 0; i < GOLDEN_STEPS; i++) {
            if (f1 < f2) {
                high = two; two = one; f2 = f1;
                one = low + (high - low) * .382; f1 = distance(seg, one, x, z, r, bottom, top);
            } else {
                low = one; one = two; f1 = f2;
                two = low + (high - low) * .618; f2 = distance(seg, two, x, z, r, bottom, top);
            }
        }
        return Math.min(f1, f2);
    }

    private static double distance(double[] seg, double t, double x, double z, double r, double bottom, double top) {
        double px = seg[0] + (seg[3] - seg[0]) * t, py = seg[1] + (seg[4] - seg[1]) * t, pz = seg[2] + (seg[5] - seg[2]) * t;
        double horizontal = Math.max(0, Math.hypot(px - x, pz - z) - r);
        double vertical = Math.max(0, Math.max(bottom - py, py - top));
        return Math.hypot(horizontal, vertical);
    }

    private static BraidSweep read(String path) {
        try (InputStream stream = BraidSweep.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException(path + ": missing resource");
            var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (data.get("format").getAsInt() != 1) throw new IllegalStateException(path + ": unsupported format");
            int joints = data.get("joints").getAsInt(), values = joints * 3;
            if (joints < 2) throw new IllegalStateException(path + ": a braid needs at least two joints");
            var poses = data.getAsJsonArray("poses");
            if (poses.size() == 0) throw new IllegalStateException(path + ": no poses");
            var segments = new ArrayList<double[]>();
            for (var raw : poses) {
                var pose = raw.getAsJsonArray();
                if (pose.size() != values) throw new IllegalStateException(path + ": pose joint count mismatch");
                double[] flat = new double[values];
                for (int i = 0; i < values; i++) flat[i] = pose.get(i).getAsDouble();
                for (int j = 0; j + 1 < joints; j++) {
                    int a = j * 3, b = a + 3;
                    segments.add(new double[]{flat[a], flat[a + 1], flat[a + 2], flat[b], flat[b + 1], flat[b + 2]});
                }
            }
            double radius = data.get("radius").getAsDouble();
            if (!(radius > 0) || !Double.isFinite(radius)) throw new IllegalStateException(path + ": invalid radius");
            return new BraidSweep(radius, segments.toArray(double[][]::new));
        } catch (IOException e) {
            throw new IllegalStateException(path + ": unreadable", e);
        }
    }
}

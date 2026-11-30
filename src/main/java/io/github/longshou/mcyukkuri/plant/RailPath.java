package io.github.longshou.mcyukkuri.plant;

/**
 * The path a loading arm's trolley follows: a polyline through the centres of the rail cells, pivoting at each corner. Parameter {@code s} is the
 * length along it. Plain doubles only, so the geometry is testable without Minecraft.
 */
public final class RailPath {
    private final double[] x, z, cumulative;

    public RailPath(double[] x, double[] z) {
        this.x = x.clone();
        this.z = z.clone();
        cumulative = new double[x.length];
        for (int i = 1; i < x.length; i++) cumulative[i] = cumulative[i - 1] + Math.hypot(x[i] - x[i - 1], z[i] - z[i - 1]);
    }

    public double length() { return cumulative[cumulative.length - 1]; }

    private int segment(double s) {
        int i = 0;
        while (i < x.length - 2 && cumulative[i + 1] < s) i++;
        return i;
    }

    /** The point at length {@code s} (clamped to the path), as {x, z}. */
    public double[] at(double s) {
        if (x.length == 1) return new double[] {x[0], z[0]};
        s = Math.clamp(s, 0, length());
        int i = segment(s);
        double span = cumulative[i + 1] - cumulative[i];
        double t = span == 0 ? 0 : (s - cumulative[i]) / span;
        return new double[] {x[i] + (x[i + 1] - x[i]) * t, z[i] + (z[i + 1] - z[i]) * t};
    }

    /** The heading of the segment at {@code s}, degrees: 0 along +x, 90 along +z. */
    public double heading(double s) {
        if (x.length == 1) return 0;
        int i = segment(Math.clamp(s, 0, length()));
        return Math.toDegrees(Math.atan2(z[i + 1] - z[i], x[i + 1] - x[i]));
    }

    /** The nearest point of the path to (px, pz): {s, distance}. */
    public double[] project(double px, double pz) {
        if (x.length == 1) return new double[] {0, Math.hypot(px - x[0], pz - z[0])};
        double bestS = 0, bestD = Double.MAX_VALUE;
        for (int i = 0; i + 1 < x.length; i++) {
            double dx = x[i + 1] - x[i], dz = z[i + 1] - z[i];
            double len2 = dx * dx + dz * dz;
            double t = Math.clamp(((px - x[i]) * dx + (pz - z[i]) * dz) / len2, 0, 1);
            double d = Math.hypot(px - (x[i] + dx * t), pz - (z[i] + dz * t));
            if (d < bestD) { bestD = d; bestS = cumulative[i] + Math.sqrt(len2) * t; }
        }
        return new double[] {bestS, bestD};
    }
}

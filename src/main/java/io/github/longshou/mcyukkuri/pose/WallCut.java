package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ends rigid headwear where it enters a wall. A brim is a few large flat pieces: pressing their corners aside would drag the whole
 * plate through the hair, so the part behind the wall's surface is cut off and the rest keeps its shape.
 */
public final class WallCut {
    /** Vertex layout: position first, then attributes that vary linearly over a polygon (uv, normal). */
    public static final int STRIDE = 8;

    @FunctionalInterface public interface Sink { void polygon(float[] vertices, int count); }

    private record Plane(int axis, float at, boolean above) {
        float inside(float[] vertices, int k) { float past = vertices[k * STRIDE + axis] - at; return above ? past : -past; }
    }

    private final List<List<Plane>> walls = new ArrayList<>();

    public void clear() { walls.clear(); }
    public boolean isEmpty() { return walls.isEmpty(); }

    /** One collision box beside the body axis, in the vertices' frame. Everything beyond its near surface counts as behind it, so
     *  that nothing shows on the far side of a pane. */
    public void add(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        var planes = new ArrayList<Plane>(6);
        span(planes, 0, minX, maxX);
        span(planes, 2, minZ, maxZ);
        planes.add(new Plane(1, minY, true));
        planes.add(new Plane(1, maxY, false));
        walls.add(planes);
    }
    private static void span(List<Plane> planes, int axis, float min, float max) {
        if (max >= 0) planes.add(new Plane(axis, min, true));
        if (min <= 0) planes.add(new Plane(axis, max, false));
    }

    /** Hand on the pieces of a convex polygon that lie outside every wall. */
    public void cut(float[] polygon, int count, Sink sink) { cut(polygon, count, 0, sink); }

    private void cut(float[] polygon, int count, int wall, Sink sink) {
        for (; wall < walls.size(); wall++) {
            var planes = walls.get(wall);
            if (planes.stream().anyMatch(plane -> clear(plane, polygon, count))) continue;
            var rest = polygon;
            int left = count;
            for (var plane : planes) {
                var free = side(plane, rest, left, false);
                if (free.length > 0) cut(free, free.length / STRIDE, wall + 1, sink);
                rest = side(plane, rest, left, true);
                left = rest.length / STRIDE;
            }
            return;
        }
        sink.polygon(polygon, count);
    }

    private static boolean clear(Plane plane, float[] polygon, int count) {
        for (int k = 0; k < count; k++) if (plane.inside(polygon, k) > 0) return false;
        return true;
    }

    /** The part of the polygon on one side of the plane; empty when nothing but an edge touches that side. */
    private static float[] side(Plane plane, float[] polygon, int count, boolean inside) {
        float sign = inside ? 1 : -1;
        var out = new float[(count + 2) * STRIDE];
        int n = 0;
        boolean any = false;
        for (int k = 0; k < count; k++) {
            int next = (k + 1) % count;
            float a = sign * plane.inside(polygon, k), b = sign * plane.inside(polygon, next);
            if (a >= 0) { System.arraycopy(polygon, k * STRIDE, out, n++ * STRIDE, STRIDE); any |= a > 0; }
            if (a > 0 && b < 0 || a < 0 && b > 0) {
                float t = a / (a - b);
                for (int i = 0; i < STRIDE; i++)
                    out[n * STRIDE + i] = polygon[k * STRIDE + i] + (polygon[next * STRIDE + i] - polygon[k * STRIDE + i]) * t;
                n++;
            }
        }
        return any ? Arrays.copyOf(out, n * STRIDE) : new float[0];
    }
}

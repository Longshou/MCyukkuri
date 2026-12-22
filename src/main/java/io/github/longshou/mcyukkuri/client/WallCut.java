package io.github.longshou.mcyukkuri.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ends rigid headwear where it enters a wall. A brim is a few large flat pieces: pressing their corners aside would drag the whole
 * plate through the hair, so each piece is first split at the wall's surface. What is in front keeps its shape; what is behind is
 * pressed flat onto the surface, where it closes the cut for whoever looks through a pane.
 */
final class WallCut {
    /** Vertex layout: position first, then attributes that vary linearly over a polygon (uv, normal). */
    static final int STRIDE = 8;
    /** A pressed piece keeps this share of its depth, just inside the wall, so that the outermost one still covers the others. */
    private static final float PRESSED = .002f;
    /** Blocks of one wall touch within this distance. */
    private static final float SEAM = 1f / 1024;

    @FunctionalInterface interface Sink { void polygon(float[] vertices, int count); }

    private record Plane(int axis, float at, boolean above) {
        float inside(float[] vertices, int k) { float past = vertices[k * STRIDE + axis] - at; return above ? past : -past; }
        float deepest(float[] vertices, int count) {
            float deepest = 0;
            for (int k = 0; k < count; k++) deepest = Math.max(deepest, inside(vertices, k));
            return deepest;
        }
    }

    /** The planes that bound a wall, and those of them that face the body axis. */
    private record Wall(List<Plane> planes, List<Plane> surfaces) {
        static Wall of(float[] box) {
            var planes = new ArrayList<Plane>(6);
            var surfaces = new ArrayList<Plane>(2);
            for (int axis = 0; axis < 3; axis += 2) {
                // Everything beyond the near surface counts as behind it, so that nothing shows on the far side of a pane.
                int first = planes.size();
                if (box[axis + 3] >= 0) planes.add(new Plane(axis, box[axis], true));
                if (box[axis] <= 0) planes.add(new Plane(axis, box[axis + 3], false));
                if (planes.size() == first + 1) surfaces.add(planes.get(first));
            }
            planes.add(new Plane(1, box[1], true));
            planes.add(new Plane(1, box[4], false));
            return new Wall(planes, surfaces);
        }
        /** Whether some corner lies past every one of the planes; asked for each quad of a hat, so without a stream. */
        boolean entered(float[] vertices, int count) {
            for (var plane : planes) if (plane.deepest(vertices, count) <= 0) return false;
            return true;
        }
    }

    private final List<float[]> boxes = new ArrayList<>();
    private List<Wall> walls;

    void clear() { boxes.clear(); walls = null; }
    boolean isEmpty() { return boxes.isEmpty(); }

    /** One collision box beside the body axis, in the vertices' frame. Blocks in a row become one wall without inner surfaces. */
    void add(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        float[] box = {minX, minY, minZ, maxX, maxY, maxZ};
        for (int i = boxes.size() - 1; i >= 0; i--) {
            var other = boxes.get(i);
            if (!inRow(box, other, 0, 2) && !inRow(box, other, 2, 0)) continue;
            for (int axis = 0; axis < 3; axis++) {
                box[axis] = Math.min(box[axis], other[axis]);
                box[axis + 3] = Math.max(box[axis + 3], other[axis + 3]);
            }
            boxes.remove(i);
            i = boxes.size();
        }
        boxes.add(box);
        walls = null;
    }
    private static boolean inRow(float[] a, float[] b, int along, int across) {
        return a[along] <= b[along + 3] + SEAM && b[along] <= a[along + 3] + SEAM
                && same(a[across], b[across]) && same(a[across + 3], b[across + 3]) && same(a[1], b[1]) && same(a[4], b[4]);
    }
    private static boolean same(float a, float b) { return Math.abs(a - b) <= SEAM; }

    /** Hand on the pieces of a convex polygon: as they are in front of every wall, pressed flat behind one. */
    void cut(float[] polygon, int count, Sink sink) {
        if (walls == null) walls = boxes.stream().map(Wall::of).toList();
        cut(polygon, count, 0, sink);
    }

    private void cut(float[] polygon, int count, int index, Sink sink) {
        for (; index < walls.size(); index++) {
            var wall = walls.get(index);
            if (!wall.entered(polygon, count)) continue;
            var rest = polygon;
            int left = count;
            for (var plane : wall.planes) {
                var free = side(plane, rest, left, false);
                if (free.length > 0) cut(free, free.length / STRIDE, index + 1, sink);
                rest = side(plane, rest, left, true);
                left = rest.length / STRIDE;
            }
            if (left > 0) press(wall, rest, left, sink);
            return;
        }
        sink.polygon(polygon, count);
    }

    /** At a wall's outer corner the piece goes to the surface it has passed least. */
    private static void press(Wall wall, float[] polygon, int count, Sink sink) {
        Plane nearest = null;
        for (var surface : wall.surfaces)
            if (nearest == null || surface.deepest(polygon, count) < nearest.deepest(polygon, count)) nearest = surface;
        if (nearest == null) return;
        for (int k = 0; k < count; k++) {
            int i = k * STRIDE + nearest.axis;
            polygon[i] = nearest.at + (polygon[i] - nearest.at) * PRESSED;
        }
        sink.polygon(polygon, count);
    }

    /** The part of the polygon on one side of the plane, always a copy; empty when nothing but an edge touches that side. */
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

package io.github.longshou.mcyukkuri.pose;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The way between two posed bodies, skin to skin. A clip in which one body does something to another says only when it is how near
 * ({@link Clips.Approach}); the way itself is measured here on the two as they are drawn, so a lick reaches a newborn as well as a
 * half-grown young, from every kind, wherever inside the band of their contact the two really stand.
 */
public final class SkinGap {
    /** The farthest a body moves out of its stand toward the other, and back from it (model units). */
    private static final float FAR = 6, BACK = 1.6f;
    /** Of a care pair, how fast the smaller one's part of the motion grows as the other gets bigger (project design). */
    private static final double SMALLER_MOVES = 2.5;

    /**
     * One body at rest (model units): its bare skin as the half spaces of its convex hull ({@code nx, ny, nz, distance} rows), and the
     * points of it a face can meet ({@code x, y, z} rows: skin, hair and ornament, the outermost of each half unit), and of these the skin alone.
     */
    public record Body(float[] hull, float[] shell, float[] skin) {}

    private SkinGap() {}

    /** The body of a mesh (eight floats a vertex) from the start and count pairs of its bare skin and of all that can be met. */
    public static Body body(float[] mesh, int[] skin, int[] met) {
        var normals = new LinkedHashMap<Integer, Vector3f>();
        Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f();
        for (int range = 0; range < skin.length; range += 2) for (int i = skin[range]; i < skin[range] + skin[range + 1]; i += 3) {
            point(mesh, i, a); point(mesh, i + 1, b).sub(a); point(mesh, i + 2, c).sub(a);
            var normal = b.cross(c, new Vector3f());
            if (normal.lengthSquared() < 1e-12f) continue;
            normal.normalize();
            // The winding is not asked: both sides of every facet bound the hull.
            for (int side = 0; side < 2; side++, normal = new Vector3f(normal).negate())
                normals.putIfAbsent(Math.round(normal.x * 10) * 441 + Math.round(normal.y * 10) * 21 + Math.round(normal.z * 10), normal);
        }
        var hull = new float[normals.size() * 4];
        int row = 0;
        for (var normal : normals.values()) {
            float far = -Float.MAX_VALUE;
            for (int range = 0; range < skin.length; range += 2) for (int i = skin[range]; i < skin[range] + skin[range + 1]; i++)
                far = Math.max(far, normal.dot(mesh[i * 8], mesh[i * 8 + 1], mesh[i * 8 + 2]));
            hull[row++] = normal.x; hull[row++] = normal.y; hull[row++] = normal.z; hull[row++] = far;
        }
        return new Body(hull, outermost(mesh, met), outermost(mesh, skin));
    }

    private static float[] outermost(float[] mesh, int[] ranges) {
        float top = 0;
        for (int range = 0; range < ranges.length; range += 2) for (int i = ranges[range]; i < ranges[range] + ranges[range + 1]; i++) top = Math.max(top, mesh[i * 8 + 1]);
        var outer = new HashMap<Long, Vector3f>();
        var middle = new Vector3f(0, top / 2, 0);
        for (int range = 0; range < ranges.length; range += 2) for (int i = ranges[range]; i < ranges[range] + ranges[range + 1]; i++) {
            var point = point(mesh, i, new Vector3f());
            long cell = (Math.round(point.x * 2) + 512L) << 20 | (Math.round(point.y * 2) + 512L) << 10 | Math.round(point.z * 2) + 512L;
            outer.merge(cell, point, (old, at) -> at.distanceSquared(middle) > old.distanceSquared(middle) ? at : old);
        }
        var points = new float[outer.size() * 3];
        int k = 0;
        for (var point : outer.values()) { points[k++] = point.x; points[k++] = point.y; points[k++] = point.z; }
        return points;
    }

    private static Vector3f point(float[] mesh, int i, Vector3f out) { return out.set(mesh[i * 8], mesh[i * 8 + 1], mesh[i * 8 + 2]); }

    /**
     * How far {@code self}, posed by {@code root}, has to go along {@code way} (a unit vector of its own frame) until its skin lies
     * {@code press} deep on the first point of {@code other}, posed by {@code theirs} in the same frame; negative when it is on it already.
     * Asked from both sides: a small one in front of a broad cheek fits between the few points of it, and meets it with its own.
     */
    public static float between(Body self, Matrix4f root, Body other, Matrix4f theirs, Vector3f way, float press) {
        var back = new Matrix4f(root).invert();
        var map = back.mul(theirs, new Matrix4f());
        var step = back.transformDirection(new Vector3f(way));
        float best = first(self.hull, other.shell, map, step, press, Float.MAX_VALUE);
        var in = map.invert(new Matrix4f());
        var toward = in.transformDirection(new Vector3f(step).negate());
        best = first(other.hull, self.skin, in, toward, press * toward.length() / step.length(), best);
        return best == Float.MAX_VALUE ? 0 : Math.clamp(best, -BACK, FAR);
    }

    /** How far a hull goes along {@code step} until the first of {@code points}, taken into its frame by {@code map}, lies {@code press} deep in it; at most {@code best}. */
    private static float first(float[] hull, float[] points, Matrix4f map, Vector3f step, float press, float best) {
        int planes = hull.length / 4;
        var rate = new float[planes];
        for (int i = 0; i < planes; i++) rate[i] = hull[i * 4] * step.x + hull[i * 4 + 1] * step.y + hull[i * 4 + 2] * step.z;
        var slack = new float[planes];
        var point = new Vector3f();
        for (int p = 0; p < points.length; p += 3) {
            map.transformPosition(point.set(points[p], points[p + 1], points[p + 2]));
            float first = -Float.MAX_VALUE;
            for (int i = 0; i < planes && first < best; i++) {
                slack[i] = hull[i * 4 + 3] - hull[i * 4] * point.x - hull[i * 4 + 1] * point.y - hull[i * 4 + 2] * point.z - press;
                if (rate[i] > 1e-6f) first = Math.max(first, -slack[i] / rate[i]);
            }
            if (first >= best) continue;
            boolean met = true;
            for (int i = 0; i < planes && met; i++) met = rate[i] > 1e-6f || slack[i] + first * rate[i] >= 0;
            if (met) best = first;
        }
        return best;
    }

    /**
     * How much of a motion both bodies of a pair share falls to the one that is {@code size} times the other: 1 with a partner of its own size,
     * toward 0 for a big one, which keeps still for the small one, toward 2 for a small one, which does the moving.
     */
    public static float part(double size) { return (float) (2 / (1 + Math.pow(size, SMALLER_MOVES))); }

    /** Poses a rig ({@code rest} under it) by a clip, between its still, even and lively way by that part (1: the clip as it is). */
    public static void sample(Map<String, Clips.Clip> clips, Clips.Clip clip, float seconds, float part, float[][] rest, float[][] pose) {
        clip.sample(seconds, pose);
        var other = other(clips, clip, part);
        if (other == null) return;
        var there = new float[pose.length][];
        for (int b = 0; b < there.length; b++) there[b] = rest[b].clone();
        other.sample(seconds, there);
        float q = Math.abs(part - 1);
        for (int b = 0; b < pose.length; b++) for (int c = 0; c < 9; c++) pose[b][c] += (there[b][c] - pose[b][c]) * q;
    }

    /** The pose of the root alone by a clip, as {@link #sample} has it. */
    public static Matrix4f root(Map<String, Clips.Clip> clips, Clips.Clip clip, float seconds, float part, Rig.Bone[] bones, int root, float[] rest) {
        var value = rootValue(clip, seconds, root, rest);
        var other = other(clips, clip, part);
        if (other != null) {
            var there = rootValue(other, seconds, root, rest);
            for (int c = 0; c < 9; c++) value[c] += (there[c] - value[c]) * Math.abs(part - 1);
        }
        return Compose.local(new Matrix4f(), bones[root], value);
    }

    private static float[] rootValue(Clips.Clip clip, float seconds, int root, float[] rest) {
        var value = rest.clone();
        for (var track : clip.tracks) if (track.bone == root) track.sample(clip.time(seconds), value);
        return value;
    }

    private static Clips.Clip other(Map<String, Clips.Clip> clips, Clips.Clip clip, float part) {
        return part == 1 ? null : clips.get(part < 1 ? clip.pair.still() : clip.pair.lively());
    }

    /**
     * Moves the root of a body over the ground as its clip comes near the other one: {@code near} of the way to its skin, {@code stand} of the
     * way to the distance the clip was authored for. {@code to}: the other's middle in this body's frame.
     */
    public static void approach(float[] value, Map<String, Clips.Clip> clips, Clips.Clip clip, float seconds, float part,
                                Body self, Matrix4f root, Body other, Matrix4f theirs, Vector3f to) {
        var way = new Vector3f(to.x, 0, to.z);
        float distance = way.length(), time = clip.time(seconds);
        if (distance < 1e-3f) return;
        way.div(distance);
        float go = way(clip.pair.approach(), time, self, root, other, theirs, way, distance);
        var more = other(clips, clip, part);
        if (more != null) go += (way(more.pair.approach(), time, self, root, other, theirs, way, distance) - go) * Math.abs(part - 1);
        value[0] += go * way.x;
        value[2] += go * way.z;
    }

    private static float way(Clips.Approach keys, float time, Body self, Matrix4f root, Body other, Matrix4f theirs, Vector3f way, float distance) {
        if (keys == null) return 0;
        float near = keys.near(time), stand = keys.stand(time);
        return (near == 0 ? 0 : near * between(self, root, other, theirs, way, keys.press(time)))
                + (stand == 0 ? 0 : stand * Math.clamp(distance - keys.distance(), -BACK, BACK));
    }
}

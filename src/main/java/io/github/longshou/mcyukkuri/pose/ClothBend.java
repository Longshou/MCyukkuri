package io.github.longshou.mcyukkuri.pose;

import java.util.TreeMap;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * How the posed body bends what lies on it. The body's skin is a stack of rings, each riding a blend of two slice bones; between them a
 * point rides the blend of its neighbours, so cloth cut on the straight body and bent with this leans, squashes and turns exactly as the
 * skin under it. {@link #straighten} is the way back: a posed point's place on the straight body. Model units.
 */
final class ClothBend {
    private static final int MOST = 12;
    private final int[] first, second;
    private final float[] weight, height;
    /** Per ring the blended matrix and its inverse, three rows of four each. */
    private final float[] way, back;
    private final Matrix4f blend = new Matrix4f();
    private final float[] m = new float[12];
    /** Whether the bend from this ring to the next is one and the same, and the ring under the height last asked for. */
    private final boolean[] even;
    private int level;

    /** The rings of the body's own vertices. */
    ClothBend(float[] rest, int stride, int[] body, Skin.Binding[] bindings) {
        var rings = new TreeMap<Integer, Integer>();
        for (int v : body) rings.putIfAbsent(Math.round(rest[v * stride + 1] * 50), v);
        var all = rings.values().stream().mapToInt(Integer::intValue).toArray();
        int n = Math.min(MOST, all.length);
        first = new int[n]; second = new int[n]; weight = new float[n]; height = new float[n];
        way = new float[n * 12]; back = new float[n * 12]; even = new boolean[n];
        for (int i = 0; i < n; i++) {
            int v = all[n == 1 ? 0 : Math.round(i * (all.length - 1f) / (n - 1))];
            first[i] = bindings[v].first(); second[i] = bindings[v].second(); weight[i] = bindings[v].weight();
            height[i] = rest[v * stride + 1];
        }
    }

    /** Takes the bones as this frame has posed them; null for the resting body. */
    void pose(Matrix4f[] world) {
        for (int i = 0; i < height.length; i++) {
            if (world == null) blend.identity();
            else {
                blend.set(world[first[i]]);
                if (weight[i] > 0) blend.lerp(world[second[i]], weight[i]);
            }
            store(blend, way, i * 12);
            store(blend.invertAffine(), back, i * 12);
        }
        for (int i = 0; i < height.length; i++) {
            float far = 0;
            if (i + 1 < height.length) for (int c = 0; c < 12; c++) far = Math.max(far, Math.abs(way[i * 12 + 12 + c] - way[i * 12 + c]) * (c % 4 == 3 ? .15f : 1));
            even[i] = far < .0015f;
        }
    }

    private static void store(Matrix4f from, float[] to, int at) {
        to[at] = from.m00(); to[at + 1] = from.m10(); to[at + 2] = from.m20(); to[at + 3] = from.m30();
        to[at + 4] = from.m01(); to[at + 5] = from.m11(); to[at + 6] = from.m21(); to[at + 7] = from.m31();
        to[at + 8] = from.m02(); to[at + 9] = from.m12(); to[at + 10] = from.m22(); to[at + 11] = from.m32();
    }

    private void at(float[] table, float y) {
        int last = height.length - 1, k = 0;
        while (k < last - 1 && y > height[k + 1]) k++;
        level = k;
        float share = last == 0 ? 0 : Math.clamp((y - height[k]) / (height[k + 1] - height[k]), 0f, 1f);
        int a = k * 12, b = Math.min(k + 1, last) * 12;
        for (int i = 0; i < 12; i++) m[i] = table[a + i] + (table[b + i] - table[a + i]) * share;
    }

    /** The bend at a height as a whole. */
    void at(float height, Matrix4f out) {
        at(way, height);
        out.set(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0, m[3], m[7], m[11], 1);
    }

    /** Bends a point of the straight body. */
    void bend(Vector3f p) {
        at(way, p.y);
        float x = p.x, y = p.y, z = p.z;
        p.set(m[0] * x + m[1] * y + m[2] * z + m[3], m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]);
    }

    /** Bends a direction at a height, to unit length. */
    void turn(float height, Vector3f n) {
        at(way, height);
        float x = n.x, y = n.y, z = n.z;
        n.set(m[0] * x + m[1] * y + m[2] * z, m[4] * x + m[5] * y + m[6] * z, m[8] * x + m[9] * y + m[10] * z).normalize();
    }

    /** The place of a posed point on the straight body. */
    void straighten(Vector3f p) { straighten(p, height[height.length - 1] * .5f); }

    /** The same for a point that lies about this high on the straight body. */
    void straighten(Vector3f p, float about) {
        float x = p.x, y = p.y, z = p.z, u, v = about, w;
        for (int round = 0; ; round++) {
            at(back, v);
            u = m[0] * x + m[1] * y + m[2] * z + m[3];
            float next = m[4] * x + m[5] * y + m[6] * z + m[7];
            w = m[8] * x + m[9] * y + m[10] * z + m[11];
            boolean still = Math.abs(next - v) < .05f || even[level];
            v = next;
            if (still || round == 3) break;
        }
        p.set(u, v, w);
        if (even[level]) return;
        // blended inverses are not quite the inverse of the blend: take off what is left
        bend(p);
        float dx = x - p.x, dy = y - p.y, dz = z - p.z;
        at(back, v);
        p.set(u + m[0] * dx + m[1] * dy + m[2] * dz, v + m[4] * dx + m[5] * dy + m[6] * dz, w + m[8] * dx + m[9] * dy + m[10] * dz);
    }
}

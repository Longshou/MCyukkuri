package io.github.longshou.mcyukkuri.headwear;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Pure ray-vs-shell geometry over the exported prop triangles (e.g. {@code accessory_marisa_tsumuri.json}).
 * Inverts the posed shell bone matrix once per query and traverses a rest-space BVH so the server tests
 * player, mob, peer, projectile and shove lines against the exact worn shell silhouette without Minecraft imports.
 */
public final class ShellHitGeometry {
    public enum Target { SHELL, BODY, MISS }

    /** Hit in posed model space (units = model pixels, matching {@code WoundSurface.ray}). */
    public record Hit(float distance, float x, float y, float z, float nx, float ny, float nz) {}

    private record Node(float[] box, Node left, Node right, int[] triangles) {}

    private static final float EPS = 1e-7f;
    private static final float BARY_SLACK = 1e-4f;
    private static final Map<String, ShellHitGeometry> CACHE = new ConcurrentHashMap<>();

    private final float[] verts; // 3 floats per vertex, 9 floats per triangle
    private final Node root;

    private ShellHitGeometry(float[] verts) {
        this.verts = verts;
        int triCount = verts.length / 9;
        Integer[] indices = new Integer[triCount];
        for (int i = 0; i < triCount; i++) indices[i] = i;
        this.root = buildTree(indices, 0, triCount);
    }

    /** Build from the exported prop vertex array (8 floats per vertex: x, y, z, u, v, nx, ny, nz). */
    public static ShellHitGeometry fromPropVertices(float[] vertices8) {
        if (vertices8.length % 24 != 0) throw new IllegalArgumentException("Expected triangles of 24 floats");
        int vertCount = vertices8.length / 8;
        float[] xyz = new float[vertCount * 3];
        for (int i = 0; i < vertCount; i++) {
            xyz[i * 3] = vertices8[i * 8];
            xyz[i * 3 + 1] = vertices8[i * 8 + 1];
            xyz[i * 3 + 2] = vertices8[i * 8 + 2];
        }
        return new ShellHitGeometry(xyz);
    }

    /** Cached loader for an exported prop resource under {@code /assets/mcyukkuri/yukkuri_props/<name>.json}. */
    public static ShellHitGeometry prop(String propName) {
        return CACHE.computeIfAbsent(propName, name -> {
            String path = "/assets/mcyukkuri/yukkuri_props/" + name + ".json";
            try (var stream = ShellHitGeometry.class.getResourceAsStream(path)) {
                if (stream == null) throw new IllegalStateException("Missing shell prop geometry: " + path);
                try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    var raw = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("vertices");
                    float[] data = new float[raw.size()];
                    for (int i = 0; i < data.length; i++) data[i] = raw.get(i).getAsFloat();
                    return fromPropVertices(data);
                }
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        });
    }

    /** Decide which part a ray meets first; ties go to the outer shell. */
    public static Target pick(float shellDistance, float bodyDistance) {
        boolean hasShell = Float.isFinite(shellDistance) && shellDistance >= 0f;
        boolean hasBody = Float.isFinite(bodyDistance) && bodyDistance >= 0f;
        if (hasShell && (!hasBody || shellDistance <= bodyDistance)) return Target.SHELL;
        if (hasBody) return Target.BODY;
        return Target.MISS;
    }

    /**
     * Intersect a ray in posed model space against this shell posed by {@code shellWorld}.
     * {@code direction} must be unit-length in posed model space so the returned distance compares directly with {@code WoundSurface.ray}.
     */
    public Hit ray(Vector3f origin, Vector3f direction, Matrix4f shellWorld) {
        if (origin == null || direction == null || root == null) return null;
        Matrix4f inv = shellWorld == null ? null : new Matrix4f(shellWorld).invert();
        Vector3f o = inv == null ? new Vector3f(origin) : inv.transformPosition(new Vector3f(origin));
        Vector3f d = inv == null ? new Vector3f(direction) : inv.transformDirection(new Vector3f(direction));
        float dLen = d.length();
        if (!Float.isFinite(dLen) || dLen < 1e-8f) return null;
        d.div(dLen);
        float[] best = { Float.POSITIVE_INFINITY, 0f, 0f, 0f }; // t, nx, ny, nz in local space
        if (!intersectNode(root, o, d, best)) return null;
        float tModel = best[0] / dLen;
        Vector3f hit = new Vector3f(origin).fma(tModel, direction);
        Vector3f n = new Vector3f(best[1], best[2], best[3]);
        if (shellWorld != null) shellWorld.transformDirection(n);
        if (n.lengthSquared() > 1e-12f) n.normalize();
        else n.set(direction).negate();
        if (n.dot(direction) > 0f) n.negate(); // point back toward the attacker
        return new Hit(tModel, hit.x, hit.y, hit.z, n.x, n.y, n.z);
    }

    private Node buildTree(Integer[] triangles, int from, int to) {
        float[] box = { Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE };
        for (int n = from; n < to; n++) {
            int base = triangles[n] * 9;
            for (int v = 0; v < 3; v++) {
                for (int k = 0; k < 3; k++) {
                    float c = verts[base + v * 3 + k];
                    box[k] = Math.min(box[k], c);
                    box[k + 3] = Math.max(box[k + 3], c);
                }
            }
        }
        if (to - from <= 12) {
            int[] leaf = new int[to - from];
            for (int i = 0; i < leaf.length; i++) leaf[i] = triangles[from + i];
            return new Node(box, null, null, leaf);
        }
        int axis = 0;
        for (int k = 1; k < 3; k++) if (box[k + 3] - box[k] > box[axis + 3] - box[axis]) axis = k;
        final int a = axis;
        Arrays.sort(triangles, from, to, Comparator.comparingDouble(i -> {
            int b = i * 9 + a;
            return verts[b] + verts[b + 3] + verts[b + 6];
        }));
        int mid = (from + to) / 2;
        return new Node(box, buildTree(triangles, from, mid), buildTree(triangles, mid, to), null);
    }

    private boolean intersectNode(Node node, Vector3f o, Vector3f d, float[] best) {
        float low = 0f, high = best[0];
        for (int k = 0; k < 3; k++) {
            float dir = d.get(k), orig = o.get(k);
            if (Math.abs(dir) < 1e-8f) {
                if (orig < node.box[k] - BARY_SLACK || orig > node.box[k + 3] + BARY_SLACK) return false;
            } else {
                float a = (node.box[k] - orig) / dir, b = (node.box[k + 3] - orig) / dir;
                low = Math.max(low, Math.min(a, b));
                high = Math.min(high, Math.max(a, b));
                if (low > high + BARY_SLACK) return false;
            }
        }
        if (node.triangles == null) {
            boolean hitLeft = intersectNode(node.left, o, d, best);
            boolean hitRight = intersectNode(node.right, o, d, best);
            return hitLeft || hitRight;
        }
        boolean found = false;
        for (int tri : node.triangles) {
            int b = tri * 9;
            float ax = verts[b], ay = verts[b + 1], az = verts[b + 2];
            float ex = verts[b + 3] - ax, ey = verts[b + 4] - ay, ez = verts[b + 5] - az;
            float fx = verts[b + 6] - ax, fy = verts[b + 7] - ay, fz = verts[b + 8] - az;
            float hx = d.y * fz - d.z * fy, hy = d.z * fx - d.x * fz, hz = d.x * fy - d.y * fx;
            float det = ex * hx + ey * hy + ez * hz;
            if (Math.abs(det) < EPS) continue;
            float inv = 1f / det;
            float sx = o.x - ax, sy = o.y - ay, sz = o.z - az;
            float u = (sx * hx + sy * hy + sz * hz) * inv;
            if (u < -BARY_SLACK || u > 1f + BARY_SLACK) continue;
            float qx = sy * ez - sz * ey, qy = sz * ex - sx * ez, qz = sx * ey - sy * ex;
            float v = (d.x * qx + d.y * qy + d.z * qz) * inv;
            if (v < -BARY_SLACK || u + v > 1f + BARY_SLACK) continue;
            float t = (fx * qx + fy * qy + fz * qz) * inv;
            if (t >= 0f && t < best[0]) {
                best[0] = t;
                best[1] = ey * fz - ez * fy;
                best[2] = ez * fx - ex * fz;
                best[3] = ex * fy - ey * fx;
                found = true;
            }
        }
        return found;
    }
}

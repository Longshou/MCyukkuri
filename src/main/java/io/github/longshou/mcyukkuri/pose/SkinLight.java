package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import org.joml.Vector3f;

/**
 * Smooth the flat skin triangles across slice seams: a vertex takes the posed face normals of every triangle at its position
 * whose rest normal lies within {@link #ROUND} degrees of its own triangle's, so rounded seams (up to 44 degrees on the
 * shared body model) blend while real corners (50 degrees and more) stay sharp. Adjacency is built once; per frame only sums.
 * A bowed body keeps the light it has upright, turned with the bow, so the bend shows no facets of its own.
 */
public final class SkinLight {
    /** Above the 44 degree rounded seams and below the 50 degree corners of the shared body model. */
    private static final float ROUND = 47;
    /** A tall body's long rounded edges open from 45 degrees at the crown to 57 at the foot: one light all the way down. */
    private static final float TALL = 60;
    private final float[] rest;
    private final int[] firsts;
    private final float[] faces;
    private final int[] neighbourStart;
    private final int[] neighbours;
    private final int[] vertices;
    private final Vector3f[] normals;
    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f();

    /** Whether this part is lit as skin: the body, on a tall one the plate of its rear mark, which bends along with it, and a worn shell, as round as the body. */
    public static boolean lights(String part, boolean tall) {
        return LeashRing.bodySurface(part) || tall && part.endsWith("_rear_mark") || part.startsWith("shell_");
    }
    /** @param parts first vertex and vertex count of every skin part of a model with {@code rest} vertices (eight floats each) */
    public SkinLight(float[] rest, List<int[]> parts, boolean tall) {
        float smooth = (float) Math.cos(Math.toRadians(tall ? TALL : ROUND));
        this.rest = rest;
        int total = rest.length / 8, count = 0;
        for (var part : parts) count += part[1] / 3;
        firsts = new int[count];
        faces = new float[count * 3];
        int t = 0;
        for (var part : parts) for (int first = part[0]; first < part[0] + part[1]; first += 3) firsts[t++] = first;
        faces((index, point) -> point.set(rest[index * 8], rest[index * 8 + 1], rest[index * 8 + 2]));
        for (t = 0; t < count; t++) {
            float length = (float) Math.sqrt(dot(t, t));
            for (int k = 0; k < 3; k++) faces[t * 3 + k] = length > 1e-9f ? faces[t * 3 + k] / length : 0;
        }
        var byPosition = new HashMap<String, List<Integer>>();
        int[] owner = new int[total];
        Arrays.fill(owner, -1);
        for (t = 0; t < count; t++) for (int v = firsts[t]; v < firsts[t] + 3; v++) {
            byPosition.computeIfAbsent(place(v), k -> new ArrayList<>()).add(t);
            owner[v] = t;
        }
        neighbourStart = new int[total + 1];
        normals = new Vector3f[total];
        var list = new ArrayList<Integer>();
        var used = new ArrayList<Integer>();
        for (int v = 0; v < total; v++) {
            neighbourStart[v] = list.size();
            int own = owner[v];
            if (own < 0) continue;
            for (int other : byPosition.get(place(v))) if (other == own || dot(own, other) >= smooth) list.add(other);
            used.add(v);
            normals[v] = new Vector3f();
        }
        neighbourStart[total] = list.size();
        neighbours = list.stream().mapToInt(Integer::intValue).toArray();
        vertices = used.stream().mapToInt(Integer::intValue).toArray();
    }
    private String place(int v) {
        return Math.round(rest[v * 8] * 100000) + "," + Math.round(rest[v * 8 + 1] * 100000) + "," + Math.round(rest[v * 8 + 2] * 100000);
    }
    private float dot(int one, int other) {
        return faces[one * 3] * faces[other * 3] + faces[one * 3 + 1] * faces[other * 3 + 1] + faces[one * 3 + 2] * faces[other * 3 + 2];
    }
    private void faces(Skin.Deform skin) {
        for (int t = 0; t < firsts.length; t++) {
            skin.deform(firsts[t], a);
            skin.deform(firsts[t] + 1, b);
            skin.deform(firsts[t] + 2, c);
            b.sub(a).cross(c.sub(a));
            faces[t * 3] = b.x;
            faces[t * 3 + 1] = b.y;
            faces[t * 3 + 2] = b.z;
        }
    }
    /** Light the skin as {@code skin} places its vertices: the drawn ones, or, for a body in this {@code bow}, the {@link TrunkBow#upright} ones. */
    public void update(Skin.Deform skin, TrunkBow bow) {
        faces(skin);
        for (int v : vertices) {
            var sum = normals[v].zero();
            for (int i = neighbourStart[v]; i < neighbourStart[v + 1]; i++) {
                int face = neighbours[i] * 3;
                sum.add(faces[face], faces[face + 1], faces[face + 2]);
            }
            if (sum.lengthSquared() > 1e-16f) sum.normalize(); else sum.set(0, 0, -1);
            if (bow != null) bow.light(sum, rest[v * 8 + 1]);
        }
    }
    public boolean has(int vertex) { return normals[vertex] != null; }
    /** The normal of this vertex as last lit. */
    public Vector3f normal(int vertex) { return normals[vertex]; }
}

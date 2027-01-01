package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The hard things she wears or lives in ({@code yukkuri_presentation/materials.json}). A hard piece keeps its shape and size under every
 * deformation: it only moves and turns as a whole with the point it is fastened to, and cloth declared to hang from it goes with it. The soft
 * body squeezes and bulges inside it: whatever would pass through it is held on the side it rests on.
 */
public final class RigidParts {
    /** Moves a rest point the way the fastening of this vertex's bone is drawn now. */
    @FunctionalInterface public interface Carry { void carry(int vertex, Vector3f point); }

    /** Part name prefixes of one form: hard parts, and the cloth that hangs from them. Parts listed nowhere are soft. */
    public record Spec(List<String> hard, List<String> hung) {
        private static final JsonObject MATERIALS = materials();
        private static JsonObject materials() {
            try (var reader = new InputStreamReader(RigidParts.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/materials.json"),
                    StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            } catch (IOException error) { throw new UncheckedIOException(error); }
        }
        public static Spec of(String model) {
            var form = MATERIALS.getAsJsonObject(model);
            return form == null ? null : new Spec(strings(form, "hard"), strings(form, "hung"));
        }
        private static List<String> strings(JsonObject form, String key) {
            var list = new ArrayList<String>();
            if (form.has(key)) for (var each : form.getAsJsonArray(key)) list.add(each.getAsString());
            return list;
        }
        public boolean hard(String part) { return hard.stream().anyMatch(part::startsWith); }
        public boolean hung(String part) { return !hard(part) && hung.stream().anyMatch(part::startsWith); }
    }

    private static final int AZIMUTHS = 64, ELEVATIONS = 32;
    private static final Vector3f[] DIRECTIONS = directions();
    private static Vector3f[] directions() {
        var out = new Vector3f[AZIMUTHS * ELEVATIONS];
        for (int e = 0; e < ELEVATIONS; e++) for (int a = 0; a < AZIMUTHS; a++) {
            double azimuth = ((a + .5) / AZIMUTHS - .5) * 2 * Math.PI, elevation = ((e + .5) / ELEVATIONS - .5) * Math.PI;
            out[e * AZIMUTHS + a] = new Vector3f((float) (Math.cos(elevation) * Math.cos(azimuth)), (float) Math.sin(elevation),
                    (float) (Math.cos(elevation) * Math.sin(azimuth)));
        }
        return out;
    }
    /** Model units the soft body keeps off a hard face. */
    private static final float MARGIN = .15f;
    /** A piece that stands in this share of all directions from her middle houses her; a smaller one is only worn. */
    private static final float HOUSES = .125f;

    private static final class Piece {
        final int vertex;
        final Vector3f anchor = new Vector3f(), min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE), at = new Vector3f();
        final Matrix3f turn = new Matrix3f(), back = new Matrix3f();
        final List<int[]> ranges = new ArrayList<>();
        /** How far from her middle this piece is first met in each direction, or 0; null when it does not house her. */
        float[] reach;
        Piece(int vertex) { this.vertex = vertex; }
    }

    private final Piece[] pieces;
    private final int[] owner;
    private final boolean[] cloth;
    private final Vector3f middle;
    private final float[] rest;
    private final boolean houses;

    private RigidParts(Piece[] pieces, int[] owner, boolean[] cloth, Vector3f middle, float[] rest) {
        this.pieces = pieces; this.owner = owner; this.cloth = cloth; this.middle = middle; this.rest = rest;
        houses = Arrays.stream(pieces).anyMatch(piece -> piece.reach != null);
    }

    /**
     * The hard pieces of one model, or null when it has none. Parts are given as parallel name, start and count arrays; hard parts on one bone
     * are one piece. {@code rest} holds eight floats a vertex, three vertices a triangle.
     */
    public static RigidParts of(String model, String[] names, int[] starts, int[] counts, Skin.Binding[] bindings, float[] rest, Rig.Bone[] bones) {
        var spec = Spec.of(model);
        if (spec == null) return null;
        var found = new LinkedHashMap<Integer, Piece>();
        for (int p = 0; p < names.length; p++) {
            if (!spec.hard(names[p])) continue;
            int start = starts[p];
            var piece = found.computeIfAbsent(bindings[start].first(), bone -> new Piece(start));
            piece.ranges.add(new int[]{start, counts[p]});
            for (int v = start; v < start + counts[p]; v++) {
                var point = new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]);
                piece.min.min(point); piece.max.max(point);
            }
        }
        if (found.isEmpty()) return null;
        var low = new Vector3f(Float.MAX_VALUE);
        var high = new Vector3f(-Float.MAX_VALUE);
        for (int p = 0; p < names.length; p++) {
            if (!LeashRing.bodySurface(names[p])) continue;
            for (int v = starts[p]; v < starts[p] + counts[p]; v++) {
                var point = new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]);
                low.min(point); high.max(point);
            }
        }
        var middle = low.add(high).mul(.5f);
        int[] owner = new int[bindings.length];
        boolean[] cloth = new boolean[bindings.length];
        Arrays.fill(owner, -1);
        int index = 0;
        var pieces = new Piece[found.size()];
        for (var entry : found.entrySet()) {
            var piece = entry.getValue();
            for (var range : piece.ranges) Arrays.fill(owner, range[0], range[0] + range[1], index);
            for (int p = 0; p < names.length; p++) {
                if (!spec.hung(names[p]) || bindings[starts[p]].first() != entry.getKey()) continue;
                Arrays.fill(owner, starts[p], starts[p] + counts[p], index);
                Arrays.fill(cloth, starts[p], starts[p] + counts[p], true);
                piece.ranges.add(new int[]{starts[p], counts[p]});
            }
            var bone = bones[entry.getKey()];
            piece.anchor.set(bone.x, bone.y, bone.z).max(piece.min).min(piece.max);
            piece.at.set(piece.anchor);
            piece.reach = reach(rest, piece.ranges, middle);
            pieces[index++] = piece;
        }
        return new RigidParts(pieces, owner, cloth, middle, rest);
    }

    /** Where, at rest, the first of its pieces is fastened. */
    public Vector3f fastened() { return new Vector3f(pieces[0].anchor); }

    /** Whether a piece stands round enough of her that the soft body has to give way to it. */
    public boolean houses() { return houses; }

    /**
     * Where every piece stands this frame. {@code stretch} is what the whole picture is scaled by on top of the model's own space, or null:
     * hard pieces are drawn so that it does not reach their shape.
     */
    public void pose(Carry carry, Matrix3f stretch) {
        var probe = new Vector3f();
        var other = new Vector3f();
        var rows = new Matrix3f();
        for (var piece : pieces) {
            piece.at.set(piece.anchor);
            carry.carry(piece.vertex, piece.at);
            for (int axis = 0; axis < 3; axis++) {
                probe.set(piece.anchor).setComponent(axis, piece.anchor.get(axis) + .25f);
                other.set(piece.anchor).setComponent(axis, piece.anchor.get(axis) - .25f);
                carry.carry(piece.vertex, probe);
                carry.carry(piece.vertex, other);
                rows.setColumn(axis, probe.sub(other).mul(2));
            }
            piece.turn.set(rotation(rows));
            if (stretch != null) piece.turn.set(new Matrix3f(stretch).invert().mul(rotation(stretch)).mul(rotation(rows)));
            ground(piece, stretch);
            piece.turn.invert(piece.back);
        }
    }

    /** A hard piece that rests above the ground is never drawn through it: it stands on the floor instead. */
    private void ground(Piece piece, Matrix3f stretch) {
        if (piece.min.y < 0) return;
        float low = Float.MAX_VALUE;
        var corner = new Vector3f();
        for (int i = 0; i < 8; i++) {
            corner.set((i & 1) == 0 ? piece.min.x : piece.max.x, (i & 2) == 0 ? piece.min.y : piece.max.y, (i & 4) == 0 ? piece.min.z : piece.max.z);
            piece.turn.transform(corner.sub(piece.anchor)).add(piece.at);
            if (stretch != null) stretch.transform(corner);
            low = Math.min(low, corner.y);
        }
        if (low < 0) piece.at.y -= low / (stretch == null ? 1 : stretch.m11);
    }

    /** Whether this vertex is part of a hard piece or of the cloth hanging from one, and so is placed, not skinned. */
    public boolean holds(int vertex) { return owner[vertex] >= 0; }

    /** The move from rest to where this held vertex's piece now stands, for a mesh authored on the rest model. */
    public Matrix4f frame(int vertex) {
        var piece = pieces[owner[vertex]];
        return new Matrix4f().translation(piece.at).mul(new Matrix4f(piece.turn)).translate(-piece.anchor.x, -piece.anchor.y, -piece.anchor.z);
    }

    /** A rest point of this held vertex's piece, where the piece now stands. Hanging cloth gathers on the floor instead of passing it. */
    public void place(int vertex, Vector3f point) {
        var piece = pieces[owner[vertex]];
        piece.turn.transform(point.sub(piece.anchor)).add(piece.at);
        if (cloth[vertex]) point.y = Math.max(point.y, 0);
    }
    /** {@link #place} for the vertex's own rest point. */
    public void placed(int vertex, Vector3f target) {
        place(vertex, target.set(rest[vertex * 8], rest[vertex * 8 + 1], rest[vertex * 8 + 2]));
    }

    /**
     * Hold a soft point inside (or outside) what houses her. {@code from} says where it belongs: its rest point, or, when {@code drawn}, its
     * drawn place before any squeeze, for a strand that swings. A point that has not moved from there is left alone.
     */
    public void keep(Vector3f from, boolean drawn, Vector3f point) {
        for (var piece : pieces) {
            if (piece.reach == null) continue;
            var q = piece.back.transform(point.sub(piece.at, new Vector3f())).add(piece.anchor).sub(middle);
            var q0 = drawn ? piece.back.transform(from.sub(piece.at, new Vector3f())).add(piece.anchor).sub(middle) : from.sub(middle, new Vector3f());
            float r = q.length(), r0 = q0.length();
            if (r < 1e-4f) continue;
            var now = look(piece.reach, q);
            if (now[1] <= 0) continue;
            var then = look(piece.reach, q0);
            float h = now[0], h0 = then[1] >= .5f ? then[0] : h, held = r;
            if (r0 <= h0) {
                float limit = h - MARGIN + Math.max(0, r0 - (h0 - MARGIN));
                if (r > limit) held = r + (limit - r) * now[1];
            } else {
                float floor = h + MARGIN - Math.max(0, h0 + MARGIN - r0);
                if (r < floor) held = r + (floor - r) * now[1];
            }
            if (held != r) piece.turn.transform(q.mul(held / r).add(middle).sub(piece.anchor), point).add(piece.at);
        }
    }

    /** The distance along this direction, read between the neighbouring directions that meet the piece, and the share of them that do. */
    private static float[] look(float[] reach, Vector3f direction) {
        float a = (float) ((Math.atan2(direction.z, direction.x) / (2 * Math.PI) + .5) * AZIMUTHS) - .5f;
        float e = (float) ((Math.asin(Math.clamp(direction.y / Math.max(1e-6f, direction.length()), -1, 1)) / Math.PI + .5) * ELEVATIONS) - .5f;
        int a0 = (int) Math.floor(a), e0 = (int) Math.floor(e);
        float sum = 0, cover = 0;
        for (int i = 0; i < 4; i++) {
            float weight = ((i & 1) == 0 ? 1 - (a - a0) : a - a0) * ((i & 2) == 0 ? 1 - (e - e0) : e - e0);
            float value = reach[Math.clamp(e0 + (i >> 1), 0, ELEVATIONS - 1) * AZIMUTHS + Math.floorMod(a0 + (i & 1), AZIMUTHS)];
            if (value > 0) { sum += weight * value; cover += weight; }
        }
        return new float[]{cover > 0 ? sum / cover : 0, cover};
    }

    private static float[] reach(float[] rest, List<int[]> ranges, Vector3f middle) {
        var directions = DIRECTIONS;
        float[] reach = new float[directions.length];
        var corner = new Vector3f[]{new Vector3f(), new Vector3f(), new Vector3f()};
        var axis = new Vector3f();
        var one = new Vector3f();
        var two = new Vector3f();
        var tmp = new Vector3f();
        var p = new Vector3f();
        var s = new Vector3f();
        var q = new Vector3f();
        for (var range : ranges) for (int first = range[0]; first + 2 < range[0] + range[1]; first += 3) {
            axis.zero();
            for (int k = 0; k < 3; k++) {
                int v = (first + k) * 8;
                corner[k].set(rest[v], rest[v + 1], rest[v + 2]).sub(middle);
                axis.add(corner[k].normalize(tmp));
            }
            axis.normalize();
            float spread = 1;
            for (var each : corner) spread = Math.min(spread, axis.dot(each) / each.length());
            double angle = Math.acos(Math.clamp(spread, -1, 1)), elevation = Math.asin(Math.clamp(axis.y, -1, 1));
            int low = Math.max(0, (int) (((elevation - angle) / Math.PI + .5) * ELEVATIONS) - 1);
            int high = Math.min(ELEVATIONS - 1, (int) (((elevation + angle) / Math.PI + .5) * ELEVATIONS) + 1);
            corner[1].sub(corner[0], one);
            corner[2].sub(corner[0], two);
            s.set(corner[0]).negate();
            s.cross(one, q);
            float tNum = two.dot(q);
            for (int e = low; e <= high; e++) for (int a = 0; a < AZIMUTHS; a++) {
                int cell = e * AZIMUTHS + a;
                var ray = directions[cell];
                if (ray.dot(axis) < spread) continue;
                float t = hit(ray, one, two, s, q, tNum, p);
                if (t > 0 && (reach[cell] == 0 || t < reach[cell])) reach[cell] = t;
            }
        }
        int met = 0;
        for (float each : reach) if (each > 0) met++;
        return met >= HOUSES * reach.length ? reach : null;
    }

    /** How far along a ray from the origin meets the triangle, or -1. */
    private static float hit(Vector3f ray, Vector3f one, Vector3f two, Vector3f s, Vector3f q, float tNum, Vector3f p) {
        ray.cross(two, p);
        float det = one.dot(p);
        if (Math.abs(det) < 1e-9f) return -1;
        float u = s.dot(p) / det;
        if (u < -1e-4f || u > 1.0001f) return -1;
        float v = ray.dot(q) / det;
        if (v < -1e-4f || u + v > 1.0001f) return -1;
        return tNum / det;
    }

    /** The rotation nearest to a linear map; none for one that flattens or mirrors. */
    private static Matrix3f rotation(Matrix3f map) {
        var turn = new Matrix3f(map);
        var other = new Matrix3f();
        for (int i = 0; i < 12; i++) {
            if (turn.determinant() < 1e-6f) return new Matrix3f();
            turn.invert(other).transpose();
            turn.add(other).scale(.5f);
        }
        return turn;
    }
}

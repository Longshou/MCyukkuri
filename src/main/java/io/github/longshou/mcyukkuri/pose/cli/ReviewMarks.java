package io.github.longshou.mcyukkuri.pose.cli;

import static io.github.longshou.mcyukkuri.body.WoundInk.A;
import static io.github.longshou.mcyukkuri.body.WoundInk.B;
import static io.github.longshou.mcyukkuri.body.WoundInk.C;

import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.SkinInk;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.body.SurfaceMark;
import io.github.longshou.mcyukkuri.body.SurfaceMark.NormalKey;
import io.github.longshou.mcyukkuri.body.WoundInk;
import io.github.longshou.mcyukkuri.body.WoundInk.Bary;
import io.github.longshou.mcyukkuri.body.WoundInk.Piece;
import io.github.longshou.mcyukkuri.body.WoundKind;
import io.github.longshou.mcyukkuri.body.WoundProfiles;
import io.github.longshou.mcyukkuri.body.WoundShape;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Poses the selected runtime overlays alongside the live review actor. */
final class ReviewMarks {
    static final class Wet {
        private final WoundSurface mesh;
        private final List<SurfaceMark> marks = new ArrayList<>();
        private final Vector3f[] rest, posed, normals;
        private final int[] vertices, triangles, slots;
        private final Vector3f temp = new Vector3f(), point = new Vector3f(), normal = new Vector3f(), edge = new Vector3f();

        Wet(String id) {
            mesh = WoundSurface.get(id);
            SurfaceMark.soleTexture(mesh, SurfaceMark.LEAK_WET_MATERIAL, marks);
            var groups = new HashMap<NormalKey, Integer>();
            for (var mark : marks) {
                int first = mark.a().triangle();
                var face = mesh.normal(first);
                for (int j = 0; j < 3; j++)
                    groups.computeIfAbsent(NormalKey.of(mesh.rest(first + j), face), ignored -> groups.size());
            }
            normals = new Vector3f[groups.size()];
            Arrays.setAll(normals, ignored -> new Vector3f());
            slots = new int[mesh.weights.length];
            rest = new Vector3f[slots.length];
            posed = new Vector3f[slots.length];
            var usedTriangles = new BitSet(slots.length / 3);
            var usedVertices = new BitSet(slots.length);
            var faceCard = new Vector3f(0, 0, -1);
            for (int first = 0; first < slots.length; first += 3) {
                var face = first < mesh.skinCount ? mesh.normal(first) : faceCard;
                for (int j = 0; j < 3; j++) {
                    int vertex = first + j;
                    slots[vertex] = groups.getOrDefault(NormalKey.of(mesh.rest(vertex), face), -1);
                    if (slots[vertex] >= 0) usedTriangles.set(first / 3);
                }
                if (usedTriangles.get(first / 3)) usedVertices.set(first, first + 3);
            }
            vertices = usedVertices.stream().toArray();
            triangles = usedTriangles.stream().map(index -> index * 3).toArray();
            for (int vertex : vertices) {
                rest[vertex] = mesh.rest(vertex);
                posed[vertex] = new Vector3f();
            }
        }

        float[] draw(Matrix4f[] world, float scale) {
            for (int vertex : vertices) Skin.weighted(mesh.weights[vertex], rest[vertex], world, posed[vertex], temp);
            SurfaceMark.smoothNormals(posed, triangles, slots, normals, normal, edge);
            var result = new float[marks.size() * 24];
            int at = 0;
            for (var mark : marks) {
                at = vertex(result, at, mark.a(), mark, 0, scale);
                at = vertex(result, at, mark.b(), mark, 2, scale);
                at = vertex(result, at, mark.c(), mark, 4, scale);
            }
            return result;
        }

        private int vertex(float[] result, int at, WoundSurface.Hit hit, SurfaceMark mark, int uv, float scale) {
            SurfaceMark.pointNormal(normals, slots, hit, normal);
            SurfaceMark.point(posed, hit, mark.offset(), normal, point);
            return RenderPose.emitVert(result, at, point.mul(scale), mark.uv()[uv], mark.uv()[uv + 1], normal);
        }
    }

    private record Fragment(int first, Bary[] corners, WoundInk.Plane plane) {}

    static final class Scratch {
        final JsonObject spec;
        private final List<WoundInk.Plane> wounds = new ArrayList<>();
        private final WoundSurface mesh;
        private final JsonObject model;
        private final List<String> hair;
        final String texture;
        private final List<Fragment> fragments = new ArrayList<>();
        private String lastExpression;
        private final Vector3f[] posed = {new Vector3f(), new Vector3f(), new Vector3f()};
        private final float[] uv = new float[6];
        private final Vector3f normal = new Vector3f(), edge = new Vector3f(), temp = new Vector3f();

        Scratch(String id, JsonObject spec) {
            this.spec = spec;
            mesh = WoundSurface.get(id);
            int grade = spec.get("grade").getAsInt();
            if (grade < 1 || grade > 3) throw new IllegalArgumentException("Expected scratch grade 1–3");
            var shape = WoundShape.ABRASION;
            var profiles = GeometryJson.read("yukkuri_presentation/hair_wounds.json").data();
            model = profiles.getAsJsonObject("models").getAsJsonObject(id);
            hair = model.getAsJsonArray("hair_parts").asList().stream().map(value -> value.getAsString()).toList();
            var profile = profiles.getAsJsonObject("profiles").getAsJsonObject(shape.id()).getAsJsonObject(Integer.toString(grade));
            var radius = profile.getAsJsonArray("radius");
            var fit = WoundProfiles.fit(id);
            for (var raw : spec.getAsJsonArray("sites")) {
                var site = raw.getAsJsonArray();
                float az = site.get(0).getAsFloat();
                var direction = new Vector3f((float)Math.sin(az), 0, -(float)Math.cos(az));
                // Launch outside the selected skin, in the authored injury frame.
                var origin = new Vector3f(fit.center()).add(0, site.get(1).getAsFloat() * fit.scale().y, 0).fma(32, direction);
                var hit = mesh.ray(origin, direction.negate(), null, List.of());
                var wound = new BodyWound(new UUID(0, wounds.size()), WoundKind.SCRATCH, hit.triangle(), hit.u(), hit.v(), grade, 1, 0, 0);
                wounds.add(new WoundInk.Plane(mesh, wound, fit.scale(), fit.offset(), radius.get(0).getAsFloat(), radius.get(1).getAsFloat(), null));
            }
            texture = WoundInk.TEXTURE_DIR + WoundInk.material(shape, grade) + ".png";
        }

        private void prepare(RenderPose actor, String expression) {
            lastExpression = expression;
            fragments.clear();
            String body = model.get("body_part").getAsString();
            for (var raw : actor.data.getAsJsonArray("parts")) {
                var part = raw.getAsJsonObject();
                String name = part.get("name").getAsString();
                if (!(name.equals(body) || hair.contains(name) || name.startsWith("face_") || mesh.replaced.contains(name))) continue;
                int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
                for (int first = start; first < end; first += 3) {
                    if (name.startsWith("face_") && actor.source[first * 8 + 7] >= -.15f) continue;
                    var a = A.point(actor.source, first);
                    var b = B.point(actor.source, first);
                    var c = C.point(actor.source, first);
                    for (var plane : wounds) {
                        if (!plane.bounds(a, b, c, 1.25f, false) || !plane.facing(a, b, c)) continue;
                        var polygon = List.of(new Piece(plane.x(a), plane.y(a), A),
                                new Piece(plane.x(b), plane.y(b), B), new Piece(plane.x(c), plane.y(c), C));
                        for (var corners : plane.ink(polygon)) fragments.add(new Fragment(first, corners, plane));
                    }
                }
            }
        }

        float[] draw(RenderPose actor, String expression, float scale) {
            if (!expression.equals(lastExpression)) prepare(actor, expression);
            var result = new float[fragments.size() * 24];
            int at = 0;
            for (var fragment : fragments) {
                for (int j = 0; j < 3; j++) {
                    var bary = fragment.corners[j];
                    var rest = bary.point(actor.source, fragment.first);
                    uv[j * 2] = fragment.plane.u(rest);
                    uv[j * 2 + 1] = fragment.plane.v(rest);
                    Skin.fragment(fragment.first, bary.a(), bary.b(), bary.c(), rest, posed[j], temp,
                            actor.bindings, actor.world, actor.features, actor.featureTransforms);
                }
                normal.set(posed[1]).sub(posed[0]).cross(edge.set(posed[2]).sub(posed[0]));
                if (normal.lengthSquared() < 1e-12) continue;
                normal.normalize();
                WoundInk.lift(posed[0], posed[1], posed[2], normal, true, uv[0], 0);
                for (int j = 0; j < 3; j++) at = RenderPose.emitVert(result, at, posed[j].mul(scale), uv[j * 2], uv[j * 2 + 1], normal);
            }
            return Arrays.copyOf(result, at);
        }
    }

    /** What bends the skin after the bones: the squeeze, then the cheeks held full. */
    record Bend(SqueezeDeform.State state, SqueezeDeform.Frame frame, float cheekFill) {
        boolean active() { return state.active() || cheekFill > .02f; }
        void apply(Vector3f point) {
            if (state.active()) state.warp(frame, point);
            if (cheekFill > .02f) SqueezeDeform.applyCheekPuff(frame, cheekFill, point);
        }
    }

    /** One laid picture of filling: {@code picture} names it under {@link SkinInk#TEXTURE_DIR} and the palette of the body. */
    record Laid(String picture, float[] vertices) {}

    /**
     * The filling on this body as the game lays it ({@link SkinInk}): "tears" lists the severity of the skin split at each place the
     * squeeze of "mode" opens (0: none), "stain" and "pool" say how much is at and in the mouth.
     */
    static List<Laid> filling(RenderPose actor, JsonObject spec, Bend bend, float scale, Matrix4f turn) {
        var mesh = WoundSurface.get(actor.data.get("id").getAsString());
        var decals = new ArrayList<SkinInk.Decal>();
        if (spec.has("tears")) {
            var hard = new SqueezeDeform.State(SqueezeDeform.Mode.valueOf(spec.get("mode").getAsString()), 1, 0, 0);
            var sites = SqueezeMarks.pickTearSites(mesh, hard, bend.frame(), false, SqueezeMarks.MAX_SQUEEZE_TEARS);
            for (int i = 0; i < spec.getAsJsonArray("tears").size(); i++) {
                int severity = spec.getAsJsonArray("tears").get(i).getAsInt();
                if (severity == 0) continue;
                var site = sites.get(i).site();
                decals.add(SkinInk.crack(mesh, new BodyWound(new UUID(0, i), WoundKind.TEAR, site.triangle(), site.u(), site.v(), severity, 1, 0, 0,
                        severity, WoundShape.CUT, BodyWound.minPoints(severity), sites.get(i).crackAngle())));
            }
        }
        float stain = spec.has("stain") ? spec.get("stain").getAsFloat() : 0, pool = spec.has("pool") ? spec.get("pool").getAsFloat() : 0;
        if (stain > 0 || pool > 0) decals.addAll(SkinInk.mouth(mesh, new Vector3f(Rig.floats(spec.getAsJsonArray("mouth")))));
        String body = GeometryJson.read("yukkuri_presentation/hair_wounds.json").data().getAsJsonObject("models").getAsJsonObject(mesh.assetId)
                .get("body_part").getAsString();
        var parts = actor.data.getAsJsonArray("parts");
        JsonObject skin = null;
        for (var raw : parts) if (raw.getAsJsonObject().get("name").getAsString().equals(body)) skin = raw.getAsJsonObject();
        int from = skin.get("start").getAsInt(), many = skin.get("count").getAsInt();
        var result = new ArrayList<Laid>();
        for (var decal : decals) {
            float shown = switch (decal.shows()) { case ALWAYS -> 1; case STAIN -> stain; case POOL -> pool; };
            var out = new ArrayList<Float>();
            for (var raw : parts) {
                var part = raw.getAsJsonObject();
                String name = part.get("name").getAsString();
                boolean card = name.startsWith("face_");
                if (!name.equals(body) && !card) continue;
                int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
                var layer = new Vector3f();
                float up = Skin.faceLayerLift(name);
                if (up > 0) {
                    for (int i = start; i < end; i += 3) if (actor.source[i * 8 + 7] < -.15f) {
                        var p = actor.corners(i, true);
                        layer.add(p[1].sub(p[0], new Vector3f()).cross(p[2].sub(p[0], new Vector3f())));
                    }
                    if (layer.lengthSquared() > 1e-16f) layer.normalize(up);
                }
                for (int i = start; i < end; i += 3) {
                    if (card && actor.source[i * 8 + 7] >= -.15f) continue;
                    var rest = new Vector3f[]{A.point(actor.source, i), B.point(actor.source, i), C.point(actor.source, i)};
                    var plane = decal.plane();
                    if (!plane.bounds(rest[0], rest[1], rest[2], 1, false) || !plane.facing(rest[0], rest[1], rest[2])) continue;
                    if (card && !(SkinInk.onSkin(actor.source, from, many, rest[0]) && SkinInk.onSkin(actor.source, from, many, rest[1])
                            && SkinInk.onSkin(actor.source, from, many, rest[2]))) continue;
                    lay(decal, shown, rest, actor.corners(i, false), bend, layer, scale, turn, out);
                }
            }
            float[] vertices = new float[out.size()];
            for (int i = 0; i < vertices.length; i++) vertices[i] = out.get(i);
            result.add(new Laid(decal.picture(), vertices));
        }
        return result;
    }

    private static void lay(SkinInk.Decal decal, float shown, Vector3f[] rest, Vector3f[] posed, Bend bend, Vector3f layer, float scale, Matrix4f turn, List<Float> out) {
        SqueezeDeform.subdivideByEdge(posed[0], posed[1], posed[2], bend.active() ? SqueezeDeform.skinSubdivEdge(bend.frame()) : 1e9f, SqueezeDeform.SUBDIV_MAX_DEPTH,
                (a0, a1, a2, b0, b1, b2, c0, c1, c2) -> {
                    Bary a = new Bary(a0, a1, a2), b = new Bary(b0, b1, b2), c = new Bary(c0, c1, c2);
                    var flat = new Vector3f[]{mix(rest, a), mix(rest, b), mix(rest, c)};
                    var drawn = new Vector3f[]{mix(posed, a), mix(posed, b), mix(posed, c)};
                    for (var p : drawn) bend.apply(p);
                    var normal = new Vector3f(drawn[1]).sub(drawn[0]).cross(new Vector3f(drawn[2]).sub(drawn[0]));
                    if (normal.lengthSquared() < 1e-12f) return;
                    normal.normalize();
                    var plane = decal.plane();
                    var polygon = List.of(new Piece(plane.x(flat[0]), plane.y(flat[0]), A), new Piece(plane.x(flat[1]), plane.y(flat[1]), B),
                            new Piece(plane.x(flat[2]), plane.y(flat[2]), C));
                    for (int band = 0; band < decal.bands(); band++) if (shown >= decal.from(band))
                        for (var piece : plane.ink(polygon, band, decal.bands())) for (var corner : piece) {
                            var at = mix(flat, corner);
                            var point = mix(drawn, corner).add(layer).fma(.006f + decal.lift(), normal).mul(scale);
                            var lit = new Vector3f(normal);
                            if (turn != null) { turn.transformPosition(point); turn.transformDirection(lit); }
                            for (float value : new float[]{point.x, point.y, point.z, plane.u(at), plane.v(at), lit.x, lit.y, lit.z}) out.add(value);
                        }
                });
    }

    private static Vector3f mix(Vector3f[] p, Bary w) {
        return new Vector3f(p[0]).mul(w.a()).fma(w.b(), p[1]).fma(w.c(), p[2]);
    }

    /** Projects temporary reddened squeeze marks onto posed body skin triangles, matching {@code WoundRenderer}. */
    static final class Squeeze {
        static final String TEXTURE = "textures/props/body_wounds/dent.png";
        private static float side(float[] a, float[] b, float[] p) { return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]); }
        static float[] draw(WoundSurface mesh, SqueezeMarks.Mark m, Matrix4f[] world,
                            SqueezeDeform.State state, SqueezeDeform.Frame frame, float scale, Matrix4f turn) {
            float r = 1.65f * m.radius(), range = r * 1.2f;
            var n = mesh.normal(m.triangle());
            var u = WoundSurface.tangent(n);
            var v = new Vector3f(n).cross(u);
            var anchor = mesh.anchor(m.triangle(), m.u(), m.v());
            var out = new ArrayList<Float>();
            var pa = new Vector3f(); var pb = new Vector3f(); var pc = new Vector3f(); var tmp = new Vector3f(); var fn = new Vector3f();
            float[][] quad = {{-r,-r},{r,-r},{r,r},{-r,r}};
            float[][][] tris = {{quad[0],quad[1],quad[2]},{quad[0],quad[2],quad[3]}};
            for (int i = 0; i < mesh.skinCount; i += 3) {
                if (mesh.normal(i).dot(n) < 0.5f) continue;
                float[][] p = new float[3][2]; boolean near = false;
                for (int j = 0; j < 3; j++) {
                    var d = mesh.rest(i + j).sub(anchor);
                    near |= Math.abs(d.dot(n)) < 1.6f;
                    p[j][0] = d.dot(u); p[j][1] = d.dot(v);
                }
                if (!near) continue;
                float minX = Math.min(p[0][0], Math.min(p[1][0], p[2][0])), maxX = Math.max(p[0][0], Math.max(p[1][0], p[2][0]));
                float minY = Math.min(p[0][1], Math.min(p[1][1], p[2][1])), maxY = Math.max(p[0][1], Math.max(p[1][1], p[2][1]));
                if (minX > range || maxX < -range || minY > range || maxY < -range) continue;
                float det = (p[1][0] - p[0][0]) * (p[2][1] - p[0][1]) - (p[1][1] - p[0][1]) * (p[2][0] - p[0][0]);
                if (Math.abs(det) <= 1e-9f) continue;
                float sign = Math.signum(det);
                poseCorner(mesh, i, world, state, frame, pa, tmp);
                poseCorner(mesh, i + 1, world, state, frame, pb, tmp);
                poseCorner(mesh, i + 2, world, state, frame, pc, tmp);
                fn.set(pb).sub(pa).cross(tmp.set(pc).sub(pa));
                if (fn.lengthSquared() < 1e-12f) continue;
                fn.normalize();
                for (var tri : tris) {
                    List<float[]> poly = new ArrayList<>(List.of(tri[0], tri[1], tri[2]));
                    for (int k = 0; k < 3 && !poly.isEmpty(); k++) {
                        var from = p[k]; var to = p[(k + 1) % 3]; var clipped = new ArrayList<float[]>();
                        var prevPt = poly.getLast(); float prev = side(from, to, prevPt) * sign;
                        for (var cur : poly) {
                            float next = side(from, to, cur) * sign;
                            if ((prev >= 0) != (next >= 0)) {
                                float t = Math.clamp(prev / (prev - next), 0f, 1f);
                                clipped.add(new float[]{prevPt[0] + (cur[0] - prevPt[0]) * t, prevPt[1] + (cur[1] - prevPt[1]) * t});
                            }
                            if (next >= 0) clipped.add(cur);
                            prevPt = cur; prev = next;
                        }
                        poly = clipped;
                    }
                    for (int j = 1; j + 1 < poly.size(); j++) {
                        float[][] c = {poly.getFirst(), poly.get(j), poly.get(j + 1)};
                        for (var q : c) {
                            float x = q[0] - p[0][0], y = q[1] - p[0][1];
                            float bu = Math.clamp((x * (p[2][1] - p[0][1]) - y * (p[2][0] - p[0][0])) / det, 0f, 1f);
                            float bv = Math.clamp(((p[1][0] - p[0][0]) * y - (p[1][1] - p[0][1]) * x) / det, 0f, 1f);
                            float sum = Math.max(1f, bu + bv); bu /= sum; bv /= sum;
                            tmp.set(pa).mul(1f - bu - bv).fma(bu, pb).fma(bv, pc).fma(0.036f, fn).mul(scale);
                            var nrm = new Vector3f(fn);
                            if (turn != null) { turn.transformPosition(tmp); turn.transformDirection(nrm); }
                            out.add(tmp.x); out.add(tmp.y); out.add(tmp.z);
                            out.add(0.5f + q[0] / (2f * r)); out.add(0.5f - q[1] / (2f * r));
                            out.add(nrm.x); out.add(nrm.y); out.add(nrm.z);
                        }
                    }
                }
            }
            float[] arr = new float[out.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
            return arr;
        }
        private static void poseCorner(WoundSurface mesh, int idx, Matrix4f[] world,
                                       SqueezeDeform.State state, SqueezeDeform.Frame frame, Vector3f out, Vector3f tmp) {
            // Keep temporary squeeze marks flush on the coarse skin surface (offset = 0.036); depressing dense decal vertices
            // beneath coarse chords causes the flat body triangle to poke through the center as a ring.
            Skin.weighted(mesh.weights[idx], mesh.rest(idx), world, out, tmp);
            if (state != null && state.active() && frame != null) state.warp(frame, out);
        }
    }

    private ReviewMarks() {}
}

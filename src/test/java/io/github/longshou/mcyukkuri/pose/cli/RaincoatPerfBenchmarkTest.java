package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.management.ThreadMXBean;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.RaincoatShell;
import io.github.longshou.mcyukkuri.pose.Skin;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Deterministic parity checks and a print-only drawing-cost benchmark for {@link RaincoatShell} (no time limit in assertions). */
/** Measures, proves nothing: thirty whole models at once are too much for the build's two gigabytes. Run it with {@code -Dmcy.bench=true}. */
@EnabledIfSystemProperty(named = "mcy.bench", matches = "true")
class RaincoatPerfBenchmarkTest {
    private static final String[] MODELS = {"reimu", "marisa", "alice", "chen", "remilia"};
    private static final int BODIES = 30, FRAMES = 20, ITERS = 200;

    private static JsonObject read(String path) throws IOException {
        try (var in = RaincoatPerfBenchmarkTest.class.getResourceAsStream("/assets/mcyukkuri/" + path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Matrix4f readMat(JsonArray a) {
        return new Matrix4f(
                a.get(0).getAsFloat(), a.get(4).getAsFloat(), a.get(8).getAsFloat(), 0,
                a.get(1).getAsFloat(), a.get(5).getAsFloat(), a.get(9).getAsFloat(), 0,
                a.get(2).getAsFloat(), a.get(6).getAsFloat(), a.get(10).getAsFloat(), 0,
                a.get(3).getAsFloat(), a.get(7).getAsFloat(), a.get(11).getAsFloat(), 1);
    }

    private static float[] rest(JsonObject model) {
        var raw = model.getAsJsonArray("vertices");
        var out = new float[raw.size()];
        for (int i = 0; i < out.length; i++) out[i] = raw.get(i).getAsFloat();
        return out;
    }

    private static Skin.Binding[] bindings(JsonObject model) {
        var raw = model.getAsJsonArray("weights");
        var out = new Skin.Binding[raw.size()];
        for (int i = 0; i < out.length; i++) { var w = raw.get(i).getAsJsonArray(); out[i] = new Skin.Binding(w.get(0).getAsInt(), w.get(1).getAsInt(), w.get(2).getAsFloat()); }
        return out;
    }

    private static Matrix4f[] bones(RenderPose.Drawn drawn) {
        var raw = drawn.data().getAsJsonArray("world");
        var out = new Matrix4f[raw.size()];
        for (int i = 0; i < out.length; i++) out[i] = readMat(raw.get(i).getAsJsonArray());
        return out;
    }

    private static int rootIndex(JsonObject model) {
        var bones = model.getAsJsonArray("bones");
        for (int i = 0; i < bones.size(); i++)
            if (bones.get(i).getAsJsonObject().get("name").getAsString().equals("root")) return i;
        return 0;
    }

    private static List<RaincoatShell.Part> coatParts(JsonObject model, JsonArray headwear) {
        var out = new ArrayList<RaincoatShell.Part>();
        for (var raw : model.getAsJsonArray("parts")) {
            var p = raw.getAsJsonObject();
            String name = p.get("name").getAsString();
            boolean acc = false;
            for (var pre : headwear) if (name.startsWith(pre.getAsString())) { acc = true; break; }
            String ana = p.has("anatomy") ? p.get("anatomy").getAsString() : "";
            out.add(new RaincoatShell.Part(name, p.get("start").getAsInt(), p.get("count").getAsInt(), acc, !ana.isEmpty()));
        }
        return out;
    }

    @Test
    void snapshotQuadsMatchTriangleMeshAndFarCarryMovesWithRoot() throws IOException {
        JsonObject fits = read("yukkuri_presentation/placement_fit.json").getAsJsonObject("models");
        JsonObject motions = read("yukkuri_presentation/motion_corrections.json").getAsJsonObject("models");
        JsonObject living = read("yukkuri_presentation/living.json").getAsJsonObject("variants");
        for (String id : MODELS) {
            var model = read("yukkuri/" + id + ".json");
            var req = new JsonObject();
            req.add("model", model);
            req.add("fit", fits.get(id));
            req.add("revision", motions.get(id));
            var rp = new RenderPose(req);
            var headwear = living.getAsJsonObject(id).getAsJsonArray("accessory_prefixes");
            int root = rootIndex(model);
            var drawReq = new JsonObject();
            drawReq.addProperty("action", "waddle");
            drawReq.addProperty("time", .35f);
            drawReq.addProperty("expression", "neutral");
            drawReq.addProperty("scale", 1);
            var drawn = rp.draw(drawReq, null);
            float[] vs = drawn.vertices();
            var rootMat = readMat(drawn.data().getAsJsonArray("world").get(root).getAsJsonArray());

            var shell = new RaincoatShell(rest(model), 8, coatParts(model, headwear), bindings(model));
            var snap = new RaincoatShell.Snapshot();
            shell.bones(bones(drawn));
            assertTrue(shell.build((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), rootMat, idx -> true, false));
            assertTrue(shell.buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), rootMat, idx -> true, false, snap));

            assertEquals(shell.length(), snap.quadLength / RaincoatShell.QUAD * 2 * RaincoatShell.TRIANGLE, id);
            float[] tris = shell.vertices();
            for (int q = 0, t = 0; q < snap.quadLength; q += RaincoatShell.QUAD, t += 2 * RaincoatShell.TRIANGLE) {
                // the triangles carry the shade of a fold as the length of their normals
                int[] corner = {0, 1, 2, 0, 2, 3};
                for (int k = 0; k < 6; k++) for (int c = 0; c < 8; c++) {
                    int from = q + corner[k] * 8;
                    assertEquals(tris[t + k * 8 + c], snap.quads[from + c] * (c > 4 ? snap.shades[from / 8] : 1), 1e-6f);
                }
            }
            // clear(snap, ...) matches clear(...)
            var a = new Vector3f();
            var b = new Vector3f();
            for (int v : shell.sampledVertices()) {
                a.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]);
                b.set(a);
                shell.clear(v, a);
                shell.clear(snap, v, b);
                assertEquals(0, a.distance(b), 1e-6f, id + " vertex " + v);
            }
            // Far-LOD rigid carry moves cached points identically to the root transform delta.
            var moved = new Matrix4f(rootMat).translate(2f, 0.5f, -1f).rotateY(0.3f);
            var carry = new Matrix4f();
            snap.bindCarry(moved, carry);
            assertNotNull(snap.carry);
            var p = new Vector3f(snap.quads[0], snap.quads[1], snap.quads[2]);
            var expected = new Vector3f(p);
            new Matrix4f(rootMat).invert().transformPosition(expected);
            moved.transformPosition(expected);
            snap.carry.transformPosition(p);
            assertEquals(0, p.distance(expected), 1e-4f, id + " far carry");
        }
    }

    @Test
    void benchmarkMovingStillFar() throws IOException {
        JsonObject fits = read("yukkuri_presentation/placement_fit.json").getAsJsonObject("models");
        JsonObject motions = read("yukkuri_presentation/motion_corrections.json").getAsJsonObject("models");
        JsonObject living = read("yukkuri_presentation/living.json").getAsJsonObject("variants");

        var shells = new RaincoatShell[MODELS.length];
        var movingVerts = new float[MODELS.length][FRAMES][];
        var movingPregnantVerts = new float[MODELS.length][FRAMES][];
        var movingRoots = new Matrix4f[MODELS.length][FRAMES];
        var stillVerts = new float[MODELS.length][];
        var movingBones = new Matrix4f[MODELS.length][FRAMES][];
        var stillBones = new Matrix4f[MODELS.length][];
        var stillRoots = new Matrix4f[MODELS.length];
        var bellies = new Belly[MODELS.length];
        for (int m = 0; m < MODELS.length; m++) {
            String id = MODELS[m];
            bellies[m] = Belly.of(id);
            var model = read("yukkuri/" + id + ".json");
            var req = new JsonObject();
            req.add("model", model);
            req.add("fit", fits.get(id));
            req.add("revision", motions.get(id));
            var rp = new RenderPose(req);
            int root = rootIndex(model);
            var idleReq = new JsonObject();
            idleReq.addProperty("action", "idle");
            idleReq.addProperty("time", 0);
            idleReq.addProperty("expression", "neutral");
            idleReq.addProperty("scale", 1);
            var idle = rp.draw(idleReq, null);
            stillVerts[m] = idle.vertices();
            stillBones[m] = bones(idle);
            stillRoots[m] = readMat(idle.data().getAsJsonArray("world").get(root).getAsJsonArray());
            shells[m] = new RaincoatShell(rest(model), 8, coatParts(model, living.getAsJsonObject(id).getAsJsonArray("accessory_prefixes")), bindings(model));
            float[] restMesh = rest(model);
            var layers = new Belly.Layer[restMesh.length / 8];
            java.util.Arrays.fill(layers, Belly.Layer.WORN);
            for (var raw : model.getAsJsonArray("parts")) {
                var p = raw.getAsJsonObject();
                String name = p.get("name").getAsString();
                Belly.Layer layer = name.endsWith("_body_surface") ? Belly.Layer.SKIN
                        : Belly.rearMark(name) ? Belly.Layer.MARK
                        : name.startsWith("face_") ? Belly.Layer.FACE : Belly.Layer.WORN;
                int s = p.get("start").getAsInt(), c = p.get("count").getAsInt();
                java.util.Arrays.fill(layers, s, s + c, layer);
            }
            var pt = new Vector3f();
            var rp0 = new Vector3f();
            var rootInv = new Matrix4f();
            for (int f = 0; f < FRAMES; f++) {
                var drawReq = new JsonObject();
                drawReq.addProperty("action", "waddle");
                drawReq.addProperty("time", f * 0.05f);
                drawReq.addProperty("expression", "neutral");
                drawReq.addProperty("scale", 1);
                var d = rp.draw(drawReq, null);
                movingVerts[m][f] = d.vertices();
                movingBones[m][f] = bones(d);
                movingRoots[m][f] = readMat(d.data().getAsJsonArray("world").get(root).getAsJsonArray());
                float[] pv = movingVerts[m][f].clone();
                rootInv.set(movingRoots[m][f]).invert();
                for (int v = 0; v < layers.length; v++) {
                    int k = v * 8;
                    pt.set(pv[k], pv[k + 1], pv[k + 2]);
                    rp0.set(restMesh[k], restMesh[k + 1], restMesh[k + 2]);
                    bellies[m].swell(pt, rp0, movingRoots[m][f], rootInv, 0.8f, 0f, layers[v], null);
                    pv[k] = pt.x; pv[k + 1] = pt.y; pv[k + 2] = pt.z;
                }
                movingPregnantVerts[m][f] = pv;
            }
        }

        // One snapshot per coated entity, matching the client's bounded per-entity cache.
        var snaps = new RaincoatShell.Snapshot[BODIES];
        var boneKey = new float[BODIES][12];
        var nextRefresh = new double[BODIES];
        var carryScratch = new Matrix4f();
        for (int b = 0; b < BODIES; b++) {
            snaps[b] = new RaincoatShell.Snapshot();
            int m = b % MODELS.length;
            float[] vs = stillVerts[m];
            shells[m].bones(stillBones[m]);
            shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), stillRoots[m], idx -> true, false, snaps[b]);
            storeAffine(boneKey[b], stillRoots[m]);
            nextRefresh[b] = ((b & 7) + 1) * (RaincoatShell.FAR_REFRESH_SECONDS / 8.0);
        }

        long sink = 0;
        for (int i = 0; i < 100; i++) {
            int m = i % MODELS.length, f = i % FRAMES;
            float[] vs = movingVerts[m][f];
            shells[m].bones(movingBones[m][f]);
            shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), movingRoots[m][f], idx -> true, false, snaps[i % BODIES]);
            sink += snaps[i % BODIES].quadLength;
        }

        // 1. Moving near (every body re-wraps every frame)
        var tmx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        boolean trackAlloc = tmx.isThreadAllocatedMemorySupported();
        long a0 = trackAlloc ? tmx.getThreadAllocatedBytes(tid) : 0;
        long t0 = System.nanoTime();
        for (int it = 0; it < ITERS; it++) {
            for (int b = 0; b < BODIES; b++) {
                int m = b % MODELS.length, f = (it + b) % FRAMES;
                float[] vs = movingVerts[m][f];
                shells[m].pregnant(null, 0f, 0f);
                shells[m].bones(movingBones[m][f]);
                assertTrue(shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), movingRoots[m][f], idx -> true, false, snaps[b]));
                sink += snaps[b].quadLength;
            }
        }
        long movingNs = System.nanoTime() - t0;
        long movingBytes = trackAlloc ? tmx.getThreadAllocatedBytes(tid) - a0 : -1;

        // 1b. Moving near, pregnant (belly=0.8)
        for (int i = 0; i < 60; i++) {
            int m = i % MODELS.length, f = i % FRAMES;
            float[] vs = movingPregnantVerts[m][f];
            shells[m].pregnant(bellies[m], 0.8f, 0f);
            shells[m].bones(movingBones[m][f]);
            boolean ok = shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), movingRoots[m][f], idx -> true, false, snaps[i % BODIES]);
            assertTrue(ok, "pregnant build failed for model=" + MODELS[m] + " frame=" + f);
            sink += snaps[i % BODIES].quadLength;
        }
        a0 = trackAlloc ? tmx.getThreadAllocatedBytes(tid) : 0;
        t0 = System.nanoTime();
        for (int it = 0; it < ITERS; it++) {
            for (int b = 0; b < BODIES; b++) {
                int m = b % MODELS.length, f = (it + b) % FRAMES;
                float[] vs = movingPregnantVerts[m][f];
                shells[m].pregnant(bellies[m], 0.8f, 0f);
                shells[m].bones(movingBones[m][f]);
                assertTrue(shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), movingRoots[m][f], idx -> true, false, snaps[b]));
                sink += snaps[b].quadLength;
            }
        }
        long pregNs = System.nanoTime() - t0;
        long pregBytes = trackAlloc ? tmx.getThreadAllocatedBytes(tid) - a0 : -1;
        for (var shell : shells) shell.pregnant(null, 0f, 0f);

        // 2. Still near (exact bone-key cache hit)
        for (int b = 0; b < BODIES; b++) {
            int m = b % MODELS.length;
            float[] vs = stillVerts[m];
            shells[m].bones(stillBones[m]);
            shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), stillRoots[m], idx -> true, false, snaps[b]);
            storeAffine(boneKey[b], stillRoots[m]);
        }
        t0 = System.nanoTime();
        for (int it = 0; it < ITERS; it++) {
            for (int b = 0; b < BODIES; b++) {
                int m = b % MODELS.length;
                if (sameAffine(boneKey[b], stillRoots[m])) snaps[b].clearExact();
                else {
                    float[] vs = stillVerts[m];
                    shells[m].bones(stillBones[m]);
                    shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), stillRoots[m], idx -> true, false, snaps[b]);
                }
                sink += snaps[b].quadLength;
            }
        }
        long stillNs = System.nanoTime() - t0;

        // 3. Far moving (rigid carry by live root bone, staggered 5 Hz re-wrap at 60 fps)
        for (int b = 0; b < BODIES; b++) nextRefresh[b] = ((b & 7) + 1) * (RaincoatShell.FAR_REFRESH_SECONDS / 8.0);
        t0 = System.nanoTime();
        for (int it = 0; it < ITERS; it++) {
            double now = it / 60.0;
            for (int b = 0; b < BODIES; b++) {
                int m = b % MODELS.length, f = (it + b) % FRAMES;
                if (now < nextRefresh[b]) {
                    snaps[b].bindCarry(movingRoots[m][f], carryScratch);
                } else {
                    float[] vs = movingVerts[m][f];
                    shells[m].bones(movingBones[m][f]);
                    shells[m].buildInto((v, out) -> out.set(vs[v * 8], vs[v * 8 + 1], vs[v * 8 + 2]), movingRoots[m][f], idx -> true, false, snaps[b]);
                    nextRefresh[b] = now + RaincoatShell.FAR_REFRESH_SECONDS;
                }
                sink += snaps[b].quadLength;
            }
        }
        long farNs = System.nanoTime() - t0;

        System.out.printf("RAINCOAT BENCH moving=%.1f us/body (30=%.2f ms/frame, %.0f B/body) pregnant=%.1f us/body (30=%.2f ms/frame, %.0f B/body) still=%.2f us/body (30=%.3f ms/frame) far=%.1f us/body (30=%.2f ms/frame) quads=%d verts=%d sink=%d%n",
                movingNs / 1000.0 / (ITERS * BODIES), movingNs / 1e6 / ITERS, movingBytes < 0 ? -1.0 : movingBytes / (double) (ITERS * BODIES),
                pregNs / 1000.0 / (ITERS * BODIES), pregNs / 1e6 / ITERS, pregBytes < 0 ? -1.0 : pregBytes / (double) (ITERS * BODIES),
                stillNs / 1000.0 / (ITERS * BODIES), stillNs / 1e6 / ITERS,
                farNs / 1000.0 / (ITERS * BODIES), farNs / 1e6 / ITERS,
                snaps[0].quadLength / RaincoatShell.QUAD, snaps[0].quadLength / 8, sink);
    }

    private static void storeAffine(float[] dst, Matrix4f m) {
        dst[0] = m.m00(); dst[1] = m.m01(); dst[2] = m.m02();
        dst[3] = m.m10(); dst[4] = m.m11(); dst[5] = m.m12();
        dst[6] = m.m20(); dst[7] = m.m21(); dst[8] = m.m22();
        dst[9] = m.m30(); dst[10] = m.m31(); dst[11] = m.m32();
    }

    private static boolean sameAffine(float[] dst, Matrix4f m) {
        return dst[0] == m.m00() && dst[1] == m.m01() && dst[2] == m.m02()
                && dst[3] == m.m10() && dst[4] == m.m11() && dst[5] == m.m12()
                && dst[6] == m.m20() && dst[7] == m.m21() && dst[8] == m.m22()
                && dst[9] == m.m30() && dst[10] == m.m31() && dst[11] == m.m32();
    }
}

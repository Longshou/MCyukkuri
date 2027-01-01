package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.Compose;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The hair-root gate: the real runtime models (with their shipped revisions) play shipped clips through {@link HairReplay} (the
 * game's hair simulation at 60 frames a second, with the world-motion presets), the lock is skinned and its triangles are tested
 * against the posed closed body surface. The deepest hair vertex into the skin
 * must stay within {@link #LIMIT} model units (16 = one block) for every form and clip, and Reimu's sideburn root (the lock under
 * her forehead root block, above {@link #MOVE_Y}) must stay on the authored pose within {@link #PINNED_LIMIT}.
 * <p>
 * The default run covers the walk, sway, hop, turn and flee clips; {@code -Dhairgate.full=true} plays every clip of the model, and
 * {@code -Dhairgate.stride=N} measures every Nth frame (default 3, the simulation still steps every frame); {@code
 * -Dhairgate.forms=a,b} and {@code -Dhairgate.clips=x,y} narrow the run, and {@code -Dhairgate.authored=true} skips the simulation
 * (the authored pose alone, to tell a clip's own sink from the simulation's).
 */
class HairPenetrationGateTest {
    static final float LIMIT = .05f;
    static final String[] FORMS = {"reimu", "reimu_face", "reimu_deibu", "patchouli"};
    /** Clip, world-motion preset (null: in place) and seconds played. */
    record Play(String clip, String motion, float seconds) {}
    static final List<Play> CORE = List.of(
            new Play("waddle", "walk", 3.2f), new Play("waddle", null, 4), new Play("flee", "walk", 3.2f), new Play("flee", null, 4),
            new Play("side_bend", null, 4), new Play("hop", "hop", 3.2f), new Play("hop", null, 2), new Play("turn", "turn", 4),
            new Play("turn", null, 2), new Play("idle", "turn", 4));
    /** The measured worst of one play. */
    record Result(float depth, float time, float y, float rootDepth, float rootMove, float zoneMove, float low) {}
    /** How far the loose ends of Reimu's brush may stand in the floor in her ordinary moves before it bends them (with her rear hoisted the whole brush lies flat, half of it under the ground) ({@code HairSim.GIVE}, and a little for the end of a fast drop). */
    static final float FLOOR_LIMIT = .4f;
    /** Lock vertices above this rest height are the root zone (the hair around the first joints), reported on its own. */
    static final float ROOT_Y = 6.4f;
    /** Lock vertices above this rest height ride the two pinned root joints only (above the blend into the second joint, 6.2-7.05). */
    static final float MOVE_Y = 7.1f;
    /** The most such a vertex of Reimu's sideburn may leave the authored pose (the pinned root does not move at all). */
    static final float PINNED_LIMIT = .005f;

    static Result measure(OfflineModel model, Play play, int stride) {
        var raw = model.clip(play.clip);
        var clip = Clips.read(raw, model.bones.length);
        var motion = play.motion == null ? null : new PreviewMotion(play.motion);
        var hair = HairReplay.of(model.id, model.bones, model.vertices, model.bindings, partNames(model), starts(model, "start"), starts(model, "count"));
        assertNotNull(hair, model.id + " has no hair simulation");
        var chainBones = chainBones(model);
        var body = new ArrayList<Integer>();
        var lock = new ArrayList<Integer>();
        var parts = model.data.getAsJsonArray("parts");
        for (var p : parts) {
            var part = p.getAsJsonObject();
            String name = part.get("name").getAsString();
            int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
            if (OfflineModel.group(name).equals("body")) for (int i = start; i < end; i += 3) body.add(i);
            else for (int i = start; i < end; i += 3) if (ridesChain(model, i, chainBones)) lock.add(i);
        }
        var lockVertices = new java.util.TreeSet<Integer>();
        for (int i : lock) for (int v = i; v < i + 3; v++) lockVertices.add(v);
        assertFalse(lock.isEmpty(), model.id + " has no lock to measure");
        var featureInverse = new Matrix4f();
        HairReplay.Body posed = seconds -> {
            for (int b = 0; b < model.pose.length; b++) System.arraycopy(model.defaults[b], 0, model.pose[b], 0, 9);
            clip.sample(clip.loop ? (seconds % clip.duration + clip.duration) % clip.duration : seconds, model.pose);
            model.compose();
            return model.world;
        };
        int frames = Math.round(play.seconds * 60);
        float worst = 0, when = 0, height = 0, rootWorst = 0, rootMove = 0, zoneMove = 0, low = Float.MAX_VALUE;
        var drawn = new java.util.HashMap<Integer, Vector3d>();
        for (int f = 0; f <= frames; f++) {
            float clock = f / 60f;
            hair.advance(clip, clock, clock, motion, posed);
            if (f % stride != 0) continue;
            posed.pose(clock);
            Compose.features(model.bones, model.world, model.featureTransforms, featureInverse);
            for (int v : lockVertices) if (model.vertices[v * 8 + 1] >= ROOT_Y) drawn.put(v, point(model, v));
            if (!Boolean.getBoolean("hairgate.authored")) hair.apply(model.world, motion, clock);
            Compose.features(model.bones, model.world, model.featureTransforms, featureInverse);
            var surface = new Surface(body.size());
            for (int i = 0; i < body.size(); i++) {
                int first = body.get(i);
                var q0 = model.skin(first); var q1 = model.skin(first + 1); var q2 = model.skin(first + 2);
                surface.set(i, q0.x, q0.y, q0.z, q1.x, q1.y, q1.z, q2.x, q2.y, q2.z);
            }
            surface.finish();
            for (int v : lockVertices) {
                var p = point(model, v);
                double depth = surface.depth(p.x, p.y, p.z);
                low = Math.min(low, (float) p.y);
                if (depth > worst) { worst = (float) depth; when = clock; height = (float) p.y; }
                if (model.vertices[v * 8 + 1] >= ROOT_Y) rootWorst = Math.max(rootWorst, (float) depth);
                if (model.vertices[v * 8 + 1] >= ROOT_Y) zoneMove = Math.max(zoneMove, (float) p.distance(drawn.get(v)));
                if (model.vertices[v * 8 + 1] >= MOVE_Y) rootMove = Math.max(rootMove, (float) p.distance(drawn.get(v)));
            }
        }
        return new Result(worst, when, height, rootWorst, rootMove, zoneMove, low);
    }

    /** Closed surface triangles with a 2D projected grid along the parity ray and per-triangle AABBs for exact distance queries. */
    static final class Surface {
        private static final double DX = 1, DY = .371390676354, DZ = .52911382;
        private static final int GRID = 16;
        final int count;
        final double[] tris, box, uMin, uMax, vMin, vMax;
        private double sMinX, sMaxX, sMinY, sMaxY, sMinZ, sMaxZ, gU0, gV0, invU, invV;
        private int[][] cells;
        private int[] cellCounts;
        private final int[] tmpCounts = new int[GRID * GRID];
        Surface(int count) {
            this.count = count;
            tris = new double[count * 9];
            box = new double[count * 6];
            uMin = new double[count]; uMax = new double[count];
            vMin = new double[count]; vMax = new double[count];
        }
        void set(int i, double x0, double y0, double z0, double x1, double y1, double z1, double x2, double y2, double z2) {
            int t = i * 9, b = i * 6;
            tris[t] = x0; tris[t + 1] = y0; tris[t + 2] = z0;
            tris[t + 3] = x1; tris[t + 4] = y1; tris[t + 5] = z1;
            tris[t + 6] = x2; tris[t + 7] = y2; tris[t + 8] = z2;
            box[b] = Math.min(x0, Math.min(x1, x2)); box[b + 1] = Math.max(x0, Math.max(x1, x2));
            box[b + 2] = Math.min(y0, Math.min(y1, y2)); box[b + 3] = Math.max(y0, Math.max(y1, y2));
            box[b + 4] = Math.min(z0, Math.min(z1, z2)); box[b + 5] = Math.max(z0, Math.max(z1, z2));
            double p0u = y0 - x0 * DY, p1u = y1 - x1 * DY, p2u = y2 - x2 * DY;
            double p0v = z0 - x0 * DZ, p1v = z1 - x1 * DZ, p2v = z2 - x2 * DZ;
            uMin[i] = Math.min(p0u, Math.min(p1u, p2u)); uMax[i] = Math.max(p0u, Math.max(p1u, p2u));
            vMin[i] = Math.min(p0v, Math.min(p1v, p2v)); vMax[i] = Math.max(p0v, Math.max(p1v, p2v));
        }
        void finish() {
            sMinX = sMinY = sMinZ = gU0 = gV0 = Double.POSITIVE_INFINITY;
            sMaxX = sMaxY = sMaxZ = Double.NEGATIVE_INFINITY;
            double gU1 = Double.NEGATIVE_INFINITY, gV1 = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < count; i++) {
                int b = i * 6;
                sMinX = Math.min(sMinX, box[b]); sMaxX = Math.max(sMaxX, box[b + 1]);
                sMinY = Math.min(sMinY, box[b + 2]); sMaxY = Math.max(sMaxY, box[b + 3]);
                sMinZ = Math.min(sMinZ, box[b + 4]); sMaxZ = Math.max(sMaxZ, box[b + 5]);
                gU0 = Math.min(gU0, uMin[i]); gU1 = Math.max(gU1, uMax[i]);
                gV0 = Math.min(gV0, vMin[i]); gV1 = Math.max(gV1, vMax[i]);
            }
            invU = GRID / Math.max(1e-6, (gU1 - gU0) + 1e-6);
            invV = GRID / Math.max(1e-6, (gV1 - gV0) + 1e-6);
            if (cells == null) { cells = new int[GRID * GRID][]; cellCounts = new int[GRID * GRID]; }
            java.util.Arrays.fill(cellCounts, 0);
            java.util.Arrays.fill(tmpCounts, 0);
            double eps = 1e-9;
            for (int i = 0; i < count; i++) {
                int iu0 = Math.clamp((int) ((uMin[i] - eps - gU0) * invU), 0, GRID - 1);
                int iu1 = Math.clamp((int) ((uMax[i] + eps - gU0) * invU), 0, GRID - 1);
                int iv0 = Math.clamp((int) ((vMin[i] - eps - gV0) * invV), 0, GRID - 1);
                int iv1 = Math.clamp((int) ((vMax[i] + eps - gV0) * invV), 0, GRID - 1);
                for (int iu = iu0; iu <= iu1; iu++) for (int iv = iv0; iv <= iv1; iv++) tmpCounts[iu * GRID + iv]++;
            }
            for (int k = 0; k < GRID * GRID; k++) if (cells[k] == null || cells[k].length < tmpCounts[k]) cells[k] = new int[Math.max(8, tmpCounts[k])];
            for (int i = 0; i < count; i++) {
                int iu0 = Math.clamp((int) ((uMin[i] - eps - gU0) * invU), 0, GRID - 1);
                int iu1 = Math.clamp((int) ((uMax[i] + eps - gU0) * invU), 0, GRID - 1);
                int iv0 = Math.clamp((int) ((vMin[i] - eps - gV0) * invV), 0, GRID - 1);
                int iv1 = Math.clamp((int) ((vMax[i] + eps - gV0) * invV), 0, GRID - 1);
                for (int iu = iu0; iu <= iu1; iu++) for (int iv = iv0; iv <= iv1; iv++) {
                    int k = iu * GRID + iv;
                    cells[k][cellCounts[k]++] = i;
                }
            }
        }
        double depth(double px, double py, double pz) {
            if (px <= sMinX || px >= sMaxX || py <= sMinY || py >= sMaxY || pz <= sMinZ || pz >= sMaxZ) return 0;
            double ru = py - px * DY, rv = pz - px * DZ;
            int iu = (int) ((ru - gU0) * invU), iv = (int) ((rv - gV0) * invV);
            if (iu < 0 || iu >= GRID || iv < 0 || iv >= GRID) return 0;
            int key = iu * GRID + iv, n = cellCounts[key];
            if (n == 0) return 0;
            int[] bucket = cells[key];
            int crossings = 0;
            for (int j = 0; j < n; j++) {
                int i = bucket[j];
                if (ru < uMin[i] - 1e-9 || ru > uMax[i] + 1e-9 || rv < vMin[i] - 1e-9 || rv > vMax[i] + 1e-9) continue;
                int b = i * 6;
                if (px > box[b + 1]) continue;
                int t = i * 9;
                double x0 = tris[t], y0 = tris[t + 1], z0 = tris[t + 2];
                double e1x = tris[t + 3] - x0, e1y = tris[t + 4] - y0, e1z = tris[t + 5] - z0;
                double e2x = tris[t + 6] - x0, e2y = tris[t + 7] - y0, e2z = tris[t + 8] - z0;
                double hx = DY * e2z - DZ * e2y, hy = DZ * e2x - DX * e2z, hz = DX * e2y - DY * e2x;
                double det = e1x * hx + e1y * hy + e1z * hz;
                if (Math.abs(det) <= 1e-12) continue;
                double sx = px - x0, sy = py - y0, sz = pz - z0;
                double u = (sx * hx + sy * hy + sz * hz) / det;
                if (u < 0 || u > 1) continue;
                double qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
                double v = (DX * qx + DY * qy + DZ * qz) / det;
                if (v >= 0 && u + v <= 1 && (e2x * qx + e2y * qy + e2z * qz) / det > 1e-9) crossings++;
            }
            if ((crossings & 1) == 0) return 0;
            double bestSq = Double.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                int b = i * 6;
                double dx = px < box[b] ? box[b] - px : px > box[b + 1] ? px - box[b + 1] : 0;
                double dy = py < box[b + 2] ? box[b + 2] - py : py > box[b + 3] ? py - box[b + 3] : 0;
                double dz = pz < box[b + 4] ? box[b + 4] - pz : pz > box[b + 5] ? pz - box[b + 5] : 0;
                if (dx * dx + dy * dy + dz * dz >= bestSq) continue;
                double d2 = distanceSq(px, py, pz, tris, i * 9);
                if (d2 < bestSq) bestSq = d2;
            }
            return Math.sqrt(bestSq);
        }
    }

    /** Depth of a point inside the closed surface (nearest distance to it), 0 outside; parity of a ray's crossings decides. Triangles are 9 doubles. */
    static double depth(double px, double py, double pz, List<double[]> surface) {
        double dx = 1, dy = .371390676354, dz = .52911382;
        int crossings = 0;
        for (var t : surface) {
            double e1x = t[3] - t[0], e1y = t[4] - t[1], e1z = t[5] - t[2], e2x = t[6] - t[0], e2y = t[7] - t[1], e2z = t[8] - t[2];
            double hx = dy * e2z - dz * e2y, hy = dz * e2x - dx * e2z, hz = dx * e2y - dy * e2x;
            double det = e1x * hx + e1y * hy + e1z * hz;
            if (Math.abs(det) <= 1e-12) continue;
            double sx = px - t[0], sy = py - t[1], sz = pz - t[2];
            double u = (sx * hx + sy * hy + sz * hz) / det;
            if (u < 0 || u > 1) continue;
            double qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
            double v = (dx * qx + dy * qy + dz * qz) / det;
            if (v >= 0 && u + v <= 1 && (e2x * qx + e2y * qy + e2z * qz) / det > 1e-9) crossings++;
        }
        if ((crossings & 1) == 0) return 0;
        double nearestSq = Double.MAX_VALUE;
        for (var t : surface) nearestSq = Math.min(nearestSq, distanceSq(px, py, pz, t, 0));
        return Math.sqrt(nearestSq);
    }

    /** Distance from a point to a triangle (closest point by regions, after Ericson). */
    static double distance(double px, double py, double pz, double[] t) { return Math.sqrt(distanceSq(px, py, pz, t, 0)); }

    private static double distanceSq(double px, double py, double pz, double[] t, int o) {
        double ax = t[o], ay = t[o + 1], az = t[o + 2], bx = t[o + 3], by = t[o + 4], bz = t[o + 5], cx = t[o + 6], cy = t[o + 7], cz = t[o + 8];
        double abx = bx - ax, aby = by - ay, abz = bz - az, acx = cx - ax, acy = cy - ay, acz = cz - az;
        double apx = px - ax, apy = py - ay, apz = pz - az;
        double d1 = abx * apx + aby * apy + abz * apz, d2 = acx * apx + acy * apy + acz * apz;
        if (d1 <= 0 && d2 <= 0) return apx * apx + apy * apy + apz * apz;
        double bpx = px - bx, bpy = py - by, bpz = pz - bz;
        double d3 = abx * bpx + aby * bpy + abz * bpz, d4 = acx * bpx + acy * bpy + acz * bpz;
        if (d3 >= 0 && d4 <= d3) return bpx * bpx + bpy * bpy + bpz * bpz;
        double vc = d1 * d4 - d3 * d2;
        if (vc <= 0 && d1 >= 0 && d3 <= 0) { double w = d1 / (d1 - d3); return normSq(apx - w * abx, apy - w * aby, apz - w * abz); }
        double cpx = px - cx, cpy = py - cy, cpz = pz - cz;
        double d5 = abx * cpx + aby * cpy + abz * cpz, d6 = acx * cpx + acy * cpy + acz * cpz;
        if (d6 >= 0 && d5 <= d6) return cpx * cpx + cpy * cpy + cpz * cpz;
        double vb = d5 * d2 - d1 * d6;
        if (vb <= 0 && d2 >= 0 && d6 <= 0) { double w = d2 / (d2 - d6); return normSq(apx - w * acx, apy - w * acy, apz - w * acz); }
        double va = d3 * d6 - d5 * d4;
        if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
            double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
            return normSq(bpx - w * (cx - bx), bpy - w * (cy - by), bpz - w * (cz - bz));
        }
        double denom = 1 / (va + vb + vc), v = vb * denom, w = vc * denom;
        return normSq(apx - v * abx - w * acx, apy - v * aby - w * acy, apz - v * abz - w * acz);
    }

    private static double normSq(double x, double y, double z) { return x * x + y * y + z * z; }

    private static Vector3d point(OfflineModel model, int vertex) { return new Vector3d(model.skin(vertex)); }

    private static String[] partNames(OfflineModel model) {
        var parts = model.data.getAsJsonArray("parts");
        var names = new String[parts.size()];
        for (int i = 0; i < names.length; i++) names[i] = parts.get(i).getAsJsonObject().get("name").getAsString();
        return names;
    }

    private static int[] starts(OfflineModel model, String key) {
        var parts = model.data.getAsJsonArray("parts");
        var out = new int[parts.size()];
        for (int i = 0; i < out.length; i++) out[i] = parts.get(i).getAsJsonObject().get(key).getAsInt();
        return out;
    }

    /** The hand_{side}, lock, tip bones of the hair chains. */
    private static boolean[] chainBones(OfflineModel model) {
        var out = new boolean[model.bones.length];
        for (int i = 0; i < out.length; i++) {
            String n = model.bones[i].name;
            out[i] = n.equals("hand_left") || n.equals("hand_right") || n.startsWith("hand_left_lock_") || n.startsWith("hand_right_lock_")
                    || n.startsWith("hand_left_tip") || n.startsWith("hand_right_tip") || n.startsWith("hand_left_strand_") || n.startsWith("hand_right_strand_");
        }
        return out;
    }

    /** A triangle whose three vertices are dominantly skinned to chain bones: the lock, not what is merely attached to it. */
    private static boolean ridesChain(OfflineModel model, int first, boolean[] chain) {
        for (int v = first; v < first + 3; v++) {
            var w = model.bindings[v];
            if (!chain[w.weight() < .5f ? w.first() : w.second()]) return false;
        }
        return true;
    }

    private static List<Play> plays(OfflineModel model) {
        var only = System.getProperty("hairgate.clips");
        if (only != null) return java.util.Arrays.stream(only.split(",")).map(c -> new Play(c, null, 4)).toList();
        if (!Boolean.getBoolean("hairgate.full")) return CORE;
        var all = new ArrayList<>(CORE);
        for (var name : model.data.getAsJsonObject("clips").keySet()) {
            if (name.startsWith("anatomy_")) continue;
            var clip = Clips.read(model.clip(name), model.bones.length);
            if (all.stream().noneMatch(p -> p.clip.equals(name) && p.motion == null))
                all.add(new Play(name, null, clip.loop ? 4 : clip.duration + .8f));
        }
        return all;
    }

    @Test
    void theGateSeesAHairVertexInTheSkin() {
        // A unit cube centred on the origin: a point 0.2 under its top face is 0.2 deep, one outside is 0.
        var cube = new ArrayList<double[]>();
        double[][] corner = {{-.5, -.5, -.5}, {.5, -.5, -.5}, {.5, .5, -.5}, {-.5, .5, -.5}, {-.5, -.5, .5}, {.5, -.5, .5}, {.5, .5, .5}, {-.5, .5, .5}};
        int[][] faces = {{0, 1, 2}, {0, 2, 3}, {4, 6, 5}, {4, 7, 6}, {0, 4, 5}, {0, 5, 1}, {3, 2, 6}, {3, 6, 7}, {0, 3, 7}, {0, 7, 4}, {1, 5, 6}, {1, 6, 2}};
        for (var f : faces) {
            var t = new double[9];
            for (int c = 0; c < 3; c++) System.arraycopy(corner[f[c]], 0, t, c * 3, 3);
            cube.add(t);
        }
        assertEquals(.2, depth(0, .3, 0, cube), 1e-6);
        assertEquals(0, depth(0, .7, 0, cube), 1e-9);
        assertEquals(0, depth(2, 0, 0, cube), 1e-9);
    }

    @Test
    void lockStaysOutOfTheSkin() throws Exception {
        var resource = HairPenetrationGateTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json");
        var assets = Path.of(resource.toURI()).getParent().getParent();
        int stride = Integer.getInteger("hairgate.stride", 3);
        var failures = new ArrayList<String>();
        for (String form : System.getProperty("hairgate.forms", String.join(",", FORMS)).split(",")) {
            var model = new OfflineModel(assets, form);
            for (var play : plays(model)) {
                var result = measure(model, play, stride);
                String key = form + " " + play.clip + (play.motion == null ? "" : "+" + play.motion);
                System.out.printf("HAIRGATE %-28s depth %.3f at t=%.2f y=%.2f root %.3f move %.3f zone %.3f low %.3f%n", key, result.depth, result.time, result.y, result.rootDepth, result.rootMove, result.zoneMove, result.low);
                if (result.depth > LIMIT) failures.add(key + " " + result);
                if (form.startsWith("reimu") && result.rootMove > PINNED_LIMIT) failures.add(key + " root left the authored pose: " + result);
                if (form.startsWith("reimu") && CORE.contains(play) && result.low < -FLOOR_LIMIT) failures.add(key + " stands in the floor: " + result);
            }
        }
        assertTrue(failures.isEmpty(), "hair into the skin beyond " + LIMIT + " the pinned root off the authored pose or the lock in the floor: " + failures);
    }
}

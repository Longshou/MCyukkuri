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
    static final float FLOOR_LIMIT = .35f;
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
            var surface = new ArrayList<double[]>();
            for (int i : body) {
                var t = new double[9];
                for (int c = 0; c < 3; c++) { var q = model.skin(i + c); t[c * 3] = q.x; t[c * 3 + 1] = q.y; t[c * 3 + 2] = q.z; }
                surface.add(t);
            }
            for (int v : lockVertices) {
                var p = point(model, v);
                double depth = depth(p.x, p.y, p.z, surface);
                low = Math.min(low, (float) p.y);
                if (depth > worst) { worst = (float) depth; when = clock; height = (float) p.y; }
                if (model.vertices[v * 8 + 1] >= ROOT_Y) rootWorst = Math.max(rootWorst, (float) depth);
                if (model.vertices[v * 8 + 1] >= ROOT_Y) zoneMove = Math.max(zoneMove, (float) p.distance(drawn.get(v)));
                if (model.vertices[v * 8 + 1] >= MOVE_Y) rootMove = Math.max(rootMove, (float) p.distance(drawn.get(v)));
            }
        }
        return new Result(worst, when, height, rootWorst, rootMove, zoneMove, low);
    }

    /** Depth of a point inside the closed surface (nearest distance to it), 0 outside; parity of a ray's crossings decides. Triangles are 9 doubles. */
    static double depth(double px, double py, double pz, List<double[]> surface) {
        double dx = 1, dy = .371390676354, dz = .52911382;
        int crossings = 0;
        double nearest = Double.MAX_VALUE;
        for (var t : surface) {
            double e1x = t[3] - t[0], e1y = t[4] - t[1], e1z = t[5] - t[2], e2x = t[6] - t[0], e2y = t[7] - t[1], e2z = t[8] - t[2];
            double hx = dy * e2z - dz * e2y, hy = dz * e2x - dx * e2z, hz = dx * e2y - dy * e2x;
            double det = e1x * hx + e1y * hy + e1z * hz;
            double sx = px - t[0], sy = py - t[1], sz = pz - t[2];
            if (Math.abs(det) > 1e-12) {
                double u = (sx * hx + sy * hy + sz * hz) / det;
                if (u >= 0 && u <= 1) {
                    double qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
                    double v = (dx * qx + dy * qy + dz * qz) / det;
                    if (v >= 0 && u + v <= 1 && (e2x * qx + e2y * qy + e2z * qz) / det > 1e-9) crossings++;
                }
            }
            nearest = Math.min(nearest, distance(px, py, pz, t));
        }
        return crossings % 2 == 1 ? nearest : 0;
    }

    /** Distance from a point to a triangle (closest point by regions, after Ericson). */
    static double distance(double px, double py, double pz, double[] t) {
        double abx = t[3] - t[0], aby = t[4] - t[1], abz = t[5] - t[2], acx = t[6] - t[0], acy = t[7] - t[1], acz = t[8] - t[2];
        double apx = px - t[0], apy = py - t[1], apz = pz - t[2];
        double d1 = abx * apx + aby * apy + abz * apz, d2 = acx * apx + acy * apy + acz * apz;
        if (d1 <= 0 && d2 <= 0) return Math.sqrt(apx * apx + apy * apy + apz * apz);
        double bpx = px - t[3], bpy = py - t[4], bpz = pz - t[5];
        double d3 = abx * bpx + aby * bpy + abz * bpz, d4 = acx * bpx + acy * bpy + acz * bpz;
        if (d3 >= 0 && d4 <= d3) return Math.sqrt(bpx * bpx + bpy * bpy + bpz * bpz);
        double vc = d1 * d4 - d3 * d2;
        if (vc <= 0 && d1 >= 0 && d3 <= 0) { double w = d1 / (d1 - d3); return norm(apx - w * abx, apy - w * aby, apz - w * abz); }
        double cpx = px - t[6], cpy = py - t[7], cpz = pz - t[8];
        double d5 = abx * cpx + aby * cpy + abz * cpz, d6 = acx * cpx + acy * cpy + acz * cpz;
        if (d6 >= 0 && d5 <= d6) return Math.sqrt(cpx * cpx + cpy * cpy + cpz * cpz);
        double vb = d5 * d2 - d1 * d6;
        if (vb <= 0 && d2 >= 0 && d6 <= 0) { double w = d2 / (d2 - d6); return norm(apx - w * acx, apy - w * acy, apz - w * acz); }
        double va = d3 * d6 - d5 * d4;
        if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
            double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
            return norm(bpx - w * (t[6] - t[3]), bpy - w * (t[7] - t[4]), bpz - w * (t[8] - t[5]));
        }
        double denom = 1 / (va + vb + vc), v = vb * denom, w = vc * denom;
        return norm(apx - v * abx - w * acx, apy - v * aby - w * acy, apz - v * abz - w * acz);
    }

    private static double norm(double x, double y, double z) { return Math.sqrt(x * x + y * y + z * z); }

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

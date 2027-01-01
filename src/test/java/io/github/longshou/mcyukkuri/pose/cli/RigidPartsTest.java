package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.pose.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A kotatsu table, a snail shell and the other hard things keep their shape whatever her body does, and her body stays inside them. */
class RigidPartsTest {
    private static final List<String> FORMS = List.of("marisa_kotatsu", "marisa_tsumuri", "chen", "patchouli", "remilia", "flandre");
    private static final float[] STRENGTHS = {.3f, .65f, 1};

    static Path assets() { return Path.of("src/main/resources/assets/mcyukkuri").toAbsolutePath(); }

    /** A rest point moved as the fastening of this vertex is: its bones, then the squeeze of the hands. */
    static void carry(OfflineModel model, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, int vertex, Vector3f point) {
        Skin.blend(point, new Vector3f(), model.bindings[vertex], model.world);
        if (model.features[vertex] >= 0) model.featureTransforms[model.features[vertex]].transformPosition(point);
        if (squeeze.active()) squeeze.warp(frame, point);
    }

    private static Vector3f rest(OfflineModel model, int v) {
        return new Vector3f(model.vertices[v * 8], model.vertices[v * 8 + 1], model.vertices[v * 8 + 2]);
    }
    private static SqueezeDeform.Frame frame(OfflineModel model) {
        float width = 0, height = 0;
        for (int v : model.floor) { var p = rest(model, v); width = Math.max(width, Math.abs(p.x)); height = Math.max(height, p.y); }
        return new SqueezeDeform.Frame(width, height / 2);
    }

    /** One thing done to her: a clip's frame, a squeeze, and what the whole picture is scaled by. */
    private record Done(String name, String clip, float time, SqueezeDeform.State squeeze, Matrix3f stretch) {}

    private static List<Done> deformations(OfflineModel model) {
        var out = new ArrayList<Done>();
        var none = SqueezeDeform.State.NONE;
        for (float strength : STRENGTHS) {
            for (var mode : SqueezeDeform.Mode.values()) out.add(new Done(mode + " " + strength, "idle", 0, new SqueezeDeform.State(mode, strength, 0, 0), null));
            out.add(new Done("puff " + strength, "puff", strength, none, null));
            out.add(new Done("breath " + strength, "idle", strength * 2, none, null));
            out.add(new Done("sag " + strength, "idle", 0, none, new Matrix3f().scaling(1 + .3f * strength, 1 - .4f * strength, 1 + .3f * strength)));
        }
        out.removeIf(done -> !model.data.getAsJsonObject("clips").has(done.clip));
        return out;
    }

    /** Every few vertices of one hard piece, drawn: distances between them are those at rest. */
    private static void assertUnbent(OfflineModel model, RigidParts rigid, Matrix3f stretch, String what) {
        for (int bone = 0; bone < model.bones.length; bone++) {
            var at = new ArrayList<Integer>();
            for (int v = 0; v < model.bindings.length; v++) if (model.bindings[v].first() == bone && rigid.holds(v)) at.add(v);
            var drawn = new ArrayList<Vector3f>();
            var still = new ArrayList<Vector3f>();
            int step = Math.max(1, at.size() / 120);
            for (int i = 0; i < at.size(); i += step) {
                var p = new Vector3f();
                rigid.placed(at.get(i), p);
                // The floor gathers hanging cloth; everything above it keeps every distance.
                if (p.y <= 0) continue;
                if (stretch != null) stretch.transform(p);
                drawn.add(p);
                still.add(rest(model, at.get(i)));
            }
            for (int i = 0; i < drawn.size(); i++) for (int j = 0; j < i; j++)
                assertEquals(still.get(i).distance(still.get(j)), drawn.get(i).distance(drawn.get(j)), .01f, what + " bends bone " + model.bones[bone].name);
        }
    }

    @Test void hardPartsKeepTheirShape() throws Exception {
        for (String form : FORMS) {
            var model = new OfflineModel(assets(), form);
            var rigid = model.rigid();
            assertNotNull(rigid, form);
            var frame = frame(model);
            for (var done : deformations(model)) {
                model.sample(done.clip, done.time);
                rigid.pose((v, p) -> carry(model, done.squeeze, frame, v, p), done.stretch);
                assertUnbent(model, rigid, done.stretch, form + " " + done.name);
            }
            var model2 = new OfflineModel(assets(), form);
            var hand = new StruggleLimbs(form, model2.bones, model2.vertices, model2.bindings, 5, model2.restSkin());
            var held = new StruggleLimbs.Held(4);
            var carried = model2.rigid();
            for (float strength : STRENGTHS) {
                var squeeze = new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, strength, 0, 0);
                for (int f = 0; f < 90; f += 9) {
                    for (int i = 0; i < model2.pose.length; i++) System.arraycopy(model2.defaults[i], 0, model2.pose[i], 0, 9);
                    held.step(f / 30.0, new SqueezeStruggle.Motion(strength, false, true), 1, true);
                    hand.pose(model2.pose, model2.world, model2.compose, held, squeeze, frame, List.of(), null);
                    model2.compose();
                    carried.pose((v, p) -> RigidPartsTest.carry(model2, squeeze, frame, v, p), null);
                    assertUnbent(model2, carried, null, form + " struggle " + strength + " frame " + f);
                }
            }
        }
    }

    @Test void atRestAHardPartStandsWhereItsBonesPutIt() throws Exception {
        for (String form : FORMS) {
            var model = new OfflineModel(assets(), form);
            var rigid = model.rigid();
            var frame = frame(model);
            model.sample("idle", 0);
            rigid.pose((v, p) -> carry(model, SqueezeDeform.State.NONE, frame, v, p), null);
            var placed = new Vector3f();
            for (int v = 0; v < model.bindings.length; v++) {
                if (!rigid.holds(v)) continue;
                rigid.placed(v, placed);
                assertTrue(placed.distance(model.skin(v)) < .01f, form + " vertex " + v + " is placed at " + placed + " and skinned at " + model.skin(v));
            }
        }
    }

    /** How far beyond what houses her a body point lies, seen from her middle, when it lay inside at rest. */
    private static float through(Vector3f middle, Vector3f point, float[] walls) {
        float rx = point.x - middle.x, ry = point.y - middle.y, rz = point.z - middle.z;
        float far = (float) Math.sqrt(rx * rx + ry * ry + rz * rz), near = Float.MAX_VALUE;
        rx /= far; ry /= far; rz /= far;
        float mx = middle.x, my = middle.y, mz = middle.z;
        for (int i = 0; i < walls.length; i += 9) {
            float ax = walls[i], ay = walls[i + 1], az = walls[i + 2];
            float e1x = walls[i + 3] - ax, e1y = walls[i + 4] - ay, e1z = walls[i + 5] - az;
            float e2x = walls[i + 6] - ax, e2y = walls[i + 7] - ay, e2z = walls[i + 8] - az;
            float px = ry * e2z - rz * e2y, py = rz * e2x - rx * e2z, pz = rx * e2y - ry * e2x;
            float det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1e-9f) continue;
            float sx = mx - ax, sy = my - ay, sz = mz - az;
            float u = (sx * px + sy * py + sz * pz) / det;
            if (u < 0 || u > 1) continue;
            float qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
            float v = (rx * qx + ry * qy + rz * qz) / det;
            if (v < 0 || u + v > 1) continue;
            float t = (e2x * qx + e2y * qy + e2z * qz) / det;
            if (t > 0 && t < near) near = t;
        }
        return near == Float.MAX_VALUE ? 0 : far - near;
    }

    @Test void theSoftBodyGivesWayInsideTheShellAndTheTable() throws Exception {
        for (String form : List.of("marisa_kotatsu", "marisa_tsumuri")) {
            var model = new OfflineModel(assets(), form);
            var rigid = model.rigid();
            var frame = frame(model);
            var low = new Vector3f(Float.MAX_VALUE);
            var high = new Vector3f(-Float.MAX_VALUE);
            for (int v : model.floor) { low.min(rest(model, v)); high.max(rest(model, v)); }
            var middle = low.add(high).mul(.5f);
            var inside = new ArrayList<Integer>();
            int wallCount = 0;
            for (int v = 0; v + 2 < model.bindings.length; v += 3) if (rigid.holds(v)) wallCount++;
            var walls = new float[wallCount * 9];
            var wallVerts = new int[wallCount];
            for (int v = 0, w = 0; v + 2 < model.bindings.length; v += 3) if (rigid.holds(v)) {
                wallVerts[w] = v;
                for (int k = 0; k < 3; k++) { int o = (v + k) * 8, wo = w * 9 + k * 3; walls[wo] = model.vertices[o]; walls[wo + 1] = model.vertices[o + 1]; walls[wo + 2] = model.vertices[o + 2]; }
                w++;
            }
            for (int i = 0; i < model.floor.size(); i += 2) if (through(middle, rest(model, model.floor.get(i)), walls) < -.3f) inside.add(model.floor.get(i));
            assertTrue(inside.size() > 100, form + " has " + inside.size() + " points inside");
            float loose = 0;
            var drawn = new float[wallCount * 9];
            var tmp = new Vector3f();
            for (var done : deformations(model)) {
                if (done.stretch != null) continue;
                model.sample(done.clip, done.time);
                rigid.pose((v, p) -> carry(model, done.squeeze, frame, v, p), null);
                for (int w = 0; w < wallCount; w++) {
                    int v = wallVerts[w];
                    for (int k = 0; k < 3; k++) {
                        rigid.placed(v + k, tmp);
                        int wo = w * 9 + k * 3;
                        drawn[wo] = tmp.x; drawn[wo + 1] = tmp.y; drawn[wo + 2] = tmp.z;
                    }
                }
                // Her middle goes with her piece: the rest point carried by the same move.
                int held = 0;
                while (!rigid.holds(held)) held++;
                var centre = rigid.frame(held).transformPosition(new Vector3f(middle));
                float worst = 0;
                for (int v : inside) {
                    var at = model.skin(v);
                    if (done.squeeze.active()) done.squeeze.warp(frame, at);
                    loose = Math.max(loose, through(centre, at, drawn));
                    rigid.keep(rest(model, v), false, at);
                    worst = Math.max(worst, through(centre, at, drawn));
                }
                System.out.printf("Rigid %s %s: %.2f through%n", form, done.name, worst);
                assertTrue(worst < .1f, form + " " + done.name + " the body comes " + worst + " through");
            }
            assertTrue(loose > .3f, form + ": unheld, the body comes only " + loose + " through, so nothing is measured");
        }
    }

    @Test void anUnmovedSoftPointStaysWhereItIs() throws Exception {
        for (String form : List.of("marisa_kotatsu", "marisa_tsumuri")) {
            var model = new OfflineModel(assets(), form);
            var rigid = model.rigid();
            var frame = frame(model);
            model.sample("idle", 0);
            rigid.pose((v, p) -> carry(model, SqueezeDeform.State.NONE, frame, v, p), null);
            for (int v = 0; v < model.bindings.length; v += 11) {
                if (rigid.holds(v)) continue;
                var at = rest(model, v);
                rigid.keep(rest(model, v), false, at);
                assertTrue(at.distance(rest(model, v)) < .01f, form + " vertex " + v + " moves at rest by " + at.distance(rest(model, v)));
            }
        }
    }
}

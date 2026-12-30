package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Verifies the shared {@link StruggleClearance} solver keeps struggling braids, side locks, ribbons, ears, tails and
 * wings clear of both the squeezed body silhouette and the player's arm boxes across pressures, stays lively and
 * continuous, and leaves limp/dead and ordinary unsqueezed poses untouched.
 */
final class StruggleClearanceTest {
    private record Case(String label, String model, float worldScale) {}

    private static final List<Case> CASES = List.of(
            new Case("reimu_baby", "reimu", 0.25f),
            new Case("reimu_teen", "reimu", 0.62f),
            new Case("reimu_grown", "reimu", 1.00f),
            new Case("marisa_hat", "marisa", 1.00f),
            new Case("chen", "chen", 1.00f),
            new Case("patchouli", "patchouli", 1.00f),
            new Case("remilia", "remilia", 1.00f),
            new Case("myon", "myon", 1.00f)
    );

    private static Path assetsDir() {
        Path cur = Path.of("").toAbsolutePath();
        while (cur != null && !Files.isDirectory(cur.resolve("src/main/resources/assets/mcyukkuri"))) {
            cur = cur.getParent();
        }
        assertNotNull(cur, "could not locate assets/mcyukkuri");
        return cur.resolve("src/main/resources/assets/mcyukkuri");
    }

    private static final class RigFixture {
        final Rig.Bone[] bones;
        final float[][] defaults, pose;
        final Matrix4f[] world;
        final Compose composer;
        final float[] rest;
        final Skin.Binding[] bindings;
        final int[] noFeat;
        final Matrix4f[] noFeatM = new Matrix4f[0];
        final SqueezeDeform.Frame frame;
        final float bodyCenterY, bodyHalfW, bodyHalfH, bodyHalfD;
        final StruggleClearance solver;
        final StruggleClearance.BodySdf sdf;
        final List<int[]> partRanges = new ArrayList<>();
        final List<String> partNames = new ArrayList<>();

        RigFixture(Path assets, JsonObject fitAll, JsonObject revAll, String id) throws IOException {
            var data = JsonParser.parseString(Files.readString(assets.resolve("yukkuri/" + id + ".json"))).getAsJsonObject();
            if (fitAll.has(id)) Splice.fit(data, fitAll.getAsJsonObject(id), h -> true);
            if (revAll.has(id)) Splice.revision(data, revAll.getAsJsonObject(id));
            bones = Rig.bones(data.getAsJsonArray("bones"));
            defaults = Rig.values(bones.length);
            pose = Rig.values(bones.length);
            world = Rig.matrices(bones.length);
            composer = new Compose(bones);
            rest = Rig.floats(data.getAsJsonArray("vertices"));
            bindings = new Skin.Binding[rest.length / 8];
            noFeat = new int[bindings.length];
            Arrays.fill(noFeat, -1);
            var weights = data.getAsJsonArray("weights");
            for (int i = 0; i < bindings.length; i++) {
                var w = Rig.floats(weights.get(i).getAsJsonArray());
                bindings[i] = new Skin.Binding((int) w[0], (int) w[1], w[2]);
            }
            Clips.read(data.getAsJsonObject("clips").getAsJsonObject("idle"), bones.length).sample(0, defaults);

            var partsArr = data.getAsJsonArray("parts");
            int pn = partsArr.size();
            var names = new String[pn];
            var starts = new int[pn];
            var counts = new int[pn];
            var anats = new String[pn];
            var bodyVerts = new ArrayList<Integer>();
            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < pn; i++) {
                var p = partsArr.get(i).getAsJsonObject();
                names[i] = p.get("name").getAsString();
                starts[i] = p.get("start").getAsInt();
                counts[i] = p.get("count").getAsInt();
                anats[i] = p.has("anatomy") ? p.get("anatomy").getAsString() : "";
                if (anats[i].isEmpty() && !names[i].contains("puff") && LeashRing.bodySurface(names[i])) {
                    for (int v = starts[i]; v < starts[i] + counts[i]; v++) {
                        bodyVerts.add(v);
                        minX = Math.min(minX, rest[v * 8]); maxX = Math.max(maxX, rest[v * 8]);
                        minY = Math.min(minY, rest[v * 8 + 1]); maxY = Math.max(maxY, rest[v * 8 + 1]);
                        minZ = Math.min(minZ, rest[v * 8 + 2]); maxZ = Math.max(maxZ, rest[v * 8 + 2]);
                    }
                } else if (anats[i].isEmpty() && !names[i].contains("puff") && !names[i].startsWith("face_") && !names[i].contains("rump_mark")) {
                    partRanges.add(new int[]{starts[i], counts[i]});
                    partNames.add(names[i]);
                }
            }
            bodyCenterY = (minY + maxY) * 0.5f;
            bodyHalfW = Math.max(0.001f, (maxX - minX) * 0.5f);
            bodyHalfH = Math.max(0.001f, (maxY - minY) * 0.5f);
            bodyHalfD = Math.max(0.001f, (maxZ - minZ) * 0.5f);
            frame = new SqueezeDeform.Frame(Math.max(Math.abs(minX), Math.abs(maxX)), maxY * 0.5f);
            sdf = StruggleClearance.BodySdf.build(rest, bodyVerts);
            solver = StruggleClearance.of(bones, rest, bindings, defaults, names, starts, counts, anats);
        }

        void reset() {
            for (int i = 0; i < pose.length; i++) System.arraycopy(defaults[i], 0, pose[i], 0, 9);
        }

        List<StruggleClearance.ArmBox> arms(float ws, SqueezeDeform.State st) {
            float hwB = bodyHalfW * ws / 16f, hhB = bodyHalfH * ws / 16f, hdB = bodyHalfD * ws / 16f;
            float p = st.mode() == SqueezeDeform.Mode.GRIP ? st.gripTotal() : st.clampTotal();
            var off = HandArmMath.heldBodyOffset(hwB, hhB, 0f, ws, false, false);
            var c = new HandArmMath.Vec(off.x(), off.y(), -off.forward());
            var list = HandArmMath.firstPersonInFrame(HandArmMath.Mode.SQUEEZE, ws, false, c,
                    new HandArmMath.Vec(1f, 0f, 0f), new HandArmMath.Vec(0f, 1f, 0f), new HandArmMath.Vec(0f, 0f, -1f),
                    hwB, hhB, hdB, p, HandArmMath.ARM_HALF, HandArmMath.ARM_HALF);
            float invS = 16f / ws;
            var out = new ArrayList<StruggleClearance.ArmBox>(list.size());
            for (var a : list) {
                var b = a.basis();
                var orig = new Vector3f(-(a.pivotX() - c.x()) * invS, (a.pivotY() - c.y()) * invS + bodyCenterY, -(a.pivotZ() - c.z()) * invS);
                var mat = new Matrix3f(-b.x().x(), b.x().y(), -b.x().z(), -b.y().x(), b.y().y(), -b.y().z(), -b.z().x(), b.z().y(), -b.z().z());
                out.add(new StruggleClearance.ArmBox(orig, mat, HandArmMath.ARM_HALF * invS, HandArmMath.ARM_TIP_BLOCKS * invS, HandArmMath.ARM_HALF * invS));
            }
            return out;
        }
    }

    @Test void controlledAppendagesStayClearLivelyAndContinuousAcrossAllPressures() throws IOException {
        Path assets = assetsDir();
        var fitAll = JsonParser.parseString(Files.readString(assets.resolve("yukkuri_presentation/placement_fit.json")))
                .getAsJsonObject().getAsJsonObject("models");
        var revAll = JsonParser.parseString(Files.readString(assets.resolve("yukkuri_presentation/motion_corrections.json")))
                .getAsJsonObject().getAsJsonObject("models");
        var motion = SqueezeStruggle.fromSync(1.0f, SqueezeStruggle.FLAG_GRIT_TEETH);
        float[] pressures = {-0.3f, 0f, 0.25f, 0.5f, 0.75f, 1.0f, 1.08f};
        var tmp = new Vector3f();
        var sk = new Vector3f();
        var restP = new Vector3f();
        var bodyRest = new Matrix4f();
        var bodyRestInv = new Matrix4f();
        for (var c : CASES) {
            var rig = new RigFixture(assets, fitAll, revAll, c.model);
            var mode = SqueezeDeform.modeFor(c.worldScale);
            rig.reset();
            rig.composer.world(rig.pose, rig.world, -1, 1f, null);
            bodyRest.set(rig.world[rig.solver.bodyBone()]);
            // Collect exposed rest positions and depths of controlled vertices.
            int nVerts = rig.rest.length / 8;
            float[] restDepth = new float[nVerts];
            Vector3f[] restPos = new Vector3f[nVerts];
            boolean[] ctrl = new boolean[nVerts];
            for (var r : rig.partRanges) {
                for (int v = r[0]; v < r[0] + r[1]; v++) {
                    if (!rig.solver.controls(rig.bindings[v].first()) && !rig.solver.controls(rig.bindings[v].second())) continue;
                    ctrl[v] = true;
                    Skin.base(v, tmp, sk, rig.rest, rig.bindings, rig.world, null, 0f, null, rig.noFeat, rig.noFeatM);
                    restPos[v] = new Vector3f(tmp);
                    restDepth[v] = rig.sdf.depthIfInside(tmp.x, tmp.y, tmp.z);
                }
            }

            float maxSkinNew = 0f, maxArmNew = 0f, maxExc = 0f;
            String worstSkin = "", worstArm = "";
            for (float pVal : pressures) {
                var st = new SqueezeDeform.State(mode, pVal, 0f, 0f);
                var arms = rig.arms(c.worldScale, st);
                for (int tick = 0; tick <= 40; tick++) {
                    float sec = tick * 0.05f;
                    rig.reset();
                    rig.solver.apply(rig.pose, rig.world, rig.composer, sec, motion, st, rig.frame, arms);
                    bodyRestInv.set(bodyRest).mul(new Matrix4f(rig.world[rig.solver.bodyBone()]).invert());
                    for (int pi = 0; pi < rig.partRanges.size(); pi++) {
                        var r = rig.partRanges.get(pi);
                        for (int v = r[0]; v < r[0] + r[1]; v++) {
                            if (!ctrl[v] || restDepth[v] > 0.05f) continue;
                            Skin.base(v, tmp, sk, rig.rest, rig.bindings, rig.world, null, 0f, null, rig.noFeat, rig.noFeatM);
                            bodyRestInv.transformPosition(tmp, restP);
                            float sd = rig.sdf.depthIfInside(restP.x, restP.y, restP.z);
                            float sNew = Math.max(0f, sd - restDepth[v]);
                            if (sNew > maxSkinNew) {
                                maxSkinNew = sNew;
                                worstSkin = rig.partNames.get(pi) + "@p=" + pVal + ",t=" + sec;
                            }
                            if (st.active()) st.warp(rig.frame, tmp);
                            for (var obb : arms) {
                                float ad = obb.depth(tmp, 0f);
                                if (ad > maxArmNew) {
                                    maxArmNew = ad;
                                    worstArm = rig.partNames.get(pi) + "@p=" + pVal + ",t=" + sec;
                                }
                            }
                            maxExc = Math.max(maxExc, tmp.distance(restPos[v]));
                        }
                    }
                }
            }
            assertTrue(maxSkinNew <= 0.25f, c.label + " squeezed-skin penetration " + maxSkinNew + " at " + worstSkin);
            assertTrue(maxArmNew <= 0.25f, c.label + " arm penetration " + maxArmNew + " at " + worstArm);
            assertTrue(maxExc >= 4.0f, c.label + " struggle must stay lively (max tip excursion=" + maxExc + ")");

            // Smoothness sweep across pressure dp=0.01 (no snapping during grip onset/release rebound).
            Vector3f[] prev = null;
            float maxDpJump = 0f;
            for (int i = -30; i <= 108; i++) {
                float pVal = i * 0.01f;
                var st = new SqueezeDeform.State(mode, pVal, 0f, 0f);
                var arms = rig.arms(c.worldScale, st);
                rig.reset();
                rig.solver.apply(rig.pose, rig.world, rig.composer, 0.8f, motion, st, rig.frame, arms);
                Vector3f[] cur = new Vector3f[nVerts];
                for (var r : rig.partRanges) {
                    for (int v = r[0]; v < r[0] + r[1]; v++) {
                        if (!ctrl[v]) continue;
                        Skin.base(v, tmp, sk, rig.rest, rig.bindings, rig.world, null, 0f, null, rig.noFeat, rig.noFeatM);
                        if (st.active()) st.warp(rig.frame, tmp);
                        cur[v] = new Vector3f(tmp);
                        if (prev != null && prev[v] != null) maxDpJump = Math.max(maxDpJump, tmp.distance(prev[v]));
                    }
                }
                prev = cur;
            }
            assertTrue(maxDpJump <= 0.50f, c.label + " pressure-sweep snap detected: " + maxDpJump);
        }
    }

    @Test void calmAndCollapsedStatesKeepExactOriginalPoses() throws IOException {
        Path assets = assetsDir();
        var fitAll = JsonParser.parseString(Files.readString(assets.resolve("yukkuri_presentation/placement_fit.json")))
                .getAsJsonObject().getAsJsonObject("models");
        var revAll = JsonParser.parseString(Files.readString(assets.resolve("yukkuri_presentation/motion_corrections.json")))
                .getAsJsonObject().getAsJsonObject("models");
        var rig = new RigFixture(assets, fitAll, revAll, "reimu");

        // Inactive motion must leave every bone completely untouched.
        rig.reset();
        rig.solver.apply(rig.pose, rig.world, rig.composer, 0.7f, SqueezeStruggle.Motion.NONE,
                SqueezeDeform.State.NONE, rig.frame, List.of());
        for (int i = 0; i < rig.bones.length; i++) {
            assertArrayEquals(rig.defaults[i], rig.pose[i], 1e-6f, "ordinary pose modified at bone " + rig.bones[i].name);
        }

        // Collapsed/limp droop must stay on body_motion (+4 X) and root locks (+4 X, side*6 Z) only.
        rig.reset();
        rig.solver.applyCollapsed(rig.pose);
        for (int i = 0; i < rig.bones.length; i++) {
            String n = rig.bones[i].name;
            if (n.equals("body_motion")) assertEquals(rig.defaults[i][3] + 4f, rig.pose[i][3], 1e-5f);
            else if (n.equals("hand_left") || n.equals("bow_left")) {
                assertEquals(rig.defaults[i][3] + 4f, rig.pose[i][3], 1e-5f);
                assertEquals(rig.defaults[i][5] - 6f, rig.pose[i][5], 1e-5f);
            } else if (n.equals("hand_right") || n.equals("bow_right")) {
                assertEquals(rig.defaults[i][3] + 4f, rig.pose[i][3], 1e-5f);
                assertEquals(rig.defaults[i][5] + 6f, rig.pose[i][5], 1e-5f);
            } else {
                assertArrayEquals(rig.defaults[i], rig.pose[i], 1e-6f, "limp pose disturbed bone " + n);
            }
        }
    }
}

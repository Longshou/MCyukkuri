package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class SqueezeDeformTest {
    private static Vector3f warp(SqueezeDeform.Mode mode, float p, float x, float y, float z) {
        return SqueezeDeform.warp(mode, p, SqueezeDeform.Frame.STANDARD, new Vector3f(x, y, z));
    }

    @Test void modeSwitchesAtSketchThreshold() {
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.15));
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.26));
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.419));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(0.42));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(0.58));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(1.0));
    }

    @Test void gripMatchesAffineSquashAndStretch() {
        // Young body: pressed from above and below, bulging out sideways and slightly front/back.
        var zero = warp(SqueezeDeform.Mode.GRIP, 0f, 6.4f, 4.8f, 3.0f);
        assertEquals(6.4f, zero.x, 1e-5f);
        assertEquals(4.8f, zero.y, 1e-5f);
        assertEquals(3.0f, zero.z, 1e-5f);

        var side = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 4.8f, 0f);
        assertEquals(6.4f * 1.45f, side.x, 1e-4f);
        assertEquals(4.8f, side.y, 1e-5f);

        var top = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * (1f - 0.42f), top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * (1f - 0.42f), bottom.y, 1e-4f);
        assertTrue(top.y < 9.6f && bottom.y > 0f);

        var front = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.16f, front.z, 1e-4f);
    }

    @Test void clampMatchesAffineSquashAndStretch() {
        // Half-grown / grown body: pressed from left and right, bulging above, below and slightly front/back.
        var right = warp(SqueezeDeform.Mode.CLAMP, 1f, 6.4f, 4.8f, 0f);
        var left = warp(SqueezeDeform.Mode.CLAMP, 1f, -6.4f, 4.8f, 0f);
        assertEquals(6.4f * (1f - 0.38f), right.x, 1e-4f);
        assertEquals(-6.4f * (1f - 0.38f), left.x, 1e-4f);

        var top = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * 1.30f, top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * 1.30f, bottom.y, 1e-4f);

        var front = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.18f, front.z, 1e-4f);

        // Continuous monotonicity across pressure [0, 1].
        float prevX = 6.4f;
        for (int i = 1; i <= 10; i++) {
            float curX = warp(SqueezeDeform.Mode.CLAMP, i * 0.1f, 6.4f, 4.8f, 0f).x;
            assertTrue(curX < prevX, "clamp width must decrease monotonically with pressure");
            prevX = curX;
        }
    }

    @Test void all24ModelsKeepHairClearAcrossBothModesAndAllSteps() throws IOException {
        Path dir = Path.of("src/main/resources/assets/mcyukkuri/yukkuri");
        if (!Files.isDirectory(dir)) {
            Path cur = Path.of("").toAbsolutePath();
            while (cur != null && !Files.isDirectory(cur.resolve("src/main/resources/assets/mcyukkuri/yukkuri"))) {
                cur = cur.getParent();
            }
            assertNotNull(cur, "Could not locate yukkuri model directory");
            dir = cur.resolve("src/main/resources/assets/mcyukkuri/yukkuri");
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.toString().endsWith(".json") && !p.getFileName().toString().equals("badge_mounts.json"))
                    .sorted().toList();
        }
        assertEquals(24, files.size(), "expected all 24 yukkuri model json files");

        float[] steps = {-0.3f, 0.0f, 0.25f, 0.5f, 0.75f, 1.0f, 1.08f};
        for (Path file : files) {
            var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            var vertsArr = root.getAsJsonArray("vertices");
            float[] verts = new float[vertsArr.size()];
            for (int i = 0; i < verts.length; i++) verts[i] = vertsArr.get(i).getAsFloat();

            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            List<float[]> skinTris = new ArrayList<>();
            List<float[]> hairTris = new ArrayList<>();
            for (var el : root.getAsJsonArray("parts")) {
                var p = el.getAsJsonObject();
                String name = p.get("name").getAsString();
                if (p.has("anatomy") && !p.get("anatomy").getAsString().isEmpty()) continue;
                int start = p.get("start").getAsInt();
                int count = p.get("count").getAsInt();
                boolean isBody = name.contains("body_surface");
                boolean isHair = !isBody && !name.startsWith("face_") && !name.contains("puff")
                        && (name.contains("hair") || name.contains("bang") || name.contains("braid")
                        || name.contains("side_lock") || name.contains("back_lock") || name.contains("cap"));
                if (!isBody && !isHair) continue;
                for (int i = start; i < start + count; i += 3) {
                    int k0 = i * 8, k1 = (i + 1) * 8, k2 = (i + 2) * 8;
                    float[] tri = {
                            verts[k0], verts[k0 + 1], verts[k0 + 2],
                            verts[k1], verts[k1 + 1], verts[k1 + 2],
                            verts[k2], verts[k2 + 1], verts[k2 + 2]
                    };
                    if (isBody) {
                        for (int j = 0; j < 9; j += 3) {
                            minX = Math.min(minX, tri[j]);
                            maxX = Math.max(maxX, tri[j]);
                            maxY = Math.max(maxY, tri[j + 1]);
                        }
                        skinTris.add(tri);
                    } else {
                        hairTris.add(tri);
                    }
                }
            }
            assertFalse(skinTris.isEmpty(), file.getFileName() + " must have body_surface triangles");
            var frame = new SqueezeDeform.Frame(Math.max(Math.abs(minX), Math.abs(maxX)), maxY * 0.5f);

            // Sample front skin vertices + triangle chords covered along -Z by a hair triangle at rest.
            record Covered(float[] skinPt, float[] hairTri, float u, float v) {}
            List<Covered> covered = new ArrayList<>();
            float[][] barys = {{1, 0}, {0, 1}, {0, 0}, {0.5f, 0.5f}, {0.5f, 0}, {0, 0.5f}, {1f / 3f, 1f / 3f}};
            for (var sTri : skinTris) {
                float nz = (sTri[4] - sTri[1]) * (sTri[8] - sTri[2]) - (sTri[5] - sTri[2]) * (sTri[7] - sTri[1]);
                // Keep only front-facing skin triangles (cross product z component < 0 in model space).
                if (nz >= 0f) continue;
                for (var b : barys) {
                    float w = 1f - b[0] - b[1];
                    float px = sTri[0] * w + sTri[3] * b[0] + sTri[6] * b[1];
                    float py = sTri[1] * w + sTri[4] * b[0] + sTri[7] * b[1];
                    float pz = sTri[2] * w + sTri[5] * b[0] + sTri[8] * b[1];
                    for (var hTri : hairTris) {
                        float ax = hTri[0], ay = hTri[1], az = hTri[2];
                        float bx = hTri[3], by = hTri[4], bz = hTri[5];
                        float cx = hTri[6], cy = hTri[7], cz = hTri[8];
                        float det = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
                        if (Math.abs(det) < 1e-6f) continue;
                        float u = ((px - ax) * (cy - ay) - (py - ay) * (cx - ax)) / det;
                        float v = ((bx - ax) * (py - ay) - (by - ay) * (px - ax)) / det;
                        if (u < 0f || v < 0f || u + v > 1f) continue;
                        float hz = az * (1f - u - v) + bz * u + cz * v;
                        float gap = pz - hz;
                        // Only pairs where hair sits strictly in front of skin within shell range (avoids back hair).
                        if (gap > 1e-4f && gap < 4.0f) {
                            covered.add(new Covered(new float[]{px, py, pz}, hTri, u, v));
                        }
                    }
                }
            }
            var states = List.of(
                    new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, -0.3f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 0.5f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.0f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.08f, 0.55f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, -0.3f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 0.5f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.0f, 0f, 0f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.08f, 0f, 0.55f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.08f, 0.45f, 0.45f),
                    new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, -0.3f, 0.55f, 0.55f)
            );
            for (var state : states) {
                var origin = state.warp(frame, new Vector3f(0f, frame.halfHeight(), 0f));
                var unit = state.warp(frame, new Vector3f(1f, frame.halfHeight() + 1f, 1f));
                assertTrue(unit.x > origin.x && unit.y > origin.y && unit.z > origin.z,
                        "axis factor must stay strictly positive for " + state);
                var sp = new Vector3f();
                var h0 = new Vector3f();
                var h1 = new Vector3f();
                var h2 = new Vector3f();
                for (var c : covered) {
                    state.warp(frame, sp.set(c.skinPt[0], c.skinPt[1], c.skinPt[2]));
                    state.warp(frame, h0.set(c.hairTri[0], c.hairTri[1], c.hairTri[2]));
                    state.warp(frame, h1.set(c.hairTri[3], c.hairTri[4], c.hairTri[5]));
                    state.warp(frame, h2.set(c.hairTri[6], c.hairTri[7], c.hairTri[8]));
                    float w = 1f - c.u - c.v;
                    float hz = h0.z * w + h1.z * c.u + h2.z * c.v;
                    assertTrue(sp.z > hz, file.getFileName() + " skin pierced hair under " + state
                            + " skinZ=" + sp.z + " hairZ=" + hz);
                }
            }
            for (var mode : SqueezeDeform.Mode.values()) {
                for (float p : steps) {
                    var st = new SqueezeDeform.State(mode, p, 0f, 0f);
                    assertTrue(st.scaleX() > 0f && st.scaleY() > 0f && st.scaleZ() > 0f);
                }
            }
        }
    }

    @Test void customFrameScalesProportionallyForHouseAndBeanBodies() {
        var house = new SqueezeDeform.Frame(2.16f, 1.91f);
        var stdSide = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 4.8f, 0f);
        var houseSide = SqueezeDeform.warp(SqueezeDeform.Mode.GRIP, 1f, house, new Vector3f(2.16f, 1.91f, 0f));
        assertEquals(stdSide.x / 6.4f, houseSide.x / 2.16f, 1e-4f);
        assertEquals(1.91f, houseSide.y, 1e-4f);

        var bean = new SqueezeDeform.Frame(4.45f, 6.57f);
        var stdTop = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 9.6f, 0f);
        var beanTop = SqueezeDeform.warp(SqueezeDeform.Mode.CLAMP, 1f, bean, new Vector3f(0f, 13.14f, 0f));
        assertEquals((stdTop.y - 4.8f) / 4.8f, (beanTop.y - 6.57f) / 6.57f, 1e-4f);
    }

    @Test void springOvershootsOnReleaseLeavesDentAndSettlesCleanly() {
        var spring = new SqueezeDeform.Spring();
        assertTrue(spring.settled());
        assertEquals(0f, spring.pressure(), 1e-6f);

        float peakHold = 0f;
        for (int i = 0; i < 60; i++) {
            spring.step(1f / 30f, 1f);
            peakHold = Math.max(peakHold, spring.pressure());
        }
        assertTrue(peakHold > 1.0f && peakHold <= 1.08f, "hold should reach slight overshoot: " + peakHold);
        assertTrue(spring.dent() > 0.08f, "held squeeze should build lingering dent");

        // Release: underdamped spring rebounds sharply below zero before relaxing through the dent back to zero.
        float minRebound = 1f;
        for (int i = 0; i < 45; i++) {
            spring.step(1f / 30f, 0f);
            minRebound = Math.min(minRebound, spring.rawX());
        }
        assertTrue(minRebound < -0.15f, "release should overshoot negative: " + minRebound);

        for (int i = 0; i < 600; i++) spring.step(1f / 30f, 0f);
        assertTrue(spring.settled(), "spring should settle cleanly to rest");
        assertEquals(0f, spring.pressure(), 1e-6f);
    }

    @Test void contactHelpersNeverAllowSkinToPierceArm() {
        for (float p : new float[]{-0.3f, -0.1f, 0f, 0.25f, 0.5f, 0.8f, 1f, 1.08f}) {
            float halfW = 0.375f, halfH = 0.325f, armHalf = 0.125f;
            float outer = SqueezeDeform.clampContactHalfWidth(p, halfW, halfH, armHalf);
            float scaleX = halfW / SqueezeDeform.REF_W;
            float scaleY = halfH / SqueezeDeform.REF_CY;
            for (int i = -10; i <= 10; i++) {
                float dy = (armHalf * i / 10f) / scaleY;
                float skinX = SqueezeDeform.warp(SqueezeDeform.Mode.CLAMP, p, SqueezeDeform.Frame.STANDARD,
                        new Vector3f(SqueezeDeform.REF_W, SqueezeDeform.REF_CY + dy, 0f)).x * scaleX;
                assertTrue(outer + 1e-4f >= skinX,
                        "clamped skin pierced arm at p=" + p + " dy=" + dy + " skinX=" + skinX + " outer=" + outer);
            }
            float bottom = SqueezeDeform.gripBottomOffsetY(p, halfH);
            float skinBottom = (SqueezeDeform.warp(SqueezeDeform.Mode.GRIP, p, SqueezeDeform.Frame.STANDARD,
                    new Vector3f(0f, 0f, 0f)).y - SqueezeDeform.REF_CY) * scaleY;
            assertEquals(skinBottom, bottom, 1e-4f);
        }
    }
}

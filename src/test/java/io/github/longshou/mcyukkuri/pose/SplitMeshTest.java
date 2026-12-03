package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pure unit tests for {@link SplitMesh}: plane clipping, area/attribute conservation, ear-clipping caps, contact hull, and all 24 runtime models. */
class SplitMeshTest {
    private static final String[] ALL_MODELS = {
            "alice", "chen", "chen_longtail", "chen_roundtail", "flandre",
            "house_marisa", "house_reimu", "marisa", "marisa_bean", "marisa_face",
            "marisa_kotatsu", "marisa_sparse", "marisa_tsumuri", "myon", "myon_redeye",
            "patchouli", "reimu", "reimu_bean", "reimu_deibu", "reimu_face",
            "reimu_sparse", "reimu_wasa", "reimu_wasa_deibu", "remilia"
    };

    private static final int F = SplitMesh.FLOATS_PER_VERTEX;
    private static final int I = SplitMesh.INTS_PER_VERTEX;

    private static float[] makeQuadTrack(float[][] quads) {
        float[] f = new float[quads.length * 4 * F];
        for (int q = 0; q < quads.length; q++) {
            System.arraycopy(quads[q], 0, f, q * 4 * F, 4 * F);
        }
        return f;
    }

    private static int[] makeInts(int vertexCount, int rgba, int light, int overlay) {
        int[] in = new int[vertexCount * I];
        for (int v = 0; v < vertexCount; v++) {
            in[v * I] = rgba;
            in[v * I + 1] = light;
            in[v * I + 2] = overlay;
        }
        return in;
    }

    private static float[] quad(float x0, float y0, float z0, float x1, float y1, float z1,
                                float x2, float y2, float z2, float x3, float y3, float z3,
                                float nx, float ny, float nz) {
        return new float[]{
                x0, y0, z0, 0, 0, nx, ny, nz,
                x1, y1, z1, 1, 0, nx, ny, nz,
                x2, y2, z2, 1, 1, nx, ny, nz,
                x3, y3, z3, 0, 1, nx, ny, nz
        };
    }

    private static double trackArea(float[] f, int vertexCount) {
        double sum = 0;
        for (int q = 0; q < vertexCount / 4; q++) {
            int b = q * 4;
            sum += triArea(f, b, b + 1, b + 2);
            sum += triArea(f, b, b + 2, b + 3);
        }
        return sum;
    }

    private static double triArea(float[] f, int a, int b, int c) {
        int fa = a * F, fb = b * F, fc = c * F;
        double abx = f[fb] - f[fa], aby = f[fb + 1] - f[fa + 1], abz = f[fb + 2] - f[fa + 2];
        double acx = f[fc] - f[fa], acy = f[fc + 1] - f[fa + 1], acz = f[fc + 2] - f[fa + 2];
        double nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
        return 0.5 * Math.sqrt(nx * nx + ny * ny + nz * nz);
    }

    private static float[] buildUnitBox(float x0, float x1, float y0, float y1, float z0, float z1) {
        return makeQuadTrack(new float[][]{
                quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0), // -X
                quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1,  1, 0, 0), // +X
                quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1,  0,-1, 0), // -Y
                quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0,  0, 1, 0), // +Y
                quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,  0, 0,-1), // -Z
                quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,  0, 0, 1), // +Z
        });
    }

    @Test
    void unitBoxSplitsCleanlyWithExactAreaAndClosedCaps() {
        // Box [-0.4, +0.4] x [0.0, 0.6] x [-0.3, +0.3] split at x = 0.0
        float[] box = buildUnitBox(-0.4f, 0.4f, 0.0f, 0.6f, -0.3f, 0.3f);
        int verts = box.length / F;
        int[] ints = makeInts(verts, 0xFFFFFFFF, 0x00ABCDEF, 0x00123456);

        var clipped = SplitMesh.clipTrack(box, ints, verts, 0f);
        assertTrue(clipped.left().vertexCount() > 0);
        assertTrue(clipped.right().vertexCount() > 0);

        // Every left vertex has x <= 0, every right vertex has x >= 0
        for (int v = 0; v < clipped.left().vertexCount(); v++) {
            assertTrue(clipped.left().floats()[v * F] <= 1e-5f, "Left vertex crossed plane");
        }
        for (int v = 0; v < clipped.right().vertexCount(); v++) {
            assertTrue(clipped.right().floats()[v * F] >= -1e-5f, "Right vertex crossed plane");
        }

        // Exact surface area conservation: area(left) + area(right) == area(original)
        double origArea = trackArea(box, verts);
        double leftArea = trackArea(clipped.left().floats(), clipped.left().vertexCount());
        double rightArea = trackArea(clipped.right().floats(), clipped.right().vertexCount());
        assertEquals(origArea * 0.5, leftArea, 1e-4);
        assertEquals(origArea * 0.5, rightArea, 1e-4);
        assertEquals(origArea, leftArea + rightArea, 1e-4);

        // Cross-section cap covers exact 0.6 x 0.6 = 0.36 rectangle (rim + filling annulus + halved central core)
        var body = SplitMesh.buildBodySplit(box, verts, 0f);
        double expectedCapArea = 0.6 * 0.6;
        double leftCoreArea = trackArea(body.leftCap().core(), body.leftCap().coreVertices());
        double rightCoreArea = trackArea(body.rightCap().core(), body.rightCap().coreVertices());
        assertTrue(leftCoreArea > 0.01 && leftCoreArea < expectedCapArea * 0.25, "Expected visible central core disc, got " + leftCoreArea);
        assertEquals(leftCoreArea, rightCoreArea, 1e-4);
        double leftCapArea = trackArea(body.leftCap().rim(), body.leftCap().rimVertices())
                + trackArea(body.leftCap().interior(), body.leftCap().interiorVertices())
                + leftCoreArea;
        double rightCapArea = trackArea(body.rightCap().rim(), body.rightCap().rimVertices())
                + trackArea(body.rightCap().interior(), body.rightCap().interiorVertices())
                + rightCoreArea;
        assertEquals(expectedCapArea, leftCapArea, 1e-4);
        assertEquals(expectedCapArea, rightCapArea, 1e-4);
        assertTrue(body.leftCap().wallVertices() > 0);
        assertTrue(body.rightCap().wallVertices() > 0);

        // Normals on caps (interior annulus + core disc) face outward: LEFT (+1,0,0), RIGHT (-1,0,0)
        for (int v = 0; v < body.leftCap().interiorVertices(); v++) {
            assertEquals(1f, body.leftCap().interior()[v * F + 5], 1e-5f);
        }
        for (int v = 0; v < body.leftCap().coreVertices(); v++) {
            assertEquals(1f, body.leftCap().core()[v * F + 5], 1e-5f);
        }
        for (int v = 0; v < body.rightCap().interiorVertices(); v++) {
            assertEquals(-1f, body.rightCap().interior()[v * F + 5], 1e-5f);
        }
        for (int v = 0; v < body.rightCap().coreVertices(); v++) {
            assertEquals(-1f, body.rightCap().core()[v * F + 5], 1e-5f);
        }
    }

    @Test
    void straddlingTriangleInterpolatesUvColorAndNormal() {
        // One degenerate-quad triangle spanning x = -1..+1 with distinct UV and color per corner
        float[] f = new float[]{
                -1f, 0f, 0f, 0.0f, 0.0f, 0f, 1f, 0f,
                 1f, 0f, 0f, 1.0f, 0.0f, 0f, 1f, 0f,
                 1f, 2f, 0f, 1.0f, 1.0f, 0f, 1f, 0f,
                 1f, 2f, 0f, 1.0f, 1.0f, 0f, 1f, 0f
        };
        int[] in = new int[]{
                0x000000FF, 10, 20,
                0xFF0000FF, 10, 20,
                0xFF00FFFF, 10, 20,
                0xFF00FFFF, 10, 20
        };
        var clipped = SplitMesh.clipTrack(f, in, 4, 0f);
        // Left side gets triangle (-1,0), (0,0), (0,1) -> area 0.5; Right gets quad -> area 1.5
        assertEquals(0.5, trackArea(clipped.left().floats(), clipped.left().vertexCount()), 1e-5);
        assertEquals(1.5, trackArea(clipped.right().floats(), clipped.right().vertexCount()), 1e-5);

        // Verify cut vertex at (0, 1, 0) has u = 0.5, v = 0.5, red ~ 128
        boolean foundCut = false;
        float[] lf = clipped.left().floats();
        int[] li = clipped.left().ints();
        for (int v = 0; v < clipped.left().vertexCount(); v++) {
            if (Math.abs(lf[v * F]) < 1e-5f && Math.abs(lf[v * F + 1] - 1f) < 1e-5f) {
                foundCut = true;
                assertEquals(0.5f, lf[v * F + 3], 1e-4f);
                assertEquals(0.5f, lf[v * F + 4], 1e-4f);
                int red = (li[v * I] >>> 24) & 255;
                assertTrue(red >= 127 && red <= 128, "Expected midpoint red ~128, got " + red);
            }
        }
        assertTrue(foundCut, "Expected interpolated cut vertex at (0, 1, 0)");
    }

    @Test
    void earClippingTriangulatesConcaveLShapeExactArea() {
        // L-shaped polygon in (y, z) CCW: outer 2x2 minus top-right 1x1 -> area = 3.0
        float[] yz = {0, 0,  2, 0,  2, 1,  1, 1,  1, 2,  0, 2};
        assertEquals(3f, SplitMesh.signedAreaYZ(yz), 1e-5f);
        int[] tris = SplitMesh.triangulateCCW(yz);
        assertEquals((6 - 2) * 3, tris.length);
        double area = 0;
        for (int t = 0; t < tris.length; t += 3) {
            int a = tris[t], b = tris[t + 1], c = tris[t + 2];
            double cross = (yz[b * 2] - yz[a * 2]) * (yz[c * 2 + 1] - yz[a * 2 + 1])
                    - (yz[b * 2 + 1] - yz[a * 2 + 1]) * (yz[c * 2] - yz[a * 2]);
            assertTrue(cross > 0, "Each triangle must be strictly CCW");
            area += 0.5 * cross;
        }
        assertEquals(3.0, area, 1e-5);

        // Also test annulus triangulation with a central hole inside the concave L-shape
        float[] hole = {0.25f, 0.25f,  0.75f, 0.25f,  0.75f, 0.75f,  0.25f, 0.75f};
        var annulus = SplitMesh.triangulateWithHoleCCW(yz, hole);
        assertNotNull(annulus);
        double annulusArea = 0;
        float[] pts = annulus.pts();
        int[] atris = annulus.tris();
        for (int t = 0; t < atris.length; t += 3) {
            int a = atris[t], b = atris[t + 1], c = atris[t + 2];
            double cross = (pts[b * 2] - pts[a * 2]) * (pts[c * 2 + 1] - pts[a * 2 + 1])
                    - (pts[b * 2 + 1] - pts[a * 2 + 1]) * (pts[c * 2] - pts[a * 2]);
            assertTrue(cross > 0, "Each annulus triangle must be strictly CCW");
            annulusArea += 0.5 * cross;
        }
        assertEquals(3.0 - 0.25, annulusArea, 1e-5);
    }

    @Test
    void contactHullGroundsRolledHalvesWithoutFloatingOrSinking() {
        float[] box = buildUnitBox(-0.4f, 0.4f, 0.0f, 0.6f, -0.3f, 0.3f);
        var body = SplitMesh.buildBodySplit(box, box.length / F, 0f);
        // At 0 degrees, minY == 0
        var c0 = SplitMesh.contactAtRoll(body.leftHullXY(), 0f, 0f);
        assertEquals(0f, c0.minY(), 1e-5f);
        // At +32 degrees (LEFT outward roll), lowest point is (-0.4, 0) rotated -> ry = -0.4 * sin(32 deg)
        var c32 = SplitMesh.contactAtRoll(body.leftHullXY(), 0f, 32f);
        float expectedMinY = -0.4f * (float) Math.sin(Math.toRadians(32.0));
        float expectedContactX = -0.4f * (float) Math.cos(Math.toRadians(32.0));
        assertEquals(expectedMinY, c32.minY(), 1e-4f);
        assertEquals(expectedContactX, c32.contactX(), 1e-4f);
        // Symmetry: RIGHT at -32 deg has same minY and negated contactX
        var r32 = SplitMesh.contactAtRoll(body.rightHullXY(), 0f, -32f);
        assertEquals(expectedMinY, r32.minY(), 1e-4f);
        assertEquals(-expectedContactX, r32.contactX(), 1e-4f);
    }

    @Test
    void smoothstepEndpointsAndMonotonicity() {
        assertEquals(0f, SplitMesh.smoothstep(-0.5f), 1e-6f);
        assertEquals(0f, SplitMesh.smoothstep(0f), 1e-6f);
        assertEquals(0.5f, SplitMesh.smoothstep(0.5f), 1e-6f);
        assertEquals(1f, SplitMesh.smoothstep(1f), 1e-6f);
        assertEquals(1f, SplitMesh.smoothstep(1.5f), 1e-6f);
        float prev = 0f;
        for (int i = 1; i <= 20; i++) {
            float cur = SplitMesh.smoothstep(i / 20f);
            assertTrue(cur >= prev);
            prev = cur;
        }
    }

    @Test
    void all24RuntimeModelsSplitWithValidCapsAndContactHulls() throws IOException {
        for (String id : ALL_MODELS) {
            JsonObject data;
            try (var in = SplitMeshTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
                assertNotNull(in, "Missing model: " + id);
                data = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            }
            float[] rest = Rig.floats(data.getAsJsonArray("vertices"));
            // Collect body_surface triangles in block units (degenerate quad format)
            var parts = data.getAsJsonArray("parts");
            int bodyTris = 0;
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            for (var raw : parts) {
                var p = raw.getAsJsonObject();
                String name = p.get("name").getAsString();
                if (!LeashRing.bodySurface(name)) continue;
                int start = p.get("start").getAsInt(), count = p.get("count").getAsInt();
                bodyTris += count / 3;
                for (int v = start; v < start + count; v++) {
                    float x = rest[v * 8] / 16f;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                }
            }
            assertTrue(bodyTris > 0, id + " has no bodySurface triangles");
            float planeX = (minX + maxX) * 0.5f;
            float[] floats = new float[bodyTris * 4 * F];
            int[] ints = makeInts(bodyTris * 4, 0xFFFFFFFF, 0, 0);
            int q = 0;
            for (var raw : parts) {
                var p = raw.getAsJsonObject();
                if (!LeashRing.bodySurface(p.get("name").getAsString())) continue;
                int start = p.get("start").getAsInt(), count = p.get("count").getAsInt();
                for (int t = start; t < start + count; t += 3) {
                    for (int c = 0; c < 4; c++) {
                        int src = (t + Math.min(c, 2)) * 8;
                        int dst = (q * 4 + c) * F;
                        floats[dst] = rest[src] / 16f;
                        floats[dst + 1] = rest[src + 1] / 16f;
                        floats[dst + 2] = rest[src + 2] / 16f;
                        floats[dst + 3] = rest[src + 3];
                        floats[dst + 4] = rest[src + 4];
                        floats[dst + 5] = rest[src + 5];
                        floats[dst + 6] = rest[src + 6];
                        floats[dst + 7] = rest[src + 7];
                    }
                    q++;
                }
            }

            var clipped = SplitMesh.clipTrack(floats, ints, bodyTris * 4, planeX);
            assertTrue(clipped.left().vertexCount() > 0, id + " empty left half");
            assertTrue(clipped.right().vertexCount() > 0, id + " empty right half");
            double origA = trackArea(floats, bodyTris * 4);
            double splitA = trackArea(clipped.left().floats(), clipped.left().vertexCount())
                    + trackArea(clipped.right().floats(), clipped.right().vertexCount());
            assertEquals(origA, splitA, origA * 1e-4, id + " area mismatch after clip");

            var split = SplitMesh.buildBodySplit(floats, bodyTris * 4, planeX);
            assertTrue(split.leftCap().rimVertices() >= 12, id + " left rim missing");
            assertTrue(split.leftCap().interiorVertices() >= 4, id + " left interior missing");
            assertTrue(split.leftCap().coreVertices() >= 64, id + " left halved core missing");
            assertTrue(split.leftCap().wallVertices() >= 12, id + " left wall missing");
            assertTrue(split.rightCap().rimVertices() >= 12, id + " right rim missing");
            assertTrue(split.rightCap().interiorVertices() >= 4, id + " right interior missing");
            assertTrue(split.rightCap().coreVertices() >= 64, id + " right halved core missing");
            assertTrue(split.rightCap().wallVertices() >= 12, id + " right wall missing");
            double leftCapA = trackArea(split.leftCap().rim(), split.leftCap().rimVertices())
                    + trackArea(split.leftCap().interior(), split.leftCap().interiorVertices())
                    + trackArea(split.leftCap().core(), split.leftCap().coreVertices());
            double rightCapA = trackArea(split.rightCap().rim(), split.rightCap().rimVertices())
                    + trackArea(split.rightCap().interior(), split.rightCap().interiorVertices())
                    + trackArea(split.rightCap().core(), split.rightCap().coreVertices());
            assertEquals(leftCapA, rightCapA, leftCapA * 1e-4, id + " L/R cap area mismatch");

            // Verify headwear/all parts also split cleanly across the same sagittal plane
            int allTris = 0;
            for (var raw : parts) allTris += raw.getAsJsonObject().get("count").getAsInt() / 3;
            float[] allFloats = new float[allTris * 4 * F];
            int[] allInts = makeInts(allTris * 4, 0xFFFFFFFF, 0, 0);
            int aq = 0;
            for (var raw : parts) {
                var p = raw.getAsJsonObject();
                int start = p.get("start").getAsInt(), count = p.get("count").getAsInt();
                for (int t = start; t < start + count; t += 3) {
                    for (int c = 0; c < 4; c++) {
                        int src = (t + Math.min(c, 2)) * 8;
                        int dst = (aq * 4 + c) * F;
                        allFloats[dst] = rest[src] / 16f;
                        allFloats[dst + 1] = rest[src + 1] / 16f;
                        allFloats[dst + 2] = rest[src + 2] / 16f;
                        allFloats[dst + 3] = rest[src + 3];
                        allFloats[dst + 4] = rest[src + 4];
                        allFloats[dst + 5] = rest[src + 5];
                        allFloats[dst + 6] = rest[src + 6];
                        allFloats[dst + 7] = rest[src + 7];
                    }
                    aq++;
                }
            }
            var clippedAll = SplitMesh.clipTrack(allFloats, allInts, allTris * 4, planeX);
            assertTrue(clippedAll.left().vertexCount() > clipped.left().vertexCount(), id + " full split missing left hair/headwear");
            assertTrue(clippedAll.right().vertexCount() > clipped.right().vertexCount(), id + " full split missing right hair/headwear");
            double origAllA = trackArea(allFloats, allTris * 4);
            double splitAllA = trackArea(clippedAll.left().floats(), clippedAll.left().vertexCount())
                    + trackArea(clippedAll.right().floats(), clippedAll.right().vertexCount());
            assertEquals(origAllA, splitAllA, origAllA * 1e-4, id + " full body+headwear area mismatch after clip");

            // Verify rolled ground contact leaves zero body vertices below ground
            var lc = SplitMesh.contactAtRoll(split.leftHullXY(), planeX, 32f);
            double rad = Math.toRadians(32.0);
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            for (int v = 0; v < clipped.left().vertexCount(); v++) {
                float x = clipped.left().floats()[v * F];
                float y = clipped.left().floats()[v * F + 1];
                float ry = (x - planeX) * sin + y * cos - lc.minY();
                assertTrue(ry >= -1e-3f, id + " left vertex below ground: " + ry);
            }
        }
    }
}

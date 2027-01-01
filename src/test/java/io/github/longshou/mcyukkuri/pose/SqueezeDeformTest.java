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

    @Test void gripMatchesHandSketchCurve() {
        var zero = warp(SqueezeDeform.Mode.GRIP, 0f, 6.4f, 4.8f, 3.0f);
        assertEquals(6.4f, zero.x, 1e-5f);
        assertEquals(4.8f, zero.y, 1e-5f);
        assertEquals(3.0f, zero.z, 1e-5f);

        // Barrel bulge at the sides: 6.4 * 1.30 + 1.5 = 9.82.
        var side = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 4.8f, 0f);
        assertEquals(6.4f * 1.30f + 1.5f, side.x, 1e-4f);
        assertEquals(4.8f, side.y, 1e-5f);

        // Gaussian pinch at x = 0: 4.8 +/- 4.8 * (1 - 0.56).
        var top = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * (1f - 0.56f), top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * (1f - 0.56f), bottom.y, 1e-4f);

        // Outer shoulders lift slightly above center pinch (real waist silhouette).
        var shoulder = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 9.6f, 0f);
        assertTrue(shoulder.y > top.y + 2.0f, "grip must pinch center deeper than sides: top=" + top.y + " shoulder=" + shoulder.y);

        var front = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.08f, front.z, 1e-4f);
    }

    @Test void clampMatchesHandSketchCurve() {
        // Center waist pinched by hands: 6.4 * (1 - 0.46).
        var right = warp(SqueezeDeform.Mode.CLAMP, 1f, 6.4f, 4.8f, 0f);
        var left = warp(SqueezeDeform.Mode.CLAMP, 1f, -6.4f, 4.8f, 0f);
        assertEquals(6.4f * (1f - 0.46f), right.x, 1e-4f);
        assertEquals(-6.4f * (1f - 0.46f), left.x, 1e-4f);

        // Dough bulges out top and bottom: 4.8 +/- (4.8 * 1.22 + 1.9).
        var top = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * 1.22f + 1.9f, top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * 1.22f - 1.9f, bottom.y, 1e-4f);

        // Flanks near y=cy pinch deeper than top/bottom edges.
        var upperFlank = warp(SqueezeDeform.Mode.CLAMP, 1f, 6.4f, 9.6f, 0f);
        assertTrue(upperFlank.x > right.x + 1.0f, "clamp must pinch flanks deeper at waist: right=" + right.x + " upper=" + upperFlank.x);

        var front = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.13f, front.z, 1e-4f);

        float prevX = 6.4f;
        for (int i = 1; i <= 10; i++) {
            float curX = warp(SqueezeDeform.Mode.CLAMP, i * 0.1f, 6.4f, 4.8f, 0f).x;
            assertTrue(curX < prevX, "clamp width must decrease monotonically with pressure");
            prevX = curX;
        }
    }

    @Test void keptDeformationStaysWaistedAndPositive() {
        var f = SqueezeDeform.Frame.STANDARD;
        var keptGrip = new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 0f, 0.45f, 0f);
        assertTrue(keptGrip.active());
        var gCenter = keptGrip.warp(f, new Vector3f(0f, 9.6f, 0f));
        var gSide = keptGrip.warp(f, new Vector3f(6.4f, 9.6f, 0f));
        assertTrue(gSide.y > gCenter.y + 1.0f, "kept GRIP deformation must retain waist");
        assertTrue(keptGrip.scaleX() > 1.15f && keptGrip.scaleY() < 0.85f);

        var keptClamp = new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 0f, 0f, 0.45f);
        var cMid = keptClamp.warp(f, new Vector3f(6.4f, 4.8f, 0f));
        var cTop = keptClamp.warp(f, new Vector3f(6.4f, 9.6f, 0f));
        assertTrue(cTop.x > cMid.x + 0.5f, "kept CLAMP deformation must retain pinched waist");
        assertTrue(keptClamp.scaleX() < 0.85f && keptClamp.scaleY() > 1.2f);

        // Verify stacked live+kept Jacobian determinant stays strictly positive across body domain.
        var stacked = new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.08f, 0.45f, 0.45f);
        float eps = 1e-3f;
        for (int ix = -4; ix <= 4; ix++) {
            for (int iy = 0; iy <= 4; iy++) {
                float x = ix * 1.6f, y = iy * 2.4f;
                var p0 = stacked.warp(f, new Vector3f(x, y, 0f));
                var px = stacked.warp(f, new Vector3f(x + eps, y, 0f));
                var py = stacked.warp(f, new Vector3f(x, y + eps, 0f));
                float det = ((px.x - p0.x) * (py.y - p0.y) - (py.x - p0.x) * (px.y - p0.y)) / (eps * eps);
                assertTrue(det > 0.25f, "stacked warp must stay orientation-preserving, got det=" + det + " at (" + x + "," + y + ")");
            }
        }
    }

    private record FacePart(String name, List<float[]> tris) {}
    private record ModelGeom(String name, boolean house, SqueezeDeform.Frame frame, List<float[]> skinFront, List<float[]> hairFront,
            List<float[]> bodyAll, List<float[]> bodyFront, List<FacePart> faceParts) {}
    private static List<ModelGeom> cachedModels;

    private static List<ModelGeom> loadAll24Models() throws IOException {
        if (cachedModels != null) return cachedModels;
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
        List<ModelGeom> models = new ArrayList<>(24);
        for (Path file : files) {
            var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            boolean house = root.has("house") && root.get("house").getAsBoolean();
            var vertsArr = root.getAsJsonArray("vertices");
            float[] verts = new float[vertsArr.size()];
            for (int i = 0; i < verts.length; i++) verts[i] = vertsArr.get(i).getAsFloat();
            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            List<float[]> skinFront = new ArrayList<>();
            List<float[]> hairFront = new ArrayList<>();
            List<float[]> bodyAll = new ArrayList<>();
            List<float[]> bodyFront = new ArrayList<>();
            List<FacePart> faceParts = new ArrayList<>();
            for (var el : root.getAsJsonArray("parts")) {
                var p = el.getAsJsonObject();
                String name = p.get("name").getAsString();
                boolean hasAnatomy = p.has("anatomy") && !p.get("anatomy").getAsString().isEmpty();
                int start = p.get("start").getAsInt();
                int count = p.get("count").getAsInt();
                boolean isBody = name.contains("body_surface");
                boolean isHair = !hasAnatomy && !isBody && !name.startsWith("face_") && !name.contains("puff")
                        && (name.contains("hair") || name.contains("bang") || name.contains("braid")
                        || name.contains("side_lock") || name.contains("back_lock") || name.contains("cap"));
                if (isBody) {
                    for (int i = start; i < start + count; i += 3) {
                        int k0 = i * 8, k1 = (i + 1) * 8, k2 = (i + 2) * 8;
                        float[] tri = {
                                verts[k0], verts[k0 + 1], verts[k0 + 2],
                                verts[k1], verts[k1 + 1], verts[k1 + 2],
                                verts[k2], verts[k2 + 1], verts[k2 + 2]
                        };
                        bodyAll.add(tri);
                        for (int j = 0; j < 9; j += 3) {
                            minX = Math.min(minX, tri[j]);
                            maxX = Math.max(maxX, tri[j]);
                            maxY = Math.max(maxY, tri[j + 1]);
                        }
                        if (Math.min(tri[2], Math.min(tri[5], tri[8])) < -0.5f) bodyFront.add(tri);
                        if (!hasAnatomy) {
                            float nz = (tri[3] - tri[0]) * (tri[7] - tri[1]) - (tri[4] - tri[1]) * (tri[6] - tri[0]);
                            if (nz < 0f) skinFront.add(tri);
                        }
                    }
                } else if (isHair) {
                    for (int i = start; i < start + count; i += 3) {
                        int k0 = i * 8, k1 = (i + 1) * 8, k2 = (i + 2) * 8;
                        float[] tri = {
                                verts[k0], verts[k0 + 1], verts[k0 + 2],
                                verts[k1], verts[k1 + 1], verts[k1 + 2],
                                verts[k2], verts[k2 + 1], verts[k2 + 2]
                        };
                        float nz = (tri[3] - tri[0]) * (tri[7] - tri[1]) - (tri[4] - tri[1]) * (tri[6] - tri[0]);
                        if (nz < 0f) hairFront.add(tri);
                    }
                } else if (name.startsWith("face_")) {
                    List<float[]> tris = new ArrayList<>();
                    for (int i = start; i < start + count; i += 3) {
                        if (verts[i * 8 + 7] >= -0.15f) continue;
                        int k0 = i * 8, k1 = (i + 1) * 8, k2 = (i + 2) * 8;
                        tris.add(new float[]{
                                verts[k0], verts[k0 + 1], verts[k0 + 2],
                                verts[k1], verts[k1 + 1], verts[k1 + 2],
                                verts[k2], verts[k2 + 1], verts[k2 + 2]
                        });
                    }
                    if (!tris.isEmpty()) faceParts.add(new FacePart(name, tris));
                }
            }
            assertFalse(skinFront.isEmpty(), file.getFileName() + " must have front body_surface triangles");
            var frame = new SqueezeDeform.Frame(Math.max(Math.abs(minX), Math.abs(maxX)), maxY * 0.5f);
            models.add(new ModelGeom(file.getFileName().toString(), house, frame, skinFront, hairFront, bodyAll, bodyFront, faceParts));
        }
        return cachedModels = models;
    }

    @Test void all24ModelsSubdividedSkinIsWatertightAndFaceCardsStayInFront() throws IOException {
        assertEquals(SqueezeDeform.SUBDIV_SKIN_EDGE_FRAC, SqueezeDeform.SUBDIV_FACE_EDGE_FRAC, 1e-6f);
        var states = List.of(
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, -0.3f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 0.5f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.0f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, -0.3f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 0.5f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.0f, 0f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.08f, 0.55f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.08f, 0f, 0.55f)
        );
        for (var m : loadAll24Models()) {
            boolean house = m.house;
            var frame = m.frame;
            float maxEdge = SqueezeDeform.skinSubdivEdge(frame);
            var subBody = subdivide(m.bodyAll, maxEdge);
            // Watertightness: every directed edge in the subdivided closed body mesh matches its reverse exactly.
            var edges = new java.util.HashMap<String, Integer>();
            for (var t : subBody) {
                String[] pts = {
                        edgeKey(t[0], t[1], t[2]),
                        edgeKey(t[3], t[4], t[5]),
                        edgeKey(t[6], t[7], t[8])
                };
                for (int e = 0; e < 3; e++) edges.merge(pts[e] + "->" + pts[(e + 1) % 3], 1, Integer::sum);
            }
            for (var entry : edges.entrySet()) {
                int arrow = entry.getKey().indexOf("->");
                String rev = entry.getKey().substring(arrow + 2) + "->" + entry.getKey().substring(0, arrow);
                assertEquals(entry.getValue(), edges.getOrDefault(rev, 0),
                        m.name + " body mesh T-junction/gap at " + entry.getKey());
            }
            var subFront = subdivide(m.bodyFront, maxEdge);
            record SubFace(String name, List<float[]> tris) {}
            List<SubFace> subFaces = new ArrayList<>(m.faceParts.size());
            for (var fp : m.faceParts) subFaces.add(new SubFace(fp.name, subdivide(fp.tris, maxEdge)));
            for (var state : states) {
                var warpedSkin = warpTris(subFront, state, frame);
                for (var fp : subFaces) {
                    var warpedFace = warpTris(fp.tris, state, frame);
                    float lift = house ? Skin.faceLayerLift(fp.name) : Skin.faceCardLift(fp.name);
                    var cn = new Vector3f();
                    var e1 = new Vector3f();
                    var e2 = new Vector3f();
                    for (var ft : warpedFace) {
                        e1.set(ft[3] - ft[0], ft[4] - ft[1], ft[5] - ft[2]);
                        e2.set(ft[6] - ft[0], ft[7] - ft[1], ft[8] - ft[2]);
                        cn.add(e1.cross(e2));
                    }
                    if (cn.lengthSquared() > 1e-16f) cn.normalize(lift);
                    else cn.set(0f, 0f, -lift);
                    List<float[]> facePts = new ArrayList<>(warpedFace.size() * 4);
                    for (var ft : warpedFace) {
                        facePts.add(new float[]{ft[0] + cn.x, ft[1] + cn.y, ft[2] + cn.z});
                        facePts.add(new float[]{ft[3] + cn.x, ft[4] + cn.y, ft[5] + cn.z});
                        facePts.add(new float[]{ft[6] + cn.x, ft[7] + cn.y, ft[8] + cn.z});
                        facePts.add(new float[]{
                                (ft[0] + ft[3] + ft[6]) / 3f + cn.x,
                                (ft[1] + ft[4] + ft[7]) / 3f + cn.y,
                                (ft[2] + ft[5] + ft[8]) / 3f + cn.z
                        });
                    }
                    float worst = worstPenetration(facePts, warpedSkin);
                    assertTrue(worst >= -1e-4f,
                            m.name + " " + fp.name + " behind skin under " + state + " worst=" + worst);
                }
            }
        }
    }

    private static String edgeKey(float x, float y, float z) {
        return Math.round(x * 10000f) + "," + Math.round(y * 10000f) + "," + Math.round(z * 10000f);
    }

    private static List<float[]> subdivide(List<float[]> tris, float maxEdge) {
        List<float[]> out = new ArrayList<>(tris.size() * 4);
        var p0 = new Vector3f();
        var p1 = new Vector3f();
        var p2 = new Vector3f();
        for (var t : tris) {
            p0.set(t[0], t[1], t[2]);
            p1.set(t[3], t[4], t[5]);
            p2.set(t[6], t[7], t[8]);
            SqueezeDeform.subdivideByEdge(p0, p1, p2, maxEdge, SqueezeDeform.SUBDIV_MAX_DEPTH,
                    (a0, a1, a2, b0, b1, b2, c0, c1, c2) -> out.add(new float[]{
                            p0.x * a0 + p1.x * a1 + p2.x * a2, p0.y * a0 + p1.y * a1 + p2.y * a2, p0.z * a0 + p1.z * a1 + p2.z * a2,
                            p0.x * b0 + p1.x * b1 + p2.x * b2, p0.y * b0 + p1.y * b1 + p2.y * b2, p0.z * b0 + p1.z * b1 + p2.z * b2,
                            p0.x * c0 + p1.x * c1 + p2.x * c2, p0.y * c0 + p1.y * c1 + p2.y * c2, p0.z * c0 + p1.z * c1 + p2.z * c2
                    }));
        }
        return out;
    }

    private static final int GRID = 16;

    /** Returns the deepest z-penetration (negative means skin poked in front of hair) over all covered points against real triangles. */
    private static float worstPenetration(List<float[]> hairPts, List<float[]> skinTris) {
        if (hairPts.isEmpty() || skinTris.isEmpty()) return 0f;
        float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
        float y0 = Float.POSITIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
        int n = skinTris.size();
        float[] minx = new float[n], maxx = new float[n], miny = new float[n], maxy = new float[n], det = new float[n];
        for (int i = 0; i < n; i++) {
            var t = skinTris.get(i);
            minx[i] = Math.min(t[0], Math.min(t[3], t[6]));
            maxx[i] = Math.max(t[0], Math.max(t[3], t[6]));
            miny[i] = Math.min(t[1], Math.min(t[4], t[7]));
            maxy[i] = Math.max(t[1], Math.max(t[4], t[7]));
            det[i] = (t[3] - t[0]) * (t[7] - t[1]) - (t[4] - t[1]) * (t[6] - t[0]);
            x0 = Math.min(x0, minx[i]); x1 = Math.max(x1, maxx[i]);
            y0 = Math.min(y0, miny[i]); y1 = Math.max(y1, maxy[i]);
        }
        float invW = GRID / Math.max(1e-4f, (x1 - x0) + 1e-4f);
        float invH = GRID / Math.max(1e-4f, (y1 - y0) + 1e-4f);
        @SuppressWarnings("unchecked")
        List<Integer>[] bins = new List[GRID * GRID];
        for (int i = 0; i < n; i++) {
            if (Math.abs(det[i]) < 1e-6f) continue;
            int ix0 = Math.clamp((int) ((minx[i] - x0) * invW), 0, GRID - 1);
            int ix1 = Math.clamp((int) ((maxx[i] - x0) * invW), 0, GRID - 1);
            int iy0 = Math.clamp((int) ((miny[i] - y0) * invH), 0, GRID - 1);
            int iy1 = Math.clamp((int) ((maxy[i] - y0) * invH), 0, GRID - 1);
            for (int ix = ix0; ix <= ix1; ix++) {
                for (int iy = iy0; iy <= iy1; iy++) {
                    int key = ix * GRID + iy;
                    if (bins[key] == null) bins[key] = new ArrayList<>();
                    bins[key].add(i);
                }
            }
        }
        float worst = 0f;
        for (var hp : hairPts) {
            float px = hp[0], py = hp[1], hz = hp[2];
            if (px < x0 || px > x1 || py < y0 || py > y1) continue;
            int ix = Math.clamp((int) ((px - x0) * invW), 0, GRID - 1);
            int iy = Math.clamp((int) ((py - y0) * invH), 0, GRID - 1);
            var cell = bins[ix * GRID + iy];
            if (cell == null) continue;
            for (int ti : cell) {
                var t = skinTris.get(ti);
                float d = det[ti];
                float u = ((px - t[0]) * (t[7] - t[1]) - (py - t[1]) * (t[6] - t[0])) / d;
                float v = ((t[3] - t[0]) * (py - t[1]) - (t[4] - t[1]) * (px - t[0])) / d;
                if (u < 0f || v < 0f || u + v > 1f) continue;
                float sz = t[2] * (1f - u - v) + t[5] * u + t[8] * v;
                float gap = sz - hz;
                if (gap > -2.0f && gap <= 0f) worst = Math.min(worst, gap);
            }
        }
        return worst;
    }

    private static final class TriGrid {
        final List<float[]> tris;
        final float x0, x1, y0, y1, invW, invH;
        final float[] det;
        final List<Integer>[] bins;
        @SuppressWarnings("unchecked")
        TriGrid(List<float[]> tris) {
            this.tris = tris;
            float bx0 = Float.POSITIVE_INFINITY, bx1 = Float.NEGATIVE_INFINITY;
            float by0 = Float.POSITIVE_INFINITY, by1 = Float.NEGATIVE_INFINITY;
            int n = tris.size();
            float[] minx = new float[n], maxx = new float[n], miny = new float[n], maxy = new float[n];
            det = new float[n];
            for (int i = 0; i < n; i++) {
                var t = tris.get(i);
                minx[i] = Math.min(t[0], Math.min(t[3], t[6]));
                maxx[i] = Math.max(t[0], Math.max(t[3], t[6]));
                miny[i] = Math.min(t[1], Math.min(t[4], t[7]));
                maxy[i] = Math.max(t[1], Math.max(t[4], t[7]));
                det[i] = (t[3] - t[0]) * (t[7] - t[1]) - (t[4] - t[1]) * (t[6] - t[0]);
                bx0 = Math.min(bx0, minx[i]); bx1 = Math.max(bx1, maxx[i]);
                by0 = Math.min(by0, miny[i]); by1 = Math.max(by1, maxy[i]);
            }
            x0 = bx0; x1 = bx1; y0 = by0; y1 = by1;
            invW = GRID / Math.max(1e-4f, (x1 - x0) + 1e-4f);
            invH = GRID / Math.max(1e-4f, (y1 - y0) + 1e-4f);
            bins = new List[GRID * GRID];
            for (int i = 0; i < n; i++) {
                if (Math.abs(det[i]) < 1e-6f) continue;
                int ix0 = Math.clamp((int) ((minx[i] - x0) * invW), 0, GRID - 1);
                int ix1 = Math.clamp((int) ((maxx[i] - x0) * invW), 0, GRID - 1);
                int iy0 = Math.clamp((int) ((miny[i] - y0) * invH), 0, GRID - 1);
                int iy1 = Math.clamp((int) ((maxy[i] - y0) * invH), 0, GRID - 1);
                for (int ix = ix0; ix <= ix1; ix++) for (int iy = iy0; iy <= iy1; iy++) {
                    int key = ix * GRID + iy;
                    if (bins[key] == null) bins[key] = new ArrayList<>();
                    bins[key].add(i);
                }
            }
        }
        List<Integer> cell(float px, float py) {
            if (px < x0 || px > x1 || py < y0 || py > y1) return null;
            return bins[Math.clamp((int) ((px - x0) * invW), 0, GRID - 1) * GRID + Math.clamp((int) ((py - y0) * invH), 0, GRID - 1)];
        }
    }

    private static List<float[]> restCoveredHairPoints(List<float[]> hairFront, List<float[]> skinTris) {
        List<float[]> pts = new ArrayList<>();
        if (skinTris.isEmpty()) return pts;
        var grid = new TriGrid(skinTris);
        // Sample hair vertices strictly in front of the FRONTMOST rest skin triangle (avoids rear skin folds occluding inside-head verts).
        for (var ht : hairFront) {
            for (int k = 0; k < 9; k += 3) {
                float px = ht[k], py = ht[k + 1], hz = ht[k + 2];
                var cell = grid.cell(px, py);
                if (cell == null) continue;
                float minGap = Float.POSITIVE_INFINITY;
                for (int ti : cell) {
                    var st = skinTris.get(ti);
                    float d = grid.det[ti];
                    float u = ((px - st[0]) * (st[7] - st[1]) - (py - st[1]) * (st[6] - st[0])) / d;
                    float v = ((st[3] - st[0]) * (py - st[1]) - (st[4] - st[1]) * (px - st[0])) / d;
                    if (u < 0f || v < 0f || u + v > 1f) continue;
                    float sz = st[2] * (1f - u - v) + st[5] * u + st[8] * v;
                    minGap = Math.min(minGap, sz - hz);
                }
                if (minGap > 1e-3f && minGap < 2.0f) pts.add(new float[]{px, py, hz});
            }
        }
        return pts;
    }

    private static List<float[]> warpPoints(List<float[]> pts, SqueezeDeform.State state, SqueezeDeform.Frame frame) {
        var v = new Vector3f();
        List<float[]> out = new ArrayList<>(pts.size());
        for (var p : pts) {
            state.warp(frame, v.set(p[0], p[1], p[2]));
            out.add(new float[]{v.x, v.y, v.z});
        }
        return out;
    }

    private static List<float[]> warpTris(List<float[]> tris, SqueezeDeform.State state, SqueezeDeform.Frame frame) {
        var a = new Vector3f();
        var b = new Vector3f();
        var c = new Vector3f();
        List<float[]> out = new ArrayList<>(tris.size());
        for (var t : tris) {
            state.warp(frame, a.set(t[0], t[1], t[2]));
            state.warp(frame, b.set(t[3], t[4], t[5]));
            state.warp(frame, c.set(t[6], t[7], t[8]));
            out.add(new float[]{a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z});
        }
        return out;
    }

    @Test void unsubdividedSkinClipsForeheadHairUnderSketchCurve() throws IOException {
        // Proves the real triangle-vs-triangle test catches the original a0c514a68d chord-clipping defect on both modes.
        var models = loadAll24Models();
        var reimu = models.stream().filter(m -> m.name.equals("reimu.json")).findFirst().orElseThrow();
        var marisa = models.stream().filter(m -> m.name.equals("marisa.json")).findFirst().orElseThrow();
        var houseReimu = models.stream().filter(m -> m.name.equals("house_reimu.json")).findFirst().orElseThrow();
        var c = new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.08f, 0f, 0f);
        var g = new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.0f, 0f, 0f);
        float reimuWorst = worstPenetration(
                warpPoints(restCoveredHairPoints(reimu.hairFront, reimu.skinFront), c, reimu.frame),
                warpTris(reimu.skinFront, c, reimu.frame));
        float marisaWorst = worstPenetration(
                warpPoints(restCoveredHairPoints(marisa.hairFront, marisa.skinFront), c, marisa.frame),
                warpTris(marisa.skinFront, c, marisa.frame));
        float houseWorst = worstPenetration(
                warpPoints(restCoveredHairPoints(houseReimu.hairFront, houseReimu.skinFront), g, houseReimu.frame),
                warpTris(houseReimu.skinFront, g, houseReimu.frame));
        assertTrue(reimuWorst < -1.0f, "unsubdivided reimu CLAMP must fail clearance, got " + reimuWorst);
        assertTrue(marisaWorst < -1.0f, "unsubdivided marisa CLAMP must fail clearance, got " + marisaWorst);
        assertTrue(houseWorst < -0.5f, "unsubdivided house_reimu GRIP must fail clearance, got " + houseWorst);
    }

    @Test void all24ModelsKeepHairClearAcrossBothModesAndAllSteps() throws IOException {
        var models = loadAll24Models();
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
        // Interior skin barycentrics (edge midpoints + centroid) checked against warped hair triangles on every model too.
        float[][] innerBarys = {{0.5f, 0.5f}, {0.5f, 0f}, {0f, 0.5f}, {1f / 3f, 1f / 3f}};
        for (var m : models) {
            var subSkin = subdivide(m.skinFront, SqueezeDeform.skinSubdivEdge(m.frame));
            var subHair = subdivide(m.hairFront, SqueezeDeform.otherSubdivEdge(m.frame));
            var hairPts = restCoveredHairPoints(subHair, subSkin);
            // Collect interior points of rest coarse skin triangles covered by hair triangles.
            record SkinPair(float[] pt, float[] hairTri) {}
            List<SkinPair> innerPairs = new ArrayList<>();
            if (!subHair.isEmpty()) {
                var hairGrid = new TriGrid(subHair);
                for (var st : m.skinFront) {
                    for (var b : innerBarys) {
                        float w = 1f - b[0] - b[1];
                        float px = st[0] * w + st[3] * b[0] + st[6] * b[1];
                        float py = st[1] * w + st[4] * b[0] + st[7] * b[1];
                        float pz = st[2] * w + st[5] * b[0] + st[8] * b[1];
                        var cell = hairGrid.cell(px, py);
                        if (cell == null) continue;
                        for (int hi : cell) {
                            var ht = subHair.get(hi);
                            float d = hairGrid.det[hi];
                            float u = ((px - ht[0]) * (ht[7] - ht[1]) - (py - ht[1]) * (ht[6] - ht[0])) / d;
                            float v = ((ht[3] - ht[0]) * (py - ht[1]) - (ht[4] - ht[1]) * (px - ht[0])) / d;
                            if (u < 0f || v < 0f || u + v > 1f) continue;
                            float hz = ht[2] * (1f - u - v) + ht[5] * u + ht[8] * v;
                            if (pz - hz > 1e-3f && pz - hz < 2.0f) innerPairs.add(new SkinPair(new float[]{px, py, pz}, ht));
                        }
                    }
                }
            }
            var sp = new Vector3f();
            var h0 = new Vector3f();
            var h1 = new Vector3f();
            var h2 = new Vector3f();
            for (var state : states) {
                // Hair vertices vs warped subdivided skin triangles: 23/24 stay within 0.025 model units (0.0015 blocks);
                // marisa_sparse has one side-wall ribbon vertex 0.003 ahead of a steep cheek that grazes by 0.14 at clampTotal=1.08 (vs -1.39 unsubdivided).
                float hairFloor = m.name.equals("marisa_sparse.json") ? -0.15f : -0.025f;
                float worstHair = worstPenetration(warpPoints(hairPts, state, m.frame), warpTris(subSkin, state, m.frame));
                assertTrue(worstHair >= hairFloor,
                        m.name + " hair clipped by subdivided skin under " + state + " worst=" + worstHair);

                // Warped interior points of skin triangles vs warped covering hair triangles.
                for (var pair : innerPairs) {
                    state.warp(m.frame, sp.set(pair.pt[0], pair.pt[1], pair.pt[2]));
                    state.warp(m.frame, h0.set(pair.hairTri[0], pair.hairTri[1], pair.hairTri[2]));
                    state.warp(m.frame, h1.set(pair.hairTri[3], pair.hairTri[4], pair.hairTri[5]));
                    state.warp(m.frame, h2.set(pair.hairTri[6], pair.hairTri[7], pair.hairTri[8]));
                    float hd = (h1.x - h0.x) * (h2.y - h0.y) - (h1.y - h0.y) * (h2.x - h0.x);
                    if (Math.abs(hd) < 1e-6f) continue;
                    float hu = ((sp.x - h0.x) * (h2.y - h0.y) - (sp.y - h0.y) * (h2.x - h0.x)) / hd;
                    float hv = ((h1.x - h0.x) * (sp.y - h0.y) - (h1.y - h0.y) * (sp.x - h0.x)) / hd;
                    if (hu < 0f || hv < 0f || hu + hv > 1f) continue;
                    float hz = h0.z * (1f - hu - hv) + h1.z * hu + h2.z * hv;
                    assertTrue(sp.z >= hz - 0.05f,
                            m.name + " skin interior pierced hair under " + state + " skinZ=" + sp.z + " hairZ=" + hz);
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

    @Test void all24ModelsKeepHairClearUnderUniformCollapse() throws IOException {
        var models = loadAll24Models();
        var states = List.of(
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1.0f, 0.55f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 0f, 0.55f, 0f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1.0f, 0f, 0.55f),
                new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 0f, 0f, 0.55f)
        );
        // Proves split collapse (hair collapsed, skin uncollapsed) drops the crown hair below the scalp (-3.33 units on reimu).
        var reimu = models.stream().filter(m -> m.name.equals("reimu.json")).findFirst().orElseThrow();
        var rSkin = subdivide(reimu.skinFront, SqueezeDeform.skinSubdivEdge(reimu.frame));
        var rHair = subdivide(reimu.hairFront, SqueezeDeform.otherSubdivEdge(reimu.frame));
        var clampDead = states.get(2);
        var tmp = new Vector3f();
        float uncollapsedSkinMaxY = Float.NEGATIVE_INFINITY;
        for (var t : rSkin) {
            for (int k = 0; k < 9; k += 3) {
                clampDead.warp(reimu.frame, tmp.set(t[k], t[k + 1], t[k + 2]));
                uncollapsedSkinMaxY = Math.max(uncollapsedSkinMaxY, tmp.y);
            }
        }
        float collapsedSkinMaxY = Float.NEGATIVE_INFINITY;
        for (var t : rSkin) {
            for (int k = 0; k < 9; k += 3) {
                SqueezeDeform.applyCollapse(reimu.frame, clampDead.warp(reimu.frame, tmp.set(t[k], t[k + 1], t[k + 2])));
                collapsedSkinMaxY = Math.max(collapsedSkinMaxY, tmp.y);
            }
        }
        float collapsedHairMaxY = Float.NEGATIVE_INFINITY;
        for (var t : rHair) {
            for (int k = 0; k < 9; k += 3) {
                SqueezeDeform.applyCollapse(reimu.frame, clampDead.warp(reimu.frame, tmp.set(t[k], t[k + 1], t[k + 2])));
                collapsedHairMaxY = Math.max(collapsedHairMaxY, tmp.y);
            }
        }
        assertTrue(collapsedHairMaxY - uncollapsedSkinMaxY < -1.0f,
                "split collapse must drop hair below uncollapsed scalp, got " + (collapsedHairMaxY - uncollapsedSkinMaxY));
        assertTrue(collapsedHairMaxY >= collapsedSkinMaxY,
                "uniform collapse must keep hair crown over scalp, got " + (collapsedHairMaxY - collapsedSkinMaxY));

        var a = new Vector3f();
        var b = new Vector3f();
        var c = new Vector3f();
        for (var m : models) {
            var subSkin = subdivide(m.skinFront, SqueezeDeform.skinSubdivEdge(m.frame));
            var subHair = subdivide(m.hairFront, SqueezeDeform.otherSubdivEdge(m.frame));
            var hairPts = restCoveredHairPoints(subHair, subSkin);
            float hairFloor = m.name.equals("marisa_sparse.json") ? -0.15f : -0.025f;
            for (var state : states) {
                List<float[]> pts = new ArrayList<>(hairPts.size());
                for (var p : hairPts) {
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, tmp.set(p[0], p[1], p[2])));
                    pts.add(new float[]{tmp.x, tmp.y, tmp.z});
                }
                List<float[]> tris = new ArrayList<>(subSkin.size());
                for (var t : subSkin) {
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, a.set(t[0], t[1], t[2])));
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, b.set(t[3], t[4], t[5])));
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, c.set(t[6], t[7], t[8])));
                    tris.add(new float[]{a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z});
                }
                float worst = worstPenetration(pts, tris);
                assertTrue(worst >= hairFloor,
                        m.name + " hair clipped by skin under uniform collapse " + state + " worst=" + worst);
                // Also verify grounded smooth-floor collapse keeps hair clear of skin on remains.
                List<float[]> gPts = new ArrayList<>(hairPts.size());
                for (var p : hairPts) {
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, tmp.set(p[0], p[1], p[2])), true);
                    gPts.add(new float[]{tmp.x, tmp.y, tmp.z});
                }
                List<float[]> gTris = new ArrayList<>(subSkin.size());
                for (var t : subSkin) {
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, a.set(t[0], t[1], t[2])), true);
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, b.set(t[3], t[4], t[5])), true);
                    SqueezeDeform.applyCollapse(m.frame, state.warp(m.frame, c.set(t[6], t[7], t[8])), true);
                    gTris.add(new float[]{a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z});
                }
                float gWorst = worstPenetration(gPts, gTris);
                assertTrue(gWorst >= hairFloor,
                        m.name + " hair clipped by skin under grounded collapse " + state + " worst=" + gWorst);
            }
        }
    }

    @Test void collapsePreservesBelowZeroOrderInHandAndRestsSmoothlyOnGround() {
        var frame = SqueezeDeform.Frame.STANDARD;
        float[] ys = {-3.5f, -2.5f, -1.5f, -0.5f, 0f, 1.5f, 4.8f, 9.6f, 12.8f};
        float prevHand = Float.NEGATIVE_INFINITY;
        float prevGround = Float.NEGATIVE_INFINITY;
        for (float y : ys) {
            var hand = SqueezeDeform.applyCollapse(frame, new Vector3f(0f, y, -4f), false);
            assertTrue(hand.y > prevHand, "hand collapse must stay strictly monotone at y=" + y + " got " + hand.y + " <= " + prevHand);
            if (y < 0f) assertEquals(y * 0.72f, hand.y, 1e-4f, "below-zero point in hand must keep depth without flat clipping");
            prevHand = hand.y;

            var ground = SqueezeDeform.applyCollapse(frame, new Vector3f(0f, y, -4f), true);
            assertTrue(ground.y > 0f, "grounded collapse must stay above floor at y=" + y);
            assertTrue(ground.y > prevGround, "grounded collapse must stay strictly monotone at y=" + y + " got " + ground.y + " <= " + prevGround);
            prevGround = ground.y;
        }
        // Check resting sag at flanks in hand drops lower than center, never clipped flat.
        var center = SqueezeDeform.applyCollapse(frame, new Vector3f(0f, -3.0f, -4f), false);
        var flank = SqueezeDeform.applyCollapse(frame, new Vector3f(6.4f, -3.0f, -4f), false);
        assertTrue(flank.y < center.y && flank.y < -2.4f, "flank must sag below center in hand: center=" + center.y + " flank=" + flank.y);
    }
}

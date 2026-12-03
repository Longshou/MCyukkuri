package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure runtime sagittal-plane mesh clipper, closed YZ cross-section cap builder, and ground-contact hull solver
 * for F14 self-offering two-half rendering. Zero Minecraft imports; shared by {@code client/SplitHalfMesh} and unit tests.
 *
 * <p>Coordinate convention (model-block space): facing is {@code -Z}, up is {@code +Y}, anatomical LEFT is
 * {@code x <= planeX}, anatomical RIGHT is {@code x >= planeX}. Input tracks use Minecraft's 4-vertex quad layout
 * (either real quads {@code (v0,v1,v2,v3)} or degenerate-quad triangles {@code (v0,v1,v2,v2)}). Every output track
 * preserves that layout with 8 floats {@code (x,y,z,u,v,nx,ny,nz)} and 3 ints {@code (rgba,light,overlay)} per vertex.</p>
 */
public final class SplitMesh {
    public static final int FLOATS_PER_VERTEX = 8;
    public static final int INTS_PER_VERTEX = 3;
    /** Dough skin thickness as a fraction of the cross-section radius (untinted outer rim around the filling). */
    public static final float RIM_FRACTION = 0.14f;
    /** Halved central core (中枢馅) disc radius as a fraction of the body cross-section half-extent. */
    public static final float CORE_FRACTION = 0.32f;
    private static final int CORE_SEGMENTS = 16;
    private static final float CORE_UV_RADIUS = 14.5f / 32f;
    private static final float CLIP_EPS = 1e-5f;
    private static final float WELD_EPS = 2e-4f;
    private static final float WELD_CELL = WELD_EPS * 2f;

    private SplitMesh() {}

    /** One baked vertex track in 4-vertex quad layout. */
    public record Track(float[] floats, int[] ints, int vertexCount) {}

    /** Pair of clipped tracks (anatomical LEFT {@code x <= planeX}, RIGHT {@code x >= planeX}). */
    public record ClippedPair(Track left, Track right) {}

    /**
     * Baked cross-section cap meshes for one half (zero per-frame rebuild):
     * <ul>
     *   <li>{@code rim}: untinted outer dough crust ring lying on {@code x = planeX}.</li>
     *   <li>{@code wall}: unit-depth cavity wall from {@code x = 0} to {@code x = ±1} (scaled in X by recess at replay).</li>
     *   <li>{@code interior}: triangulated filling annulus around the central core lying on {@code x = planeX} (translated in X by recess at replay).</li>
     *   <li>{@code core}: halved central core (中枢馅) disc lying non-overlapping inside {@code interior} on {@code x = planeX}.</li>
     * </ul>
     * Vertex arrays store 8 floats per vertex {@code (x,y,z,u,v,nx,ny,nz)} in 4-vertex quad layout (no per-vertex color/light).
     */
    public record HalfCap(float[] rim, int rimVertices,
                          float[] wall, int wallVertices,
                          float[] interior, int interiorVertices,
                          float[] core, int coreVertices) {}

    /** Precomputed bounds, caps, and 2D lower convex contact hulls for both halves of one baked body. */
    public record BodySplit(float planeX, float centerY, float centerZ,
                            float leftHalfDepth, float rightHalfDepth,
                            float crownY,
                            float[] leftHullXY, float[] rightHullXY,
                            HalfCap leftCap, HalfCap rightCap) {}

    /** Ground-contact point of a rolled half (model-block space before horizontal separation). */
    public record Contact(float contactX, float minY) {}

    /** Smooth Hermite interpolation clamped to {@code [0, 1]}. */
    public static float smoothstep(float t) {
        float x = Math.clamp(t, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    /** Clips one baked quad/triangle track along {@code x = planeX} into LEFT ({@code x <= planeX}) and RIGHT ({@code x >= planeX}). */
    public static ClippedPair clipTrack(float[] floats, int[] ints, int vertexCount, float planeX) {
        int quads = vertexCount / 4;
        var left = new TrackBuilder(Math.max(16, vertexCount / 2));
        var right = new TrackBuilder(Math.max(16, vertexCount / 2));
        float[] polyF = new float[6 * FLOATS_PER_VERTEX];
        int[] polyI = new int[6 * INTS_PER_VERTEX];
        float[] outF = new float[6 * FLOATS_PER_VERTEX];
        int[] outI = new int[6 * INTS_PER_VERTEX];

        for (int q = 0; q < quads; q++) {
            int base = q * 4;
            clipTriangle(floats, ints, base, base + 1, base + 2, planeX, left, right, polyF, polyI, outF, outI);
            if (!samePos(floats, base + 2, base + 3)) {
                clipTriangle(floats, ints, base, base + 2, base + 3, planeX, left, right, polyF, polyI, outF, outI);
            }
        }
        return new ClippedPair(left.build(), right.build());
    }

    /**
     * Builds the sagittal cross-section caps, depth metrics, and 2D lower convex contact hulls from the watertight
     * posed {@code bodySurface} triangles (quad or degenerate-quad layout, 8 floats per vertex).
     */
    public static BodySplit buildBodySplit(float[] bodyFloats, int bodyVertexCount, float planeX) {
        int quads = bodyVertexCount / 4;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

        List<float[]> leftPts = new ArrayList<>();
        List<float[]> rightPts = new ArrayList<>();
        List<float[]> segments = new ArrayList<>();

        for (int q = 0; q < quads; q++) {
            int base = q * 4;
            accumulateBodyTri(bodyFloats, base, base + 1, base + 2, planeX, leftPts, rightPts, segments);
            if (!samePos(bodyFloats, base + 2, base + 3)) {
                accumulateBodyTri(bodyFloats, base, base + 2, base + 3, planeX, leftPts, rightPts, segments);
            }
        }
        for (int v = 0; v < bodyVertexCount; v++) {
            int f = v * FLOATS_PER_VERTEX;
            float x = bodyFloats[f], y = bodyFloats[f + 1], z = bodyFloats[f + 2];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
        if (minX > maxX) {
            minX = maxX = planeX;
            minY = maxY = 0f;
            minZ = maxZ = 0f;
        }

        List<float[]> loops = chainLoops(segments);
        HalfCap leftCap = buildCaps(loops, planeX, true, minY, maxY, minZ, maxZ);
        HalfCap rightCap = buildCaps(loops, planeX, false, minY, maxY, minZ, maxZ);

        float[] leftHull = lowerConvexHull(leftPts, planeX, minY);
        float[] rightHull = lowerConvexHull(rightPts, planeX, minY);

        float leftDepth = Math.max(0.05f, planeX - minX);
        float rightDepth = Math.max(0.05f, maxX - planeX);
        return new BodySplit(planeX, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f,
                leftDepth, rightDepth, maxY, leftHull, rightHull, leftCap, rightCap);
    }

    /** Computes the exact ground-contact point {@code (contactX, minY)} of a half rotated around {@code (centerX, 0)} by {@code rollDeg}. */
    public static Contact contactAtRoll(float[] hullXY, float centerX, float rollDeg) {
        float[] out = new float[2];
        contactAtRoll(hullXY, centerX, rollDeg, out);
        return new Contact(out[0], out[1]);
    }

    /** Zero-allocation variant writing {@code outXY[0] = contactX}, {@code outXY[1] = minY}. */
    public static void contactAtRoll(float[] hullXY, float centerX, float rollDeg, float[] outXY) {
        if (hullXY == null || hullXY.length < 2) {
            outXY[0] = centerX;
            outXY[1] = 0f;
            return;
        }
        double rad = Math.toRadians(rollDeg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);
        float bestY = Float.MAX_VALUE;
        float bestX = centerX;
        float sumX = 0f;
        int ties = 0;
        for (int i = 0; i < hullXY.length; i += 2) {
            float dx = hullXY[i] - centerX;
            float y = hullXY[i + 1];
            float rx = centerX + dx * cos - y * sin;
            float ry = dx * sin + y * cos;
            if (ry < bestY - 1e-4f) {
                bestY = ry;
                bestX = rx;
                sumX = rx;
                ties = 1;
            } else if (Math.abs(ry - bestY) <= 1e-4f) {
                sumX += rx;
                ties++;
                bestX = sumX / ties;
            }
        }
        outXY[0] = bestX;
        outXY[1] = bestY;
    }

    // ---- plane clipping ----------------------------------------------------------------------------------------------------

    private static boolean samePos(float[] f, int a, int b) {
        int fa = a * FLOATS_PER_VERTEX, fb = b * FLOATS_PER_VERTEX;
        float dx = f[fa] - f[fb], dy = f[fa + 1] - f[fb + 1], dz = f[fa + 2] - f[fb + 2];
        return dx * dx + dy * dy + dz * dz < 1e-12f;
    }

    private static void clipTriangle(float[] f, int[] in, int i0, int i1, int i2, float planeX,
                                     TrackBuilder left, TrackBuilder right,
                                     float[] polyF, int[] polyI, float[] outF, int[] outI) {
        float d0 = f[i0 * FLOATS_PER_VERTEX] - planeX;
        float d1 = f[i1 * FLOATS_PER_VERTEX] - planeX;
        float d2 = f[i2 * FLOATS_PER_VERTEX] - planeX;
        float minD = Math.min(d0, Math.min(d1, d2));
        float maxD = Math.max(d0, Math.max(d1, d2));

        // Wholly coplanar on x = planeX (e.g. inner cap faces of symmetric left/right hair or accessory boxes):
        // assign by outward normal (+X faces belong to the LEFT half, -X faces belong to the RIGHT half).
        if (maxD <= CLIP_EPS && minD >= -CLIP_EPS) {
            float nx = f[i0 * FLOATS_PER_VERTEX + 5] + f[i1 * FLOATS_PER_VERTEX + 5] + f[i2 * FLOATS_PER_VERTEX + 5];
            if (nx >= 0f) left.addTri(f, in, i0, i1, i2);
            else right.addTri(f, in, i0, i1, i2);
            return;
        }
        // Wholly left
        if (maxD <= CLIP_EPS) {
            left.addTri(f, in, i0, i1, i2);
            return;
        }
        // Wholly right
        if (minD >= -CLIP_EPS) {
            right.addTri(f, in, i0, i1, i2);
            return;
        }
        // Straddles plane: copy triangle into scratch buffer and Sutherland-Hodgman clip both sides
        copyVertex(f, in, i0, polyF, polyI, 0);
        copyVertex(f, in, i1, polyF, polyI, 1);
        copyVertex(f, in, i2, polyF, polyI, 2);
        int ln = clipPolygon(polyF, polyI, 3, planeX, true, outF, outI);
        emitPolygon(outF, outI, ln, left);
        int rn = clipPolygon(polyF, polyI, 3, planeX, false, outF, outI);
        emitPolygon(outF, outI, rn, right);
    }

    private static int clipPolygon(float[] inF, int[] inI, int count, float planeX, boolean keepLeft,
                                   float[] outF, int[] outI) {
        int out = 0;
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            float di = signedDist(inF[i * FLOATS_PER_VERTEX], planeX, keepLeft);
            float dj = signedDist(inF[j * FLOATS_PER_VERTEX], planeX, keepLeft);
            boolean iIn = di >= 0f;
            boolean jIn = dj >= 0f;
            if (iIn) {
                copyVertex(inF, inI, i, outF, outI, out++);
            }
            if (iIn != jIn) {
                float denom = di - dj;
                float t = Math.abs(denom) < 1e-12f ? 0.5f : Math.clamp(di / denom, 0f, 1f);
                lerpVertex(inF, inI, i, j, t, planeX, outF, outI, out++);
            }
        }
        return out;
    }

    private static float signedDist(float x, float planeX, boolean keepLeft) {
        return keepLeft ? (planeX - x) : (x - planeX);
    }

    private static void emitPolygon(float[] f, int[] in, int count, TrackBuilder target) {
        if (count < 3) return;
        for (int i = 1; i + 1 < count; i++) {
            if (!degenerateTri(f, 0, i, i + 1)) {
                target.addTri(f, in, 0, i, i + 1);
            }
        }
    }

    private static boolean degenerateTri(float[] f, int a, int b, int c) {
        int fa = a * FLOATS_PER_VERTEX, fb = b * FLOATS_PER_VERTEX, fc = c * FLOATS_PER_VERTEX;
        float abx = f[fb] - f[fa], aby = f[fb + 1] - f[fa + 1], abz = f[fb + 2] - f[fa + 2];
        float acx = f[fc] - f[fa], acy = f[fc + 1] - f[fa + 1], acz = f[fc + 2] - f[fa + 2];
        float nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
        return nx * nx + ny * ny + nz * nz < 1e-14f;
    }

    private static void copyVertex(float[] sf, int[] si, int sIdx, float[] df, int[] di, int dIdx) {
        System.arraycopy(sf, sIdx * FLOATS_PER_VERTEX, df, dIdx * FLOATS_PER_VERTEX, FLOATS_PER_VERTEX);
        System.arraycopy(si, sIdx * INTS_PER_VERTEX, di, dIdx * INTS_PER_VERTEX, INTS_PER_VERTEX);
    }

    private static void lerpVertex(float[] sf, int[] si, int a, int b, float t, float planeX,
                                   float[] df, int[] di, int out) {
        int fa = a * FLOATS_PER_VERTEX, fb = b * FLOATS_PER_VERTEX, fo = out * FLOATS_PER_VERTEX;
        float u = 1f - t;
        df[fo] = planeX;
        df[fo + 1] = sf[fa + 1] * u + sf[fb + 1] * t;
        df[fo + 2] = sf[fa + 2] * u + sf[fb + 2] * t;
        df[fo + 3] = sf[fa + 3] * u + sf[fb + 3] * t;
        df[fo + 4] = sf[fa + 4] * u + sf[fb + 4] * t;
        float nx = sf[fa + 5] * u + sf[fb + 5] * t;
        float ny = sf[fa + 6] * u + sf[fb + 6] * t;
        float nz = sf[fa + 7] * u + sf[fb + 7] * t;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-6f) {
            df[fo + 5] = nx / len;
            df[fo + 6] = ny / len;
            df[fo + 7] = nz / len;
        } else {
            df[fo + 5] = sf[fa + 5];
            df[fo + 6] = sf[fa + 6];
            df[fo + 7] = sf[fa + 7];
        }
        int ia = a * INTS_PER_VERTEX, ib = b * INTS_PER_VERTEX, io = out * INTS_PER_VERTEX;
        int ca = si[ia], cb = si[ib];
        int r = Math.round(((ca >>> 24) & 255) * u + ((cb >>> 24) & 255) * t);
        int g = Math.round(((ca >>> 16) & 255) * u + ((cb >>> 16) & 255) * t);
        int bl = Math.round(((ca >>> 8) & 255) * u + ((cb >>> 8) & 255) * t);
        int al = Math.round((ca & 255) * u + (cb & 255) * t);
        di[io] = (r & 255) << 24 | (g & 255) << 16 | (bl & 255) << 8 | (al & 255);
        di[io + 1] = si[ia + 1];
        di[io + 2] = si[ia + 2];
    }

    // ---- contour extraction & loop chaining --------------------------------------------------------------------------------

    private static void accumulateBodyTri(float[] f, int i0, int i1, int i2, float planeX,
                                          List<float[]> leftPts, List<float[]> rightPts, List<float[]> segments) {
        int[] idx = {i0, i1, i2};
        float[] d = new float[3];
        for (int k = 0; k < 3; k++) {
            int fk = idx[k] * FLOATS_PER_VERTEX;
            float x = f[fk], y = f[fk + 1];
            d[k] = x - planeX;
            if (d[k] <= CLIP_EPS) leftPts.add(new float[]{x, y});
            if (d[k] >= -CLIP_EPS) rightPts.add(new float[]{x, y});
        }
        // Strict symbolic split (da < 0 vs db >= 0): every shared on-plane edge is emitted by exactly one adjacent triangle.
        float c0y = 0, c0z = 0, c1y = 0, c1z = 0;
        int cross = 0;
        for (int e = 0; e < 3; e++) {
            int a = e, b = (e + 1) % 3;
            float da = d[a], db = d[b];
            if ((da < 0f && db >= 0f) || (da >= 0f && db < 0f)) {
                float frac = da / (da - db);
                int fa = idx[a] * FLOATS_PER_VERTEX, fb = idx[b] * FLOATS_PER_VERTEX;
                float y = f[fa + 1] + frac * (f[fb + 1] - f[fa + 1]);
                float z = f[fa + 2] + frac * (f[fb + 2] - f[fa + 2]);
                if (cross == 0) {
                    c0y = y; c0z = z; cross = 1;
                } else {
                    c1y = y; c1z = z; cross = 2;
                    break;
                }
            }
        }
        if (cross == 2) {
            float dy = c1y - c0y, dz = c1z - c0z;
            if (dy * dy + dz * dz > 1e-10f) {
                segments.add(new float[]{c0y, c0z, c1y, c1z});
                leftPts.add(new float[]{planeX, c0y});
                leftPts.add(new float[]{planeX, c1y});
                rightPts.add(new float[]{planeX, c0y});
                rightPts.add(new float[]{planeX, c1y});
            }
        }
    }

    private static long cellKey(int cy, int cz) {
        return ((long) cy << 32) ^ (cz & 0xFFFFFFFFL);
    }

    private static int weldVertex(float y, float z, Map<Long, List<Integer>> grid, List<float[]> coords) {
        int cy = (int) Math.floor(y / WELD_CELL);
        int cz = (int) Math.floor(z / WELD_CELL);
        float bestD2 = WELD_EPS * WELD_EPS;
        int best = -1;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                var bucket = grid.get(cellKey(cy + dy, cz + dz));
                if (bucket == null) continue;
                for (int id : bucket) {
                    float[] p = coords.get(id);
                    float d2 = (p[0] - y) * (p[0] - y) + (p[1] - z) * (p[1] - z);
                    if (d2 <= bestD2) {
                        bestD2 = d2;
                        best = id;
                    }
                }
            }
        }
        if (best >= 0) return best;
        int id = coords.size();
        coords.add(new float[]{y, z});
        grid.computeIfAbsent(cellKey(cy, cz), k -> new ArrayList<>(2)).add(id);
        return id;
    }

    private static List<float[]> chainLoops(List<float[]> segments) {
        if (segments.isEmpty()) return List.of();
        Map<Long, List<Integer>> grid = new HashMap<>();
        List<float[]> coords = new ArrayList<>();
        List<List<Integer>> adj = new ArrayList<>();

        for (var seg : segments) {
            int ia = weldVertex(seg[0], seg[1], grid, coords);
            int ib = weldVertex(seg[2], seg[3], grid, coords);
            if (ia == ib) continue;
            while (adj.size() < coords.size()) adj.add(new ArrayList<>(2));
            adj.get(ia).add(ib);
            adj.get(ib).add(ia);
        }

        int n = coords.size();
        boolean[] visited = new boolean[n];
        List<float[]> loops = new ArrayList<>();

        // Start from degree-1 nodes first (if an open chain exists), then closed degree-2 cycles.
        for (int pass = 0; pass < 2; pass++) {
            for (int start = 0; start < n; start++) {
                if (visited[start]) continue;
                var neighbors = adj.get(start);
                if (neighbors.isEmpty()) continue;
                if (pass == 0 && neighbors.size() != 1) continue;
                List<float[]> chain = new ArrayList<>();
                int cur = start;
                int prev = -1;
                while (cur >= 0 && !visited[cur]) {
                    visited[cur] = true;
                    chain.add(coords.get(cur));
                    int next = -1;
                    for (int cand : adj.get(cur)) {
                        if (cand != prev && !visited[cand]) {
                            next = cand;
                            break;
                        }
                    }
                    prev = cur;
                    cur = next;
                }
                if (chain.size() >= 3) {
                    float[] cleaned = cleanAndOrientCCW(chain);
                    if (cleaned != null && Math.abs(signedAreaYZ(cleaned)) > 1e-6f) {
                        loops.add(cleaned);
                    }
                }
            }
        }
        return loops;
    }

    /** Removes near-duplicate / collinear vertices and orients the loop CCW in {@code (y, z)} (area > 0). */
    private static float[] cleanAndOrientCCW(List<float[]> raw) {
        List<float[]> pts = new ArrayList<>(raw.size());
        for (var p : raw) {
            if (!pts.isEmpty()) {
                var last = pts.getLast();
                float dy = p[0] - last[0], dz = p[1] - last[1];
                if (dy * dy + dz * dz < 1e-10f) continue;
            }
            pts.add(p);
        }
        while (pts.size() >= 3) {
            var a = pts.getFirst();
            var b = pts.getLast();
            if ((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) < 1e-10f) pts.removeLast();
            else break;
        }
        if (pts.size() < 3) return null;

        // Drop nearly-collinear vertices along straight edges
        List<float[]> pruned = new ArrayList<>(pts.size());
        int m = pts.size();
        for (int i = 0; i < m; i++) {
            float[] prev = pts.get((i + m - 1) % m);
            float[] cur = pts.get(i);
            float[] next = pts.get((i + 1) % m);
            float cross = (cur[0] - prev[0]) * (next[1] - cur[1]) - (cur[1] - prev[1]) * (next[0] - cur[0]);
            if (Math.abs(cross) > 1e-8f) pruned.add(cur);
        }
        if (pruned.size() < 3) return null;

        float[] yz = new float[pruned.size() * 2];
        for (int i = 0; i < pruned.size(); i++) {
            yz[i * 2] = pruned.get(i)[0];
            yz[i * 2 + 1] = pruned.get(i)[1];
        }
        if (signedAreaYZ(yz) < 0f) {
            // Reverse in place
            int count = yz.length / 2;
            for (int i = 0; i < count / 2; i++) {
                int j = count - 1 - i;
                float ty = yz[i * 2], tz = yz[i * 2 + 1];
                yz[i * 2] = yz[j * 2]; yz[i * 2 + 1] = yz[j * 2 + 1];
                yz[j * 2] = ty; yz[j * 2 + 1] = tz;
            }
        }
        return yz;
    }

    static float signedAreaYZ(float[] yz) {
        int n = yz.length / 2;
        float sum = 0f;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            sum += yz[i * 2] * yz[j * 2 + 1] - yz[j * 2] * yz[i * 2 + 1];
        }
        return sum * 0.5f;
    }

    private static float[] centroidYZ(float[] yz) {
        int n = yz.length / 2;
        float area2 = 0f, cy = 0f, cz = 0f;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float y0 = yz[i * 2], z0 = yz[i * 2 + 1];
            float y1 = yz[j * 2], z1 = yz[j * 2 + 1];
            float cross = y0 * z1 - y1 * z0;
            area2 += cross;
            cy += (y0 + y1) * cross;
            cz += (z0 + z1) * cross;
        }
        if (Math.abs(area2) < 1e-8f) {
            float ay = 0f, az = 0f;
            for (int i = 0; i < n; i++) { ay += yz[i * 2]; az += yz[i * 2 + 1]; }
            return new float[]{ay / n, az / n};
        }
        return new float[]{cy / (3f * area2), cz / (3f * area2)};
    }

    // ---- cross-section cap construction (rim + unit-depth cavity wall + ear-clipped interior) ------------------------------

    private static HalfCap buildCaps(List<float[]> loops, float planeX, boolean left,
                                     float minY, float maxY, float minZ, float maxZ) {
        float span = Math.max(0.05f, Math.max(maxY - minY, maxZ - minZ));
        float nx = left ? 1f : -1f;
        float wallDepthX = left ? -1f : 1f;

        var rim = new FloatQuadBuilder(128);
        var wall = new FloatQuadBuilder(128);
        var inner = new FloatQuadBuilder(128);
        var core = new FloatQuadBuilder(64);

        int primaryIdx = -1;
        float bestArea = 0f;
        for (int idx = 0; idx < loops.size(); idx++) {
            float a = signedAreaYZ(loops.get(idx));
            if (a > bestArea) {
                bestArea = a;
                primaryIdx = idx;
            }
        }

        for (int idx = 0; idx < loops.size(); idx++) {
            float[] outer = loops.get(idx);
            int n = outer.length / 2;
            if (n < 3) continue;
            float[] center = centroidYZ(outer);
            float[] inset = insetLoop(outer, center[0], center[1], RIM_FRACTION);

            // 1. Outer untinted dough rim ring on x = planeX
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                float oy0 = outer[i * 2], oz0 = outer[i * 2 + 1];
                float oy1 = outer[j * 2], oz1 = outer[j * 2 + 1];
                float iy0 = inset[i * 2], iz0 = inset[i * 2 + 1];
                float iy1 = inset[j * 2], iz1 = inset[j * 2 + 1];
                if (left) {
                    rim.addQuad(
                            planeX, oy0, oz0, uvU(oz0, minZ, span), uvV(oy0, minY, span), nx, 0, 0,
                            planeX, oy1, oz1, uvU(oz1, minZ, span), uvV(oy1, minY, span), nx, 0, 0,
                            planeX, iy1, iz1, uvU(iz1, minZ, span), uvV(iy1, minY, span), nx, 0, 0,
                            planeX, iy0, iz0, uvU(iz0, minZ, span), uvV(iy0, minY, span), nx, 0, 0);
                } else {
                    rim.addQuad(
                            planeX, oy1, oz1, uvU(oz1, minZ, span), uvV(oy1, minY, span), nx, 0, 0,
                            planeX, oy0, oz0, uvU(oz0, minZ, span), uvV(oy0, minY, span), nx, 0, 0,
                            planeX, iy0, iz0, uvU(iz0, minZ, span), uvV(iy0, minY, span), nx, 0, 0,
                            planeX, iy1, iz1, uvU(iz1, minZ, span), uvV(iy1, minY, span), nx, 0, 0);
                }
            }

            // 2. Unit-depth inner cavity wall (x = 0 -> wallDepthX; translated to planeX and X-scaled by recess at replay)
            float perimeter = 0f;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                float dy = inset[j * 2] - inset[i * 2], dz = inset[j * 2 + 1] - inset[i * 2 + 1];
                float segLen = (float) Math.sqrt(dy * dy + dz * dz);
                if (segLen < 1e-6f) continue;
                // Inward 2D normal for CCW loop in (y, z): (-dz, +dy) / len
                float wny = -dz / segLen, wnz = dy / segLen;
                float u0 = perimeter / span;
                perimeter += segLen;
                float u1 = perimeter / span;
                float y0 = inset[i * 2], z0 = inset[i * 2 + 1];
                float y1 = inset[j * 2], z1 = inset[j * 2 + 1];
                if (left) {
                    wall.addQuad(
                            0f, y0, z0, u0, 0f, 0f, wny, wnz,
                            0f, y1, z1, u1, 0f, 0f, wny, wnz,
                            wallDepthX, y1, z1, u1, 1f, 0f, wny, wnz,
                            wallDepthX, y0, z0, u0, 1f, 0f, wny, wnz);
                } else {
                    wall.addQuad(
                            0f, y1, z1, u1, 0f, 0f, wny, wnz,
                            0f, y0, z0, u0, 0f, 0f, wny, wnz,
                            wallDepthX, y0, z0, u0, 1f, 0f, wny, wnz,
                            wallDepthX, y1, z1, u1, 1f, 0f, wny, wnz);
                }
            }

            // 3. Non-overlapping interior filling annulus + halved central core (中枢馅) disc on the primary cross-section
            float[] coreLoop = idx == primaryIdx ? buildCoreLoop(inset, minY, maxY, minZ, maxZ) : null;
            Annulus annulus = coreLoop != null ? triangulateWithHoleCCW(inset, coreLoop) : null;
            if (annulus != null) {
                float[] pts = annulus.pts();
                int[] tris = annulus.tris();
                for (int t = 0; t < tris.length; t += 3) {
                    int a = tris[t], b = tris[t + 1], c = tris[t + 2];
                    if (!left) { int tmp = b; b = c; c = tmp; }
                    float ya = pts[a * 2], za = pts[a * 2 + 1];
                    float yb = pts[b * 2], zb = pts[b * 2 + 1];
                    float yc = pts[c * 2], zc = pts[c * 2 + 1];
                    inner.addTri(
                            planeX, ya, za, uvU(za, minZ, span), uvV(ya, minY, span), nx, 0, 0,
                            planeX, yb, zb, uvU(zb, minZ, span), uvV(yb, minY, span), nx, 0, 0,
                            planeX, yc, zc, uvU(zc, minZ, span), uvV(yc, minY, span), nx, 0, 0);
                }
                emitCoreDisc(core, coreLoop, planeX, left, nx);
            } else {
                int[] tris = triangulateCCW(inset);
                for (int t = 0; t < tris.length; t += 3) {
                    int a = tris[t], b = tris[t + 1], c = tris[t + 2];
                    if (!left) { int tmp = b; b = c; c = tmp; }
                    float ya = inset[a * 2], za = inset[a * 2 + 1];
                    float yb = inset[b * 2], zb = inset[b * 2 + 1];
                    float yc = inset[c * 2], zc = inset[c * 2 + 1];
                    inner.addTri(
                            planeX, ya, za, uvU(za, minZ, span), uvV(ya, minY, span), nx, 0, 0,
                            planeX, yb, zb, uvU(zb, minZ, span), uvV(yb, minY, span), nx, 0, 0,
                            planeX, yc, zc, uvU(zc, minZ, span), uvV(yc, minY, span), nx, 0, 0);
                }
            }
        }
        return new HalfCap(rim.toArray(), rim.vertexCount, wall.toArray(), wall.vertexCount,
                inner.toArray(), inner.vertexCount, core.toArray(), core.vertexCount);
    }

    record Annulus(float[] pts, int[] tris) {}

    /** Builds a CCW elliptical central-core loop strictly inside {@code inset}, centered near {@code body_cavity}'s (0.47, 0.50) height/depth. */
    private static float[] buildCoreLoop(float[] inset, float minY, float maxY, float minZ, float maxZ) {
        float cy = minY + 0.47f * (maxY - minY);
        float cz = minZ + 0.50f * (maxZ - minZ);
        if (!pointInPolygonYZ(inset, cy, cz)) {
            float[] centroid = centroidYZ(inset);
            cy = centroid[0];
            cz = centroid[1];
            if (!pointInPolygonYZ(inset, cy, cz)) return null;
        }
        float clearance = minDistToEdgesYZ(inset, cy, cz);
        float ry = (maxY - minY) * 0.5f * CORE_FRACTION;
        float rz = (maxZ - minZ) * 0.5f * CORE_FRACTION;
        float maxR = clearance * 0.72f;
        float maxReq = Math.max(ry, rz);
        if (maxReq > maxR && maxReq > 1e-6f) {
            float s = maxR / maxReq;
            ry *= s;
            rz *= s;
        }
        if (ry < 0.005f || rz < 0.005f) return null;
        float[] loop = new float[CORE_SEGMENTS * 2];
        for (int i = 0; i < CORE_SEGMENTS; i++) {
            double ang = (2.0 * Math.PI * i) / CORE_SEGMENTS;
            loop[i * 2] = cy + ry * (float) Math.cos(ang);
            loop[i * 2 + 1] = cz + rz * (float) Math.sin(ang);
        }
        return loop;
    }

    private static void emitCoreDisc(FloatQuadBuilder core, float[] coreLoop, float planeX, boolean left, float nx) {
        int m = coreLoop.length / 2;
        float cy = 0f, cz = 0f;
        for (int i = 0; i < m; i++) { cy += coreLoop[i * 2]; cz += coreLoop[i * 2 + 1]; }
        cy /= m;
        cz /= m;
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            double ang0 = (2.0 * Math.PI * i) / m;
            double ang1 = (2.0 * Math.PI * j) / m;
            float u0 = 0.5f + CORE_UV_RADIUS * (float) Math.sin(ang0);
            float v0 = 0.5f - CORE_UV_RADIUS * (float) Math.cos(ang0);
            float u1 = 0.5f + CORE_UV_RADIUS * (float) Math.sin(ang1);
            float v1 = 0.5f - CORE_UV_RADIUS * (float) Math.cos(ang1);
            float y0 = coreLoop[i * 2], z0 = coreLoop[i * 2 + 1];
            float y1 = coreLoop[j * 2], z1 = coreLoop[j * 2 + 1];
            if (left) {
                core.addTri(
                        planeX, cy, cz, 0.5f, 0.5f, nx, 0, 0,
                        planeX, y0, z0, u0, v0, nx, 0, 0,
                        planeX, y1, z1, u1, v1, nx, 0, 0);
            } else {
                core.addTri(
                        planeX, cy, cz, 0.5f, 0.5f, nx, 0, 0,
                        planeX, y1, z1, u1, v1, nx, 0, 0,
                        planeX, y0, z0, u0, v0, nx, 0, 0);
            }
        }
    }

    /** Splices a strictly-interior CCW hole into a CCW outer polygon via a verified visible bridge and ear-clips the annulus. */
    static Annulus triangulateWithHoleCCW(float[] outer, float[] hole) {
        int n = outer.length / 2, m = hole.length / 2;
        if (n < 3 || m < 3) return null;
        int holeIdx = 0;
        for (int i = 1; i < m; i++) {
            if (hole[i * 2 + 1] > hole[holeIdx * 2 + 1]) holeIdx = i;
        }
        float hy = hole[holeIdx * 2], hz = hole[holeIdx * 2 + 1];
        int outerIdx = -1;
        float bestDistSq = Float.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            float oy = outer[k * 2], oz = outer[k * 2 + 1];
            float dy = oy - hy, dz = oz - hz;
            float d2 = dy * dy + dz * dz;
            if (d2 >= bestDistSq) continue;
            if (bridgeVisible(outer, hole, k, holeIdx)) {
                bestDistSq = d2;
                outerIdx = k;
            }
        }
        if (outerIdx < 0) return null;
        int total = n + m + 2;
        float[] pts = new float[total * 2];
        int p = 0;
        for (int i = 0; i <= n; i++) {
            int idx = (outerIdx + i) % n;
            pts[p * 2] = outer[idx * 2];
            pts[p * 2 + 1] = outer[idx * 2 + 1];
            p++;
        }
        for (int i = 0; i <= m; i++) {
            int idx = Math.floorMod(holeIdx - i, m);
            pts[p * 2] = hole[idx * 2];
            pts[p * 2 + 1] = hole[idx * 2 + 1];
            p++;
        }
        return new Annulus(pts, triangulateCCW(pts));
    }

    private static boolean bridgeVisible(float[] outer, float[] hole, int outerIdx, int holeIdx) {
        int n = outer.length / 2, m = hole.length / 2;
        float ay = hole[holeIdx * 2], az = hole[holeIdx * 2 + 1];
        float by = outer[outerIdx * 2], bz = outer[outerIdx * 2 + 1];
        float midY = (ay + by) * 0.5f, midZ = (az + bz) * 0.5f;
        if (!pointInPolygonYZ(outer, midY, midZ) || pointInPolygonYZ(hole, midY, midZ)) return false;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            if (i == outerIdx || j == outerIdx) continue;
            if (segmentsIntersectYZ(ay, az, by, bz, outer[i * 2], outer[i * 2 + 1], outer[j * 2], outer[j * 2 + 1])) return false;
        }
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            if (i == holeIdx || j == holeIdx) continue;
            if (segmentsIntersectYZ(ay, az, by, bz, hole[i * 2], hole[i * 2 + 1], hole[j * 2], hole[j * 2 + 1])) return false;
        }
        return true;
    }

    private static boolean pointInPolygonYZ(float[] poly, float py, float pz) {
        int n = poly.length / 2;
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float yi = poly[i * 2], zi = poly[i * 2 + 1];
            float yj = poly[j * 2], zj = poly[j * 2 + 1];
            if ((zi > pz) != (zj > pz) && py < (yj - yi) * (pz - zi) / (zj - zi) + yi) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static float minDistToEdgesYZ(float[] poly, float py, float pz) {
        int n = poly.length / 2;
        float best = Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ay = poly[i * 2], az = poly[i * 2 + 1];
            float by = poly[j * 2], bz = poly[j * 2 + 1];
            float dy = by - ay, dz = bz - az;
            float lenSq = dy * dy + dz * dz;
            float t = lenSq < 1e-12f ? 0f : Math.clamp(((py - ay) * dy + (pz - az) * dz) / lenSq, 0f, 1f);
            float cy = ay + t * dy, cz = az + t * dz;
            float dist = (float) Math.hypot(py - cy, pz - cz);
            if (dist < best) best = dist;
        }
        return best == Float.MAX_VALUE ? 0f : best;
    }

    private static boolean segmentsIntersectYZ(float ay, float az, float by, float bz,
                                               float cy, float cz, float dy, float dz) {
        float d1 = orientYZ(cy, cz, dy, dz, ay, az);
        float d2 = orientYZ(cy, cz, dy, dz, by, bz);
        float d3 = orientYZ(ay, az, by, bz, cy, cz);
        float d4 = orientYZ(ay, az, by, bz, dy, dz);
        if (((d1 > 1e-7f && d2 < -1e-7f) || (d1 < -1e-7f && d2 > 1e-7f))
                && ((d3 > 1e-7f && d4 < -1e-7f) || (d3 < -1e-7f && d4 > 1e-7f))) {
            return true;
        }
        return Math.abs(d1) <= 1e-7f && onSegmentYZ(cy, cz, dy, dz, ay, az)
                || Math.abs(d2) <= 1e-7f && onSegmentYZ(cy, cz, dy, dz, by, bz)
                || Math.abs(d3) <= 1e-7f && onSegmentYZ(ay, az, by, bz, cy, cz)
                || Math.abs(d4) <= 1e-7f && onSegmentYZ(ay, az, by, bz, dy, dz);
    }

    private static float orientYZ(float ay, float az, float by, float bz, float cy, float cz) {
        return (by - ay) * (cz - az) - (bz - az) * (cy - ay);
    }

    private static boolean onSegmentYZ(float ay, float az, float by, float bz, float py, float pz) {
        return py >= Math.min(ay, by) - 1e-6f && py <= Math.max(ay, by) + 1e-6f
                && pz >= Math.min(az, bz) - 1e-6f && pz <= Math.max(az, bz) + 1e-6f;
    }

    private static float uvU(float z, float minZ, float span) { return (z - minZ) / span; }
    private static float uvV(float y, float minY, float span) { return 1f - (y - minY) / span; }

    private static float[] insetLoop(float[] outer, float cy, float cz, float frac) {
        int n = outer.length / 2;
        float[] out = new float[outer.length];
        for (int i = 0; i < n; i++) {
            out[i * 2] = outer[i * 2] + (cy - outer[i * 2]) * frac;
            out[i * 2 + 1] = outer[i * 2 + 1] + (cz - outer[i * 2 + 1]) * frac;
        }
        // Fallback: if a bizarre concave loop inverted on radial inset, shrink less
        if (signedAreaYZ(out) <= 1e-7f) {
            float safe = frac * 0.25f;
            for (int i = 0; i < n; i++) {
                out[i * 2] = outer[i * 2] + (cy - outer[i * 2]) * safe;
                out[i * 2 + 1] = outer[i * 2 + 1] + (cz - outer[i * 2 + 1]) * safe;
            }
        }
        return out;
    }

    /** Ear-clipping triangulation of a simple CCW polygon in 2D {@code (y, z)}; returns {@code 3 * (n - 2)} vertex indices. */
    public static int[] triangulateCCW(float[] yz) {
        int n = yz.length / 2;
        if (n < 3) return new int[0];
        if (n == 3) return new int[]{0, 1, 2};
        int[] rem = new int[n];
        for (int i = 0; i < n; i++) rem[i] = i;
        int remCount = n;
        int[] tris = new int[(n - 2) * 3];
        int out = 0;

        while (remCount > 3) {
            int earIdx = -1;
            float bestQuality = -1f;
            for (int i = 0; i < remCount; i++) {
                int p = rem[(i + remCount - 1) % remCount];
                int c = rem[i];
                int nx = rem[(i + 1) % remCount];
                float area = cross2D(yz, p, c, nx);
                if (area <= 1e-10f) continue;
                boolean inside = false;
                for (int k = 0; k < remCount; k++) {
                    int v = rem[k];
                    if (v == p || v == c || v == nx || sameYZ(yz, v, p) || sameYZ(yz, v, c) || sameYZ(yz, v, nx)) continue;
                    if (pointInTri(yz[v * 2], yz[v * 2 + 1],
                            yz[p * 2], yz[p * 2 + 1], yz[c * 2], yz[c * 2 + 1], yz[nx * 2], yz[nx * 2 + 1])) {
                        inside = true;
                        break;
                    }
                }
                if (!inside && area > bestQuality) {
                    bestQuality = area;
                    earIdx = i;
                }
            }
            if (earIdx < 0) {
                // Degenerate numerical fallback: clip the most convex remaining corner
                float maxCross = -Float.MAX_VALUE;
                earIdx = 0;
                for (int i = 0; i < remCount; i++) {
                    float c = cross2D(yz, rem[(i + remCount - 1) % remCount], rem[i], rem[(i + 1) % remCount]);
                    if (c > maxCross) { maxCross = c; earIdx = i; }
                }
            }
            tris[out++] = rem[(earIdx + remCount - 1) % remCount];
            tris[out++] = rem[earIdx];
            tris[out++] = rem[(earIdx + 1) % remCount];
            System.arraycopy(rem, earIdx + 1, rem, earIdx, remCount - earIdx - 1);
            remCount--;
        }
        tris[out++] = rem[0];
        tris[out++] = rem[1];
        tris[out++] = rem[2];
        return tris;
    }

    private static boolean sameYZ(float[] yz, int a, int b) {
        float dy = yz[a * 2] - yz[b * 2], dz = yz[a * 2 + 1] - yz[b * 2 + 1];
        return dy * dy + dz * dz < 1e-10f;
    }

    private static float cross2D(float[] yz, int a, int b, int c) {
        return (yz[b * 2] - yz[a * 2]) * (yz[c * 2 + 1] - yz[a * 2 + 1])
                - (yz[b * 2 + 1] - yz[a * 2 + 1]) * (yz[c * 2] - yz[a * 2]);
    }

    private static boolean pointInTri(float py, float pz, float ay, float az, float by, float bz, float cy, float cz) {
        float d1 = (py - by) * (az - bz) - (ay - by) * (pz - bz);
        float d2 = (py - cy) * (bz - cz) - (by - cy) * (pz - cz);
        float d3 = (py - ay) * (cz - az) - (cy - ay) * (pz - az);
        boolean hasNeg = d1 < -1e-7f || d2 < -1e-7f || d3 < -1e-7f;
        boolean hasPos = d1 > 1e-7f || d2 > 1e-7f || d3 > 1e-7f;
        return !(hasNeg && hasPos);
    }

    // ---- 2D lower convex hull for zero-allocation ground contact -----------------------------------------------------------

    private static float[] lowerConvexHull(List<float[]> pts, float fallbackX, float fallbackY) {
        if (pts.isEmpty()) return new float[]{fallbackX, fallbackY};
        float[][] sorted = pts.toArray(new float[0][]);
        Arrays.sort(sorted, (a, b) -> {
            int c = Float.compare(a[0], b[0]);
            return c != 0 ? c : Float.compare(a[1], b[1]);
        });
        List<float[]> hull = new ArrayList<>();
        for (float[] p : sorted) {
            if (!hull.isEmpty()) {
                float[] last = hull.getLast();
                if (Math.abs(p[0] - last[0]) < 1e-4f) {
                    if (p[1] < last[1]) last[1] = p[1];
                    continue;
                }
            }
            while (hull.size() >= 2) {
                float[] a = hull.get(hull.size() - 2);
                float[] b = hull.get(hull.size() - 1);
                float cross = (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]);
                if (cross <= 1e-6f) hull.removeLast();
                else break;
            }
            hull.add(new float[]{p[0], p[1]});
        }
        float[] out = new float[hull.size() * 2];
        for (int i = 0; i < hull.size(); i++) {
            out[i * 2] = hull.get(i)[0];
            out[i * 2 + 1] = hull.get(i)[1];
        }
        return out;
    }

    // ---- compact builders --------------------------------------------------------------------------------------------------

    private static final class TrackBuilder {
        private float[] floats;
        private int[] ints;
        private int count;

        TrackBuilder(int initialVertices) {
            int cap = Math.max(16, initialVertices);
            floats = new float[cap * FLOATS_PER_VERTEX];
            ints = new int[cap * INTS_PER_VERTEX];
        }

        void addTri(float[] sf, int[] si, int a, int b, int c) {
            ensure(count + 4);
            put(sf, si, a);
            put(sf, si, b);
            put(sf, si, c);
            put(sf, si, c);
        }

        private void put(float[] sf, int[] si, int idx) {
            System.arraycopy(sf, idx * FLOATS_PER_VERTEX, floats, count * FLOATS_PER_VERTEX, FLOATS_PER_VERTEX);
            System.arraycopy(si, idx * INTS_PER_VERTEX, ints, count * INTS_PER_VERTEX, INTS_PER_VERTEX);
            count++;
        }

        private void ensure(int needed) {
            if (needed * FLOATS_PER_VERTEX <= floats.length) return;
            int cap = Math.max(needed, floats.length / FLOATS_PER_VERTEX * 2);
            floats = Arrays.copyOf(floats, cap * FLOATS_PER_VERTEX);
            ints = Arrays.copyOf(ints, cap * INTS_PER_VERTEX);
        }

        Track build() {
            return new Track(Arrays.copyOf(floats, count * FLOATS_PER_VERTEX),
                    Arrays.copyOf(ints, count * INTS_PER_VERTEX), count);
        }
    }

    private static final class FloatQuadBuilder {
        private float[] data;
        int vertexCount;

        FloatQuadBuilder(int initialVertices) {
            data = new float[Math.max(16, initialVertices) * FLOATS_PER_VERTEX];
        }

        void addQuad(float x0, float y0, float z0, float u0, float v0, float nx0, float ny0, float nz0,
                     float x1, float y1, float z1, float u1, float v1, float nx1, float ny1, float nz1,
                     float x2, float y2, float z2, float u2, float v2, float nx2, float ny2, float nz2,
                     float x3, float y3, float z3, float u3, float v3, float nx3, float ny3, float nz3) {
            ensure(vertexCount + 4);
            put(x0, y0, z0, u0, v0, nx0, ny0, nz0);
            put(x1, y1, z1, u1, v1, nx1, ny1, nz1);
            put(x2, y2, z2, u2, v2, nx2, ny2, nz2);
            put(x3, y3, z3, u3, v3, nx3, ny3, nz3);
        }

        void addTri(float x0, float y0, float z0, float u0, float v0, float nx0, float ny0, float nz0,
                    float x1, float y1, float z1, float u1, float v1, float nx1, float ny1, float nz1,
                    float x2, float y2, float z2, float u2, float v2, float nx2, float ny2, float nz2) {
            addQuad(x0, y0, z0, u0, v0, nx0, ny0, nz0,
                    x1, y1, z1, u1, v1, nx1, ny1, nz1,
                    x2, y2, z2, u2, v2, nx2, ny2, nz2,
                    x2, y2, z2, u2, v2, nx2, ny2, nz2);
        }

        private void put(float x, float y, float z, float u, float v, float nx, float ny, float nz) {
            int f = vertexCount * FLOATS_PER_VERTEX;
            data[f] = x; data[f + 1] = y; data[f + 2] = z;
            data[f + 3] = u; data[f + 4] = v;
            data[f + 5] = nx; data[f + 6] = ny; data[f + 7] = nz;
            vertexCount++;
        }

        private void ensure(int needed) {
            if (needed * FLOATS_PER_VERTEX <= data.length) return;
            data = Arrays.copyOf(data, Math.max(needed, data.length / FLOATS_PER_VERTEX * 2) * FLOATS_PER_VERTEX);
        }

        float[] toArray() { return Arrays.copyOf(data, vertexCount * FLOATS_PER_VERTEX); }
    }
}

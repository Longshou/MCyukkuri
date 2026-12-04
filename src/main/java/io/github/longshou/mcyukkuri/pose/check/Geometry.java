package io.github.longshou.mcyukkuri.pose.check;

import java.util.*;
import org.joml.Vector3d;

/** Triangle surfaces in model units. Open surfaces are never filled or convexified. */
public final class Geometry {
    private Geometry() {}
    // Numerical intersection tolerance, not the gameplay penetration allowance.
    private static final double EPS = 1e-8;
    private static double fma(double a, double b, double c) { return org.joml.Math.fma(a, b, c); }
    public record Region(Vector3d center, double radius) {
        public boolean contains(Vector3d p) { return center.distanceSquared(p) <= radius * radius; }
    }
    public record Triangle(Vector3d a, Vector3d b, Vector3d c) {
        Vector3d normal() { return new Vector3d(b).sub(a).cross(new Vector3d(c).sub(a)); }
        double hit(Vector3d p, Vector3d d) {
            // Same operation order as the JOML sub/cross/dot calls (including their Math.fma nesting), without temporaries.
            double ex = b.x - a.x, ey = b.y - a.y, ez = b.z - a.z;
            double fx = c.x - a.x, fy = c.y - a.y, fz = c.z - a.z;
            double hx = fma(d.y, fz, -d.z * fy), hy = fma(d.z, fx, -d.x * fz), hz = fma(d.x, fy, -d.y * fx);
            double det = fma(ex, hx, fma(ey, hy, ez * hz));
            if (Math.abs(det) < EPS) return Double.NaN;
            double sx = p.x - a.x, sy = p.y - a.y, sz = p.z - a.z;
            double u = fma(sx, hx, fma(sy, hy, sz * hz)) / det;
            if (u < -EPS || u > 1 + EPS) return Double.NaN;
            double qx = fma(sy, ez, -sz * ey), qy = fma(sz, ex, -sx * ez), qz = fma(sx, ey, -sy * ex);
            double v = fma(d.x, qx, fma(d.y, qy, d.z * qz)) / det;
            return v < -EPS || u + v > 1 + EPS ? Double.NaN : fma(fx, qx, fma(fy, qy, fz * qz)) / det;
        }
        double distance(Vector3d p) {
            var n = normal(); double n2 = n.lengthSquared();
            if (n2 > EPS * EPS) {
                double t = new Vector3d(a).sub(p).dot(n) / n2;
                // hit tests barycentrics, including a projection on the triangle itself.
                if (Double.isFinite(hit(p, n))) return Math.abs(t) * Math.sqrt(n2);
            }
            return Math.min(segment(p, a, b), Math.min(segment(p, b, c), segment(p, c, a)));
        }
    }
    private static double segment(Vector3d p, Vector3d a, Vector3d b) {
        var d = new Vector3d(b).sub(a); double n = d.lengthSquared();
        double t = n == 0 ? 0 : Math.clamp(new Vector3d(p).sub(a).dot(d) / n, 0, 1);
        return new Vector3d(a).fma(t, d).distance(p);
    }
    public static final class Mesh {
        public final List<Triangle> triangles;
        public final boolean closed;
        final double minX, minY, minZ, maxX, maxY, maxZ;
        private volatile Node tree;
        public Mesh(List<Triangle> triangles, boolean closed) {
            if (triangles.isEmpty()) throw new IllegalArgumentException("empty triangle mesh");
            this.triangles = List.copyOf(triangles); this.closed = closed;
            double loX = Double.POSITIVE_INFINITY, loY = Double.POSITIVE_INFINITY, loZ = Double.POSITIVE_INFINITY;
            double hiX = Double.NEGATIVE_INFINITY, hiY = Double.NEGATIVE_INFINITY, hiZ = Double.NEGATIVE_INFINITY;
            for (int i = 0, n = this.triangles.size(); i < n; i++) {
                var t = this.triangles.get(i);
                var a = t.a; var b = t.b; var c = t.c;
                if (a.x < loX) loX = a.x; if (a.x > hiX) hiX = a.x;
                if (b.x < loX) loX = b.x; if (b.x > hiX) hiX = b.x;
                if (c.x < loX) loX = c.x; if (c.x > hiX) hiX = c.x;
                if (a.y < loY) loY = a.y; if (a.y > hiY) hiY = a.y;
                if (b.y < loY) loY = b.y; if (b.y > hiY) hiY = b.y;
                if (c.y < loY) loY = c.y; if (c.y > hiY) hiY = c.y;
                if (a.z < loZ) loZ = a.z; if (a.z > hiZ) hiZ = a.z;
                if (b.z < loZ) loZ = b.z; if (b.z > hiZ) hiZ = b.z;
                if (c.z < loZ) loZ = c.z; if (c.z > hiZ) hiZ = c.z;
            }
            minX = loX; minY = loY; minZ = loZ; maxX = hiX; maxY = hiY; maxZ = hiZ;
        }
        private Node tree() {
            Node t = tree;
            if (t == null) { t = Node.build(triangles); tree = t; }
            return t;
        }
        boolean overlaps(Mesh other) {
            return maxX >= other.minX - EPS && minX <= other.maxX + EPS
                && maxY >= other.minY - EPS && minY <= other.maxY + EPS
                && maxZ >= other.minZ - EPS && minZ <= other.maxZ + EPS;
        }
        boolean segmentOverlapsBounds(Vector3d p, Vector3d q) {
            return Math.max(p.x, q.x) >= minX - EPS && Math.min(p.x, q.x) <= maxX + EPS
                && Math.max(p.y, q.y) >= minY - EPS && Math.min(p.y, q.y) <= maxY + EPS
                && Math.max(p.z, q.z) >= minZ - EPS && Math.min(p.z, q.z) <= maxZ + EPS;
        }
        void query(Vector3d p, Vector3d q, List<Triangle> out) {
            double loX = Math.min(p.x, q.x), hiX = Math.max(p.x, q.x);
            double loY = Math.min(p.y, q.y), hiY = Math.max(p.y, q.y);
            double loZ = Math.min(p.z, q.z), hiZ = Math.max(p.z, q.z);
            if (hiX < minX - EPS || loX > maxX + EPS || hiY < minY - EPS || loY > maxY + EPS || hiZ < minZ - EPS || loZ > maxZ + EPS) return;
            tree().query(loX, hiX, loY, hiY, loZ, hiZ, out);
        }
        List<Triangle> candidates(Vector3d p, Vector3d q) {
            var out = new ArrayList<Triangle>(); query(p, q, out); return out;
        }
        boolean inside(Vector3d p) {
            if (!closed) return false;
            var d = new Vector3d(1, .371390676354, .52911382);
            double wx = maxX - minX, wy = maxY - minY, wz = maxZ - minZ;
            double diag = Math.sqrt(fma(wx, wx, fma(wy, wy, wz * wz)));
            double px = p.x - minX, py = p.y - minY, pz = p.z - minZ;
            double pDist = Math.sqrt(fma(px, px, fma(py, py, pz * pz)));
            var q = new Vector3d(p).fma(diag * 3 + pDist + 1, d);
            var hits = new TreeSet<Double>();
            var cand = new ArrayList<Triangle>();
            query(p, q, cand);
            for (int i = 0, n = cand.size(); i < n; i++) {
                double t = cand.get(i).hit(p, d);
                if (t > EPS) hits.add(t);
            }
            int count = 0; double last = -1;
            for (double t : hits) if (t - last > EPS) { count++; last = t; }
            return count % 2 == 1;
        }
        double distance(Vector3d p) { return tree().distance(p, Double.POSITIVE_INFINITY); }
    }
    /** Small BVH keeps real fitted meshes usable without a quadratic all-triangle scan. */
    private static final class Node {
        final double minX, minY, minZ, maxX, maxY, maxZ;
        final Triangle[] leaf;
        final Node left, right;
        private Node(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                     Triangle[] leaf, Node left, Node right) {
            this.minX = minX; this.minY = minY; this.minZ = minZ;
            this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
            this.leaf = leaf; this.left = left; this.right = right;
        }
        static Node build(List<Triangle> triangles) {
            int n = triangles.size();
            var all = triangles.toArray(new Triangle[n]);
            var idx = new int[n];
            var scratch = new int[n];
            var cx = new double[n]; var cy = new double[n]; var cz = new double[n];
            var loX = new double[n]; var loY = new double[n]; var loZ = new double[n];
            var hiX = new double[n]; var hiY = new double[n]; var hiZ = new double[n];
            for (int i = 0; i < n; i++) {
                idx[i] = i;
                var t = all[i]; var a = t.a; var b = t.b; var c = t.c;
                cx[i] = (a.x + b.x + c.x) / 3;
                cy[i] = (a.y + b.y + c.y) / 3;
                cz[i] = (a.z + b.z + c.z) / 3;
                loX[i] = Math.min(a.x, Math.min(b.x, c.x)); hiX[i] = Math.max(a.x, Math.max(b.x, c.x));
                loY[i] = Math.min(a.y, Math.min(b.y, c.y)); hiY[i] = Math.max(a.y, Math.max(b.y, c.y));
                loZ[i] = Math.min(a.z, Math.min(b.z, c.z)); hiZ[i] = Math.max(a.z, Math.max(b.z, c.z));
            }
            return buildRange(all, idx, scratch, cx, cy, cz, loX, loY, loZ, hiX, hiY, hiZ, 0, n);
        }
        private static Node buildRange(Triangle[] all, int[] idx, int[] scratch,
                                       double[] cx, double[] cy, double[] cz,
                                       double[] loX, double[] loY, double[] loZ,
                                       double[] hiX, double[] hiY, double[] hiZ,
                                       int from, int to) {
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (int i = from; i < to; i++) {
                int id = idx[i];
                if (loX[id] < minX) minX = loX[id]; if (hiX[id] > maxX) maxX = hiX[id];
                if (loY[id] < minY) minY = loY[id]; if (hiY[id] > maxY) maxY = hiY[id];
                if (loZ[id] < minZ) minZ = loZ[id]; if (hiZ[id] > maxZ) maxZ = hiZ[id];
            }
            int count = to - from;
            if (count <= 12) {
                var leaf = new Triangle[count];
                for (int i = 0; i < count; i++) leaf[i] = all[idx[from + i]];
                return new Node(minX, minY, minZ, maxX, maxY, maxZ, leaf, null, null);
            }
            double sx = Math.abs(maxX - minX), sy = Math.abs(maxY - minY), sz = Math.abs(maxZ - minZ);
            double[] key = sx >= sy ? (sx >= sz ? cx : cz) : (sy >= sz ? cy : cz);
            mergeSort(idx, scratch, key, from, to);
            int mid = from + count / 2;
            Node left = buildRange(all, idx, scratch, cx, cy, cz, loX, loY, loZ, hiX, hiY, hiZ, from, mid);
            Node right = buildRange(all, idx, scratch, cx, cy, cz, loX, loY, loZ, hiX, hiY, hiZ, mid, to);
            return new Node(minX, minY, minZ, maxX, maxY, maxZ, null, left, right);
        }
        private static void mergeSort(int[] idx, int[] scratch, double[] key, int from, int to) {
            int len = to - from;
            if (len <= 16) {
                for (int i = from + 1; i < to; i++) {
                    int id = idx[i]; double k = key[id]; int j = i - 1;
                    while (j >= from && Double.compare(key[idx[j]], k) > 0) { idx[j + 1] = idx[j]; j--; }
                    idx[j + 1] = id;
                }
                return;
            }
            int mid = from + (len >>> 1);
            mergeSort(idx, scratch, key, from, mid);
            mergeSort(idx, scratch, key, mid, to);
            if (Double.compare(key[idx[mid - 1]], key[idx[mid]]) <= 0) return;
            System.arraycopy(idx, from, scratch, from, len);
            int l = from, r = mid, dst = from;
            while (l < mid && r < to) {
                if (Double.compare(key[scratch[l]], key[scratch[r]]) <= 0) idx[dst++] = scratch[l++];
                else idx[dst++] = scratch[r++];
            }
            while (l < mid) idx[dst++] = scratch[l++];
            while (r < to) idx[dst++] = scratch[r++];
        }
        void query(double loX, double hiX, double loY, double hiY, double loZ, double hiZ, List<Triangle> out) {
            if (hiX < minX - EPS || loX > maxX + EPS || hiY < minY - EPS || loY > maxY + EPS || hiZ < minZ - EPS || loZ > maxZ + EPS) return;
            if (leaf != null) { for (var t : leaf) out.add(t); }
            else { left.query(loX, hiX, loY, hiY, loZ, hiZ, out); right.query(loX, hiX, loY, hiY, loZ, hiZ, out); }
        }
        double distance(Vector3d p, double best) {
            double dx = Math.max(0, Math.max(minX - p.x, p.x - maxX));
            double dy = Math.max(0, Math.max(minY - p.y, p.y - maxY));
            double dz = Math.max(0, Math.max(minZ - p.z, p.z - maxZ));
            if (dx * dx + dy * dy + dz * dz >= best * best) return best;
            if (leaf != null) { for (var t : leaf) best = Math.min(best, t.distance(p)); return best; }
            return right.distance(p, left.distance(p, best));
        }
    }
    public record Penetration(double depth, Vector3d point) {}
    public static Penetration penetration(Mesh a, Mesh b, List<Region> allowed) {
        if (!a.closed && !b.closed && !a.overlaps(b)) return new Penetration(0, new Vector3d());
        var x = directed(a, b, allowed); var y = directed(b, a, allowed);
        return x.depth >= y.depth ? x : y;
    }
    private static boolean allowed(Vector3d p, List<Region> regions) {
        for (int i = 0, n = regions.size(); i < n; i++) if (regions.get(i).contains(p)) return true;
        return false;
    }
    private static Penetration directed(Mesh a, Mesh b, List<Region> allowed) {
        if (!b.closed && !a.overlaps(b)) return new Penetration(0, new Vector3d());
        double worst = 0; Vector3d where = new Vector3d();
        var seen = b.closed ? new HashSet<Vector3d>() : null;
        var cand = new ArrayList<Triangle>();
        var d = new Vector3d();
        var tris = a.triangles;
        for (int ti = 0, tn = tris.size(); ti < tn; ti++) {
            var tri = tris.get(ti);
            var ta = tri.a; var tb = tri.b; var tc = tri.c;
            if (!b.closed && (Math.max(ta.x, Math.max(tb.x, tc.x)) < b.minX - EPS || Math.min(ta.x, Math.min(tb.x, tc.x)) > b.maxX + EPS
                    || Math.max(ta.y, Math.max(tb.y, tc.y)) < b.minY - EPS || Math.min(ta.y, Math.min(tb.y, tc.y)) > b.maxY + EPS
                    || Math.max(ta.z, Math.max(tb.z, tc.z)) < b.minZ - EPS || Math.min(ta.z, Math.min(tb.z, tc.z)) > b.maxZ + EPS)) continue;
            for (int i = 0; i < 3; i++) {
                Vector3d p = i == 0 ? ta : i == 1 ? tb : tc;
                Vector3d q = i == 0 ? tb : i == 1 ? tc : ta;
                if (b.closed && seen.add(p) && !allowed(p, allowed) && b.inside(p)) {
                    double depth = b.distance(p); if (depth > worst) { worst = depth; where = p; }
                }
                // Edge/surface crossings catch thin sheets and crossings with no interior vertices.
                if (!b.segmentOverlapsBounds(p, q)) continue;
                cand.clear();
                b.query(p, q, cand);
                if (cand.isEmpty()) continue;
                d.set(q).sub(p);
                for (int ci = 0, cn = cand.size(); ci < cn; ci++) {
                    var surface = cand.get(ci);
                    double t = surface.hit(p, d);
                    if (!(t > EPS && t < 1 - EPS)) continue;
                    var hit = new Vector3d(p).fma(t, d);
                    if (allowed(hit, allowed)) continue;
                    if (b.closed) {
                        // A segment along a solid's boundary may meet a side triangle, but never enters it.
                        // Probe on both sides of the hit; exact resting contact must have zero penetration.
                        double step = Math.min(Math.min(t, 1 - t) / 2, 1e-5 / d.length());
                        var before = new Vector3d(p).fma(t - step, d);
                        var after = new Vector3d(p).fma(t + step, d);
                        if (!(b.inside(before) && b.distance(before) > EPS)
                                && !(b.inside(after) && b.distance(after) > EPS)) continue;
                    }
                    var n = surface.normal(); double length = n.length();
                    double depth = Math.min(t, 1 - t) * Math.abs(d.dot(n)) / length;
                    if (depth > worst) { worst = depth; where = hit; }
                }
            }
        }
        return new Penetration(worst, where);
    }
    /** Signed clearance along support up, at the lowest rider skin points in that frame. */
    public static double gap(List<Vector3d> skin, Mesh support, Vector3d up) {
        double low = skin.stream().mapToDouble(p -> p.dot(up)).min().orElseThrow();
        double worst = 0; boolean found = false;
        for (var p : skin) if (p.dot(up) <= low + EPS) {
            double nearest = Double.NaN;
            for (var tri : support.triangles) {
                double t = tri.hit(p, up);
                if (Double.isFinite(t) && (!Double.isFinite(nearest) || Math.abs(t) < Math.abs(nearest))) nearest = t;
            }
            if (!Double.isFinite(nearest)) throw new IllegalArgumentException("no support triangle under lowest skin point");
            if (!found || Math.abs(nearest) > Math.abs(worst)) worst = -nearest;
            found = true;
        }
        // A rounded body can rest on a rim away from its globally lowest vertex.
        // Preserve penetration below the support; for positive clearance include
        // actual body-surface contacts instead of assuming support is a flat floor.
        if (worst > 0) for (var p : skin) worst = supportedGap(worst, support.distance(p));
        return worst;
    }
    /** Sufficient scalar observations for a compact contact-band replay (model units). */
    public static double supportedGap(double lowest, double contactDistance) {
        return lowest > 0 ? Math.min(lowest, contactDistance) : lowest;
    }
}

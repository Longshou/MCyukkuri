package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * What a form's own headwear hangs beside a strand: the quilt under a table board, or anything else that covers the upper part of the strand from outside.
 * Read from the drawn parts at rest, so a brim over the root is no outline. A strand rooted under it leaves below its hem and only then rises outside, clear
 * of the cloth and of the board over it. No Minecraft imports.
 */
public final class HangingCloth {
    /** Spacing of the points that stand for the drawn faces, model units. */
    private static final float STEP = .25f;
    /** A hem this much lower than beside the strand is the cloth coming down behind it. */
    private static final float DROP = 1;
    /** How far up from its lowest point the hem is, where its inner face is read. */
    private static final float HEM = 1;

    private final float[] points;

    /** Where what is hard of it is fastened to her, or null: it moves with that as a whole ({@link RigidParts}). */
    private final Vector3f fastened;

    private HangingCloth(float[] points, Vector3f fastened) { this.points = points; this.fastened = fastened; }

    /**
     * The cloth as drawn: the triangles of {@code ranges} (first vertex and count, one pair per part) of eight-float vertices, wrapped round her or not;
     * {@code fastened} is where a hard one sits on her ({@link RigidParts#fastened}), null for a soft one.
     * Null when nothing is drawn.
     */
    public static HangingCloth of(float[] vertices, List<int[]> ranges, boolean wrapped, Vector3f fastened) {
        var out = new ArrayList<Vector3f>();
        var corner = new Vector3f[]{new Vector3f(), new Vector3f(), new Vector3f()};
        for (var range : ranges) for (int first = range[0]; first + 2 < range[0] + range[1]; first += 3) {
            for (int c = 0; c < 3; c++) {
                int at = (first + c) * 8;
                corner[c].set(vertices[at], vertices[at + 1], vertices[at + 2]);
                if (wrapped) wrap(vertices[at], vertices[at + 1], vertices[at + 2], corner[c]);
            }
            float longest = Math.max(corner[0].distance(corner[1]), Math.max(corner[1].distance(corner[2]), corner[2].distance(corner[0])));
            int n = Math.max(1, (int) Math.ceil(longest / STEP));
            for (int i = 0; i <= n; i++) for (int j = 0; j <= n - i; j++) {
                float u = i / (float) n, v = j / (float) n;
                out.add(new Vector3f(corner[0]).mul(1 - u - v).add(corner[1].x * u + corner[2].x * v, corner[1].y * u + corner[2].y * v, corner[1].z * u + corner[2].z * v));
            }
        }
        if (out.isEmpty()) return null;
        var points = new float[out.size() * 3];
        for (int i = 0; i < out.size(); i++) { var p = out.get(i); points[i * 3] = p.x; points[i * 3 + 1] = p.y; points[i * 3 + 2] = p.z; }
        return new HangingCloth(points, fastened);
    }

    /**
     * Without its table the kotatsu quilt hangs on her: drawn in at the top and rounded over her head, its hem where it was. {@code point} is the posed
     * corner whose rest place is given.
     */
    public static void wrap(float restX, float restY, float restZ, Vector3f point) {
        float up = Math.clamp(restY / 11, 0, 1), narrow = 1 - .2f * up * up;
        point.x *= narrow;
        point.z = .6f + (point.z - .6f) * narrow;
        float x = restX / 9.2f, z = (restZ - .5f) / 7.8f;
        if (up > .95f) point.y += 1.1f * Math.max(0, 1 - x * x) * Math.max(0, 1 - z * z) - .12f * (x * x + z * z);
    }

    /**
     * The outline beside one strand: of the side {@code side} (-1 or 1), rooted at {@code pivot}, hanging at depth {@code z} and {@code half} thick to either
     * side of its middle. Null unless something hangs outward of it at least down to the height {@code covers}.
     */
    public Hem beside(float side, Vector3f pivot, float z, float half, float covers) {
        float root = side * pivot.x, low = Float.MAX_VALUE, inner = Float.MAX_VALUE, outer = -Float.MAX_VALUE, back = Float.MAX_VALUE;
        for (int i = 0; i < points.length; i += 3) if (beside(i, side, root, pivot.y, z, half)) low = Math.min(low, points[i + 1]);
        if (low > covers) return null;
        for (int i = 0; i < points.length; i += 3) {
            if (side * points[i] <= root) continue;
            // The inner face is the one at the hem: further up the cloth is drawn in toward the head, where no strand is lifted to.
            if (beside(i, side, root, pivot.y, z, half) && points[i + 1] < low + HEM) inner = Math.min(inner, side * points[i]);
            if (points[i + 1] >= low) outer = Math.max(outer, side * points[i]);
            else if (points[i + 2] > z && points[i + 1] < low - DROP) back = Math.min(back, points[i + 2]);
        }
        return new Hem(inner - half, outer + half, low - half, back - half);
    }
    /** Whether a point of the cloth hangs outward of the strand's root, below it and at the strand's depth. */
    private boolean beside(int i, float side, float root, float top, float z, float half) {
        return side * points[i] > root && points[i + 1] < top && Math.abs(points[i + 2] - z) <= half;
    }

    /** How near the cloth is to every place within {@code reach} of {@code root}, read once: strands are laid off it many times a frame. */
    public Near near(Vector3f root, float reach) { return new Near(points, fastened, root, reach); }

    /** Distances to the cloth on a grid round the root of a strand, up to {@link #FAR}. */
    public static final class Near {
        private static final float CELL = .4f, FAR = 2.6f;
        private final float x, y, z;
        private final int size;
        private final float[] far;
        /** Where it is fastened if it is hard, and so keeps its shape while she is squeezed inside it, or null. */
        final Vector3f fastened;
        private Near(float[] points, Vector3f fastened, Vector3f root, float reach) {
            this.fastened = fastened;
            size = (int) Math.ceil(2 * reach / CELL) + 2;
            x = root.x - reach; y = root.y - reach; z = root.z - reach;
            far = new float[size * size * size];
            float farR = FAR / CELL, farSq = farR * farR, invCell = 1f / CELL;
            var bestSq = new float[far.length];
            java.util.Arrays.fill(bestSq, farSq);
            int maxIdx = size - 1;
            for (int i = 0; i < points.length; i += 3) {
                float px = (points[i] - x) * invCell, py = (points[i + 1] - y) * invCell, pz = (points[i + 2] - z) * invCell;
                if (px + farR < 0 || px - farR > maxIdx || py + farR < 0 || py - farR > maxIdx || pz + farR < 0 || pz - farR > maxIdx) continue;
                int a0 = Math.max(0, (int) Math.floor(px - farR)), a1 = Math.min(maxIdx, (int) Math.ceil(px + farR));
                for (int a = a0; a <= a1; a++) {
                    float dx = a - px, dx2 = dx * dx;
                    if (dx2 >= farSq) continue;
                    float radYZ = (float) Math.sqrt(farSq - dx2);
                    int b0 = Math.max(0, (int) Math.floor(py - radYZ)), b1 = Math.min(maxIdx, (int) Math.ceil(py + radYZ));
                    int aBase = a * size;
                    for (int b = b0; b <= b1; b++) {
                        float dy = b - py, dxy2 = dx2 + dy * dy;
                        if (dxy2 >= farSq) continue;
                        float radZ = (float) Math.sqrt(farSq - dxy2);
                        int c0 = Math.max(0, (int) Math.floor(pz - radZ)), c1 = Math.min(maxIdx, (int) Math.ceil(pz + radZ));
                        int base = (aBase + b) * size;
                        for (int c = c0; c <= c1; c++) {
                            float dz = c - pz, d2 = dxy2 + dz * dz;
                            if (d2 < bestSq[base + c]) bestSq[base + c] = d2;
                        }
                    }
                }
            }
            for (int i = 0; i < far.length; i++) far[i] = bestSq[i] >= farSq ? FAR : Math.min(FAR, CELL * (float) Math.sqrt(bestSq[i]));
        }
        /** How far {@code p} is from the cloth. */
        public float distance(Vector3f p) {
            float px = (p.x - x) / CELL, py = (p.y - y) / CELL, pz = (p.z - z) / CELL;
            int a = (int) Math.floor(px), b = (int) Math.floor(py), c = (int) Math.floor(pz);
            if (a < 0 || b < 0 || c < 0 || a > size - 2 || b > size - 2 || c > size - 2) return FAR;
            float u = px - a, v = py - b, w = pz - c, sum = 0;
            for (int i = 0; i < 8; i++) sum += ((i & 1) == 0 ? 1 - u : u) * ((i & 2) == 0 ? 1 - v : v) * ((i & 4) == 0 ? 1 - w : w)
                    * far[((a + (i & 1)) * size + b + (i >> 1 & 1)) * size + c + (i >> 2)];
            return sum;
        }
    }

    /**
     * Where the middle of a strand may be, {@code x} counted outward from the head: inside {@code inner}, or below {@code low}, or past {@code outer}; and no
     * further back than {@code back}. Angles are degrees from hanging straight down.
     */
    public record Hem(float inner, float outer, float low, float back) {
        /** How far outward a piece of {@code length} from a joint may be lifted and still come out clear. */
        public float lift(float x, float y, float length) {
            if (x >= outer) return 180;
            float toInner = (inner - x) / length, below = y - low;
            // Above the hem: stay inside, or pass under the inner corner. Under it: end below the hem, or rise past the outer corner.
            return below > 0 ? Math.max(degrees(Math.asin(Math.clamp(toInner, -1, 1))), degrees(Math.atan2(inner - x, below)))
                    : Math.max(degrees(Math.acos(Math.clamp(below / length, -1, 1))), degrees(Math.atan2(outer - x, below)));
        }
        /** How far back a piece of {@code length} from a joint at depth {@code z} may swing before the cloth comes down there. */
        public float swing(float z, float length) { return degrees(Math.asin(Math.clamp((back - z) / length, 0, 1))); }
        private static float degrees(double radians) { return (float) Math.toDegrees(radians); }
    }
}

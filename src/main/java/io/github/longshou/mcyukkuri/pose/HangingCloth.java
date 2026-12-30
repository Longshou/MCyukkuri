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

    private HangingCloth(float[] points) { this.points = points; }

    /**
     * The cloth as drawn: the triangles of {@code ranges} (first vertex and count, one pair per part) of eight-float vertices, wrapped round her or not.
     * Null when nothing is drawn.
     */
    public static HangingCloth of(float[] vertices, List<int[]> ranges, boolean wrapped) {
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
        return new HangingCloth(points);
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

package io.github.longshou.mcyukkuri.pose;

import java.util.Arrays;
import org.joml.Vector2f;

/**
 * How a wide rigid brim gives way to a neighbour's hair and bow: it neither bends nor passes through them, the whole hat tips up
 * on that side about the far edge of its crown until the brim lies on top. A neighbour standing too tall for that leaves the hat
 * level. Lengths are model units of the hat's owner at rest. Shared by the client and the offline preview.
 */
public final class BrimTip {
    private static final int BEARINGS = 16;
    private static final float[] SIN = new float[BEARINGS], COS = new float[BEARINGS];
    static {
        for (int b = 0; b < BEARINGS; b++) {
            SIN[b] = (float)Math.sin(2 * Math.PI * b / BEARINGS);
            COS[b] = (float)Math.cos(2 * Math.PI * b / BEARINGS);
        }
    }
    private static final float CELL = 1;
    /** Degrees: the farthest a hat tips, and the span over which a taller neighbour stops tipping it. */
    private static final float LIMIT = 16, GIVE_UP = 24, HOPELESS = 34;
    /** The brim rests this far above what it lies on, and is fully tipped once the overlap is this deep. */
    private static final float GAP = .4f, RAMP = 2;
    /** The hat turns about the far edge of its crown, this share of the brim's sideways reach from the body axis. */
    private static final float HINGE = .57f;

    /** The brim's outline from above: how far it extends along each bearing. */
    private final float[] reach = new float[BEARINGS];
    private final float under, hinge;

    private BrimTip(float[] vertices, int[] brim) {
        float low = Float.POSITIVE_INFINITY;
        for (int r = 0; r < brim.length; r += 2) for (int i = brim[r]; i < brim[r] + brim[r + 1]; i++) {
            low = Math.min(low, vertices[i * 8 + 1]);
            for (int b = 0; b < BEARINGS; b++) reach[b] = Math.max(reach[b], vertices[i * 8] * SIN[b] + vertices[i * 8 + 2] * COS[b]);
        }
        under = low;
        hinge = HINGE * reach[BEARINGS / 4];
    }

    /** {@code brim} holds start/count pairs of the brim's parts; null for a head without one. */
    public static BrimTip of(float[] vertices, int[] brim) { return brim.length == 0 ? null : new BrimTip(vertices, brim); }

    /** The top of a head from above, one x,z,y point per cell; {@code parts} holds start/count pairs of its hair and ornaments. */
    public static float[] crown(float[] vertices, int[] parts) {
        int side = 64;
        var top = new float[side * side];
        Arrays.fill(top, Float.NEGATIVE_INFINITY);
        for (int r = 0; r < parts.length; r += 2) for (int i = parts[r] * 8; i < (parts[r] + parts[r + 1]) * 8; i += 24) {
            float longest = 0;
            for (int c = 0; c < 3; c++) {
                int a = i + c * 8, b = i + (c + 1) % 3 * 8;
                longest = Math.max(longest, (float)Math.hypot(vertices[a] - vertices[b], vertices[a + 2] - vertices[b + 2]));
            }
            int steps = Math.max(1, (int)Math.ceil(longest / CELL * 1.5f));
            for (int p = 0; p <= steps; p++) for (int q = 0; q <= steps - p; q++) {
                float a = p / (float)steps, b = q / (float)steps, c = 1 - a - b;
                int x = side / 2 + (int)Math.floor((vertices[i] * a + vertices[i + 8] * b + vertices[i + 16] * c) / CELL);
                int z = side / 2 + (int)Math.floor((vertices[i + 2] * a + vertices[i + 10] * b + vertices[i + 18] * c) / CELL);
                if (x < 0 || z < 0 || x >= side || z >= side) continue;
                top[x * side + z] = Math.max(top[x * side + z], vertices[i + 1] * a + vertices[i + 9] * b + vertices[i + 17] * c);
            }
        }
        var points = new float[top.length * 3];
        int n = 0;
        for (int k = 0; k < top.length; k++) if (top[k] > 0) {
            points[n++] = (k / side - side / 2 + .5f) * CELL;
            points[n++] = (k % side - side / 2 + .5f) * CELL;
            points[n++] = top[k];
        }
        return Arrays.copyOf(points, n);
    }

    /**
     * Add the tip one neighbour asks for to {@code tip}: degrees up toward x and toward z. The neighbour stands at x,y,z in the
     * owner's frame, turned by {@code turn} radians against it and {@code scale} times its size.
     */
    public void meet(float[] crown, float x, float y, float z, float turn, float scale, Vector2f tip) {
        float distance = (float)Math.hypot(x, z);
        if (distance == 0) return;
        float towardX = x / distance, towardZ = z / distance;
        float cos = (float)Math.cos(turn) * scale, sin = (float)Math.sin(turn) * scale;
        float degrees = 0;
        for (int i = 0; i < crown.length; i += 3) {
            float rise = crown[i + 2] * scale + y - under + GAP;
            if (rise <= 0) continue;
            float atX = crown[i] * cos - crown[i + 1] * sin + x, atZ = crown[i + 1] * cos + crown[i] * sin + z;
            float overlap = inside(atX, atZ);
            if (overlap <= 0) continue;
            float lean = (float)Math.toDegrees(Math.atan2(rise, hinge + atX * towardX + atZ * towardZ));
            degrees = Math.max(degrees, lean * Clips.smooth(overlap / RAMP));
        }
        degrees = Math.min(degrees, LIMIT) * (1 - Clips.smooth((degrees - GIVE_UP) / (HOPELESS - GIVE_UP)));
        tip.add(towardX * degrees, towardZ * degrees);
    }

    /** How deep a point lies inside the brim's outline; not positive outside it. */
    private float inside(float x, float z) {
        float depth = Float.POSITIVE_INFINITY;
        for (int b = 0; b < BEARINGS && depth > 0; b++) depth = Math.min(depth, reach[b] - x * SIN[b] - z * COS[b]);
        return depth;
    }

    /** Tip the worn hat's pose by {@code share}. A clip that tilts, takes or carries the hat, or lays the body down, keeps its own. */
    public void apply(float[] hat, float[] body, float share, Vector2f tip) {
        float degrees = tip.length();
        share *= 1 - Clips.smooth((float)Math.sqrt(hat[3] * hat[3] + hat[4] * hat[4] + hat[5] * hat[5] + body[3] * body[3] + body[5] * body[5]) / LIMIT);
        share *= 1 - Clips.smooth((float)Math.sqrt(hat[0] * hat[0] + hat[1] * hat[1] + hat[2] * hat[2]) / GAP / 8);
        if (degrees == 0 || share <= 0) return;
        float towardX = tip.x / degrees, towardZ = tip.y / degrees;
        degrees = Math.min(degrees, LIMIT) * share;
        double angle = Math.toRadians(degrees);
        float back = hinge * (1 - (float)Math.cos(angle));
        hat[0] -= towardX * back;
        hat[1] += hinge * (float)Math.sin(angle);
        hat[2] -= towardZ * back;
        hat[3] -= towardZ * degrees;
        hat[5] += towardX * degrees;
    }
}

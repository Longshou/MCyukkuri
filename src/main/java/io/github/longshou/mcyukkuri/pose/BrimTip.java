package io.github.longshou.mcyukkuri.pose;

import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * How a wide rigid brim gives way to the one its wearer lies against ({@link #embrace}); at any other time a hat sits as the clip
 * poses it and may pass through a neighbour a little. It neither bends nor passes through them: the whole hat is pushed
 * off them, sliding away over the head and tipping up on their side in one movement, just as far as it takes until every part of
 * them is either under the brim or beside it. Of two brims the one that lies over the other gives way and the other stays level
 * ({@link #over}). Everything is measured in the hat's own frame as posed, so a bow, a hop or a hat worn askew needs no rule of
 * its own. Lengths are model units of the hat's owner at rest. Shared by the client and the offline preview.
 */
public final class BrimTip {
    private static final int BEARINGS = 16, RAYS = 24;
    private static final float[] SIN = new float[BEARINGS], COS = new float[BEARINGS];
    private static final float[] RAY_SIN = new float[RAYS], RAY_COS = new float[RAYS];
    static {
        for (int b = 0; b < BEARINGS; b++) {
            SIN[b] = (float)Math.sin(2 * Math.PI * b / BEARINGS);
            COS[b] = (float)Math.cos(2 * Math.PI * b / BEARINGS);
        }
        for (int k = 0; k < RAYS; k++) {
            RAY_SIN[k] = (float)Math.sin(2 * Math.PI * k / RAYS);
            RAY_COS[k] = (float)Math.cos(2 * Math.PI * k / RAYS);
        }
    }
    /** A hat pushed as far as it goes is tipped this many degrees. */
    private static final float TIP = (float)Math.toRadians(16);
    /** Shares of the brim's sideways reach: how far a fully pushed hat has slid, how far from the body axis the far edge of the
     *  crown lies that it turns about, and the air left between the brim and what it lies on. */
    private static final float SLIDE = .36f, HINGE = .57f, GAP = .04f;
    /** Two hats nearer in size than this share are told apart by their owners, so growing siblings do not swap places. */
    private static final float ALIKE = .1f;

    /** The brim's outline from above: how far it extends along each bearing. */
    private final float[] reach = new float[BEARINGS];
    private final float under, hinge, slide, gap;
    private float widest;
    /** The bearings seen from the direction of the neighbour at hand: along it and across it. */
    private final float[] along = new float[BEARINGS], across = new float[BEARINGS];
    private final Vector3f point = new Vector3f(), other = new Vector3f();
    private final Matrix4f move = new Matrix4f(), inverse = new Matrix4f();

    private BrimTip(float[] vertices, int[] brim, float low) {
        for (int r = 0; r < brim.length; r += 2) for (int i = brim[r]; i < brim[r] + brim[r + 1]; i++)
            for (int b = 0; b < BEARINGS; b++) reach[b] = Math.max(reach[b], vertices[i * 8] * SIN[b] + vertices[i * 8 + 2] * COS[b]);
        for (float r : reach) widest = Math.max(widest, r);
        float side = reach[BEARINGS / 4];
        under = low;
        hinge = HINGE * side;
        slide = SLIDE * side;
        gap = GAP * side;
    }

    /** {@code brim} holds start/count pairs of the brim's parts. Null for a head without a flat brim, which a quilt worn as a hat is not. */
    public static BrimTip of(float[] vertices, int[] brim) {
        float low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY, side = 0;
        for (int r = 0; r < brim.length; r += 2) for (int i = brim[r]; i < brim[r] + brim[r + 1]; i++) {
            low = Math.min(low, vertices[i * 8 + 1]);
            high = Math.max(high, vertices[i * 8 + 1]);
            side = Math.max(side, vertices[i * 8]);
        }
        return side > 0 && high - low < side / 4 ? new BrimTip(vertices, brim, low) : null;
    }

    /** Whether two lie against each other in this clip: cheek to cheek, a parent and its young in a hug, an orphan leaning on
     *  one, a child sniffing at a newcomer, or two pushing each other. */
    public static boolean embrace(String clip) {
        return clip.startsWith("snuggle_") || clip.startsWith("kin_hug_") || clip.startsWith("kin_nestle_") || clip.startsWith("shy_lean")
                || clip.startsWith("sniff") || clip.equals("sumo_shove");
    }

    /** Whether the first of two hats that are free to give way lies over the second and so is the one that does: the larger, and of
     *  two alike the same one from both sides and in every frame. */
    public static boolean over(double size, int id, double otherSize, int otherId) {
        return Math.abs(size - otherSize) > ALIKE * Math.max(size, otherSize) ? size > otherSize : id > otherId;
    }

    // Every slab of a crown: the height of its top, the middle and radius of its outline, then its outline's points.
    private static final int SLAB = 4 + 2 * RAYS;
    private static final float STEP = .25f, FLUSH = .35f;

    /**
     * What a brim must clear of a head, as a stack of slabs from the top down, each the outline from above of everything at or
     * over its foot. {@code parts} holds start/count pairs. Slabs with nearly the same outline are one.
     */
    public static float[] crown(float[] vertices, int[] parts) {
        float top = 0;
        for (int r = 0; r < parts.length; r += 2) for (int i = parts[r]; i < parts[r] + parts[r + 1]; i++) top = Math.max(top, vertices[i * 8 + 1]);
        int levels = (int)Math.ceil(top / STEP), n = 0;
        var spans = new float[levels][RAYS];
        for (var span : spans) Arrays.fill(span, Float.NEGATIVE_INFINITY);
        for (int r = 0; r < parts.length; r += 2) for (int i = parts[r]; i < parts[r] + parts[r + 1]; i += 3) for (int c = 0; c < 3; c++) {
            int a = (i + c) * 8, b = (i + (c + 1) % 3) * 8;
            float y = vertices[a + 1], next = vertices[b + 1];
            if (y > 0) widen(spans[Math.min(levels - 1, (int)(y / STEP))], vertices[a], vertices[a + 2]);
            for (int level = Math.max(0, (int)Math.ceil(Math.min(y, next) / STEP)); level * STEP < Math.max(y, next); level++) {
                float t = (level * STEP - y) / (next - y);
                widen(spans[level], vertices[a] + (vertices[b] - vertices[a]) * t, vertices[a + 2] + (vertices[b + 2] - vertices[a + 2]) * t);
            }
        }
        var slabs = new float[SLAB * levels];
        var first = new float[RAYS];
        var span = new float[RAYS];
        Arrays.fill(span, Float.NEGATIVE_INFINITY);
        for (int level = levels - 1; level >= 0; level--) {
            for (int k = 0; k < RAYS; k++) span[k] = Math.max(span[k], spans[level][k]);
            float grown = n == 0 ? Float.POSITIVE_INFINITY : 0;
            for (int k = 0; k < RAYS && n > 0; k++) grown = Math.max(grown, span[k] - first[k]);
            if (grown > FLUSH) {
                System.arraycopy(span, 0, first, 0, RAYS);
                slabs[n++ * SLAB] = Math.min(top, (level + 1) * STEP);
            }
            outline(slabs, (n - 1) * SLAB, span);
        }
        return Arrays.copyOf(slabs, n * SLAB);
    }

    private static void widen(float[] span, float x, float z) {
        for (int k = 0; k < RAYS; k++) span[k] = Math.max(span[k], x * RAY_SIN[k] + z * RAY_COS[k]);
    }

    /** The outline reaching as far as {@code span} along every ray, as evenly spread points round its own middle. */
    private static void outline(float[] slabs, int at, float[] span) {
        float x = (span[RAYS / 4] - span[RAYS * 3 / 4]) / 2, z = (span[0] - span[RAYS / 2]) / 2, radius = 0;
        for (int k = 0; k < RAYS; k++) {
            float far = Float.POSITIVE_INFINITY;
            for (int j = 0; j < RAYS; j++) {
                float facing = RAY_SIN[j] * RAY_SIN[k] + RAY_COS[j] * RAY_COS[k];
                if (facing > .01f) far = Math.min(far, (span[j] - x * RAY_SIN[j] - z * RAY_COS[j]) / facing);
            }
            slabs[at + 4 + 2 * k] = x + far * RAY_SIN[k];
            slabs[at + 5 + 2 * k] = z + far * RAY_COS[k];
            radius = Math.max(radius, far);
        }
        slabs[at + 1] = x;
        slabs[at + 2] = z;
        slabs[at + 3] = radius;
    }

    /** What the neighbours of one hat ask of it this frame, and how far it is pushed as drawn: 0 to 1 along x and z of its own frame. */
    public static final class Push {
        /** The most a push grows in a tick: a neighbour walking up is followed at once, one that appears is met over a few ticks. */
        private static final double YIELD = .3;
        /** Ticks in which most of a push settles back. */
        private static final double SETTLE = 4;
        private final Vector2f asked = new Vector2f(), drawn = new Vector2f();
        private float minX, maxX, minZ, maxZ;
        private double at = Double.NaN;
        private boolean free;

        /** Start a frame. A hat that is not {@code free} to be pushed keeps a pose of its own, and the neighbours' hats give way to it. */
        public void begin(boolean free) {
            this.free = free;
            minX = maxX = minZ = maxZ = 0;
        }
        public boolean free() { return free; }
        /** Neighbours on one side ask together no more than the nearest of them; on opposite sides they hold each other off. */
        private void ask(float x, float z) {
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
        }
        /** Let the drawn push follow what was asked, up to {@code now} in ticks; a hat not drawn for a while is there at once. */
        public void follow(double now) {
            asked.set(minX + maxX, minZ + maxZ);
            if (asked.lengthSquared() > 1) asked.normalize();
            double ticks = now - at;
            if (ticks >= 0 && ticks < 20)
                drawn.lerp(asked, (float)(drawn.dot(asked) < asked.lengthSquared() ? Math.min(1, YIELD * ticks / drawn.distance(asked))
                        : 1 - Math.exp(-ticks / SETTLE)));
            else drawn.set(asked);
            if (drawn.lengthSquared() < 1e-6f) drawn.zero();
            at = now;
        }
        /** A frame in which no neighbour asks anything. */
        public void rest(boolean free, double now) {
            begin(free);
            follow(now);
        }
        public boolean settled() { return drawn.x == 0 && drawn.y == 0; }
        public float amount() { return drawn.length(); }
    }

    /**
     * How far the hat is the owner's to push, 0 to 1. A clip that tilts it far, takes it or carries it, or lays the body down keeps
     * its own pose. {@code head} and {@code hat} are the posed bones, {@code up} the hat's upright share in the world (1 when level).
     */
    public float free(Matrix4f head, Matrix4f hat, float up) {
        float moved = seat(head, point).distance(seat(hat, other)) / head.getScale(point).y;
        head.transformDirection(point.set(0, 1, 0));
        hat.transformDirection(other.set(0, 1, 0));
        return (1 - Clips.smooth((point.angle(other) / TIP - 1) / .75f)) * (1 - Clips.smooth((moved / slide - .7f) / .8f))
                * Clips.smooth((up - .6f) / .2f);
    }

    /** The middle of the brim's underside under {@code frame}. */
    public Vector3f seat(Matrix4f frame, Vector3f target) { return frame.transformPosition(target.set(0, under, 0)); }

    /**
     * Ask {@code push} for what one neighbour needs. {@code crowns} are the shapes of its crown and {@code frames} take each of
     * them into the hat's own rest frame. The first one is soft hair, pressed back to the far side of {@code press}, if any.
     */
    public void meet(float[][] crowns, Matrix4f[] frames, Vector3f press, Push push) {
        seat(frames[0], point);
        float distance = (float)Math.hypot(point.x, point.z);
        if (distance == 0) return;
        float x = point.x / distance, z = point.z / distance;
        for (int b = 0; b < BEARINGS; b++) {
            along[b] = x * SIN[b] + z * COS[b];
            across[b] = x * COS[b] - z * SIN[b];
        }
        float given = 0, back = press == null ? Float.NEGATIVE_INFINITY : press.x * x + press.z * z;
        for (int i = 0; i < crowns.length && given < 1; i++)
            if (crowns[i] != null) given = clear(crowns[i], frames[i], x, z, i == 0 ? back : Float.NEGATIVE_INFINITY, given);
        if (given > 0) push.ask(x * given, z * given);
    }

    /** The least push from {@code given} up that clears one shape. */
    private float clear(float[] crown, Matrix4f m, float x, float z, float press, float given) {
        float size = m.getScale(point).x, slope = (float)Math.hypot(m.m01(), m.m21()), floor = under - gap;
        float tan = (float)Math.tan(TIP * given), cos = (float)Math.cos(TIP * given);
        for (int s = 0; s < crown.length; s += SLAB) {
            float y = crown[s], px = m.m10() * y + m.m30(), py = m.m11() * y + m.m31(), pz = m.m12() * y + m.m32();
            float cx = crown[s + 1], cz = crown[s + 2], radius = crown[s + 3];
            if (py + m.m01() * cx + m.m21() * cz + radius * slope <= floor) continue;
            float middle = (px + m.m00() * cx + m.m20() * cz) * x + (pz + m.m02() * cx + m.m22() * cz) * z;
            if (middle - radius * size >= widest) continue;
            for (int k = s + 4; k < s + SLAB; k += 2) {
                float ox = crown[k], oz = crown[k + 1];
                float rise = py + m.m01() * ox + m.m21() * oz - floor;
                if (rise <= 0) continue;
                float ax = px + m.m00() * ox + m.m20() * oz, az = pz + m.m02() * ox + m.m22() * oz;
                float a = Math.max(ax * x + az * z, press);
                if (a >= widest || (a + hinge + slide * given) * tan >= rise) continue;
                float edge = edge(az * x - ax * z) + hinge;
                if (edge * cos - hinge - slide * given <= a) continue;
                float low = given, high = 1;
                for (int i = 0; i < 9; i++) {
                    float half = (low + high) / 2, angle = TIP * half;
                    if ((a + hinge + slide * half) * Math.tan(angle) >= rise || edge * Math.cos(angle) - hinge - slide * half <= a) high = half;
                    else low = half;
                }
                given = high;
                if (given == 1) return 1;
                tan = (float)Math.tan(TIP * given);
                cos = (float)Math.cos(TIP * given);
            }
        }
        return given;
    }

    /** How far the level brim extends toward the neighbour at {@code c} across. */
    private float edge(float c) {
        float far = Float.POSITIVE_INFINITY;
        for (int b = 0; b < BEARINGS; b++) if (along[b] > 1e-4f) far = Math.min(far, (reach[b] - c * across[b]) / along[b]);
        return far;
    }

    /** Move the posed bones {@code worn} of the hat on {@code hat} by {@code share} of the drawn push. */
    public void apply(Matrix4f[] world, int hat, int[] worn, float share, Push state) {
        float given = state.drawn.length();
        if (given * share == 0) return;
        float x = state.drawn.x / given, z = state.drawn.y / given;
        given *= share;
        move.set(world[hat]).translate(-x * (hinge + slide * given), under, -z * (hinge + slide * given))
                .rotate(TIP * given, -z, 0, x).translate(x * hinge, -under, z * hinge).mul(inverse.set(world[hat]).invert());
        for (int bone : worn) move.mul(world[bone], world[bone]);
    }
}

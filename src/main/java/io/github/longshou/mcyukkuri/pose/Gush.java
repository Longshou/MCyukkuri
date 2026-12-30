package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.joml.Vector3f;

/**
 * How filling is pressed out of a mouth: three heaves, each pushing a few soft lumps through the lips while the cheeks empty a step.
 * Everything follows from what the body really lost and how big it is; ages are in ticks from the moment it lost it. No Minecraft imports.
 */
public final class Gush {
    /** The mouth is forced open this long; then it hangs slack for {@link #SLACK_TICKS}. */
    public static final int OPEN_TICKS = 20, SLACK_TICKS = 20;
    /** How long a lump takes through the lips. */
    public static final float LIP_TICKS = 2.6f;
    private static final float[] HEAVES = {0, 6, 12};
    /** The share of its filling a body loses in an ordinary gush (SqueezeMarks.vomitLossUnits at full force and health). */
    private static final float USUAL_SHARE = .09f;
    private static final int USUAL_LUMPS = 10;
    /** Lump radii against the body's scale (blocks), the big ones first, and the heave each leaves on. */
    private static final float[] RADII = {.0727f, .0636f, .0568f, .05f, .0409f, .0386f, .0386f, .0341f, .0318f, .0295f};
    private static final int[] HEAVE_OF = {1, 0, 2, 1, 0, 1, 2, 0, 2, 1};

    /** {@code across}: its place between the corners of the mouth, -1..1; {@code push}, {@code side}: blocks a tick; {@code spin}: radians a tick. */
    public record Lump(float born, float radius, float across, float push, float side, Vector3f spin, long shape) {}

    private Gush() {}

    /** The lumps of a gush of {@code share} of all the filling a body of {@code scale} holds: more of them for more filling, bigger from a bigger body. */
    public static List<Lump> lumps(long seed, float share, float scale) {
        var random = new Random(seed);
        int count = Math.clamp(Math.round(USUAL_LUMPS * share / USUAL_SHARE), 3, 16);
        float size = scale * Math.clamp((float) Math.cbrt(share / USUAL_SHARE * USUAL_LUMPS / count), .75f, 1.15f);
        float force = Math.clamp((float) Math.sqrt(share / USUAL_SHARE), .7f, 1.4f) * (float) Math.sqrt(scale / .55f);
        var perHeave = new int[HEAVES.length];
        var out = new ArrayList<Lump>(count);
        for (int i = 0; i < count; i++) {
            int kind = i % RADII.length, heave = HEAVE_OF[kind], place = perHeave[heave]++;
            float across = place == 0 ? (random.nextFloat() - .5f) * .5f : (random.nextBoolean() ? 1 : -1) * (.35f + .3f * random.nextFloat());
            out.add(new Lump(HEAVES[heave] + place * 1.3f, RADII[kind] * size * (.92f + .16f * random.nextFloat()), across,
                    (.016f + .018f * random.nextFloat()) * force, (float) random.nextGaussian() * .008f * force,
                    new Vector3f(-.15f - .35f * random.nextFloat(), .4f * random.nextFloat() - .2f, .6f * random.nextFloat() - .3f), random.nextLong()));
        }
        return out;
    }

    /** How hard the body lurches, 0..1: once on each heave. */
    public static float heave(float age) {
        if (age < -4 || age > OPEN_TICKS + 4) return 0;
        float sum = 0;
        for (float at : HEAVES) { float d = (age - at - 1.4f) / 1.8f; sum += (float) Math.exp(-d * d); }
        return sum < .004f ? 0 : sum;
    }

    /** What is left in the cheeks of a mouthful, 1..0, a step less with each heave. */
    public static float cheeks(float age) {
        float left = 1;
        for (float at : HEAVES) left -= ease((age - at) / 3.2f) / HEAVES.length;
        return Math.max(0, left);
    }

    /** How far the filling stands in the open mouth, 0..1. */
    public static float pool(float age) { return ease((age + .4f) / 2.6f) * (1 - ease((age - OPEN_TICKS + 3) / 3)); }

    /** A lump's width and height against its round self {@code age} ticks after it hit the ground: it flops, quivers, sinks and is gone at {@link #HEAP_TICKS}. */
    public static Vector3f heap(float age, Vector3f out) {
        float s = age / 20, sunk = ease((s - .4f) / 1.8f), gone = ease((age - HEAP_TICKS * .4f) / (HEAP_TICKS * .6f));
        float wide = 1.32f + .18f * ease(s / .15f) + .2f * sunk;
        float high = (.4f + .3f * (float) (Math.exp(-s * 9) * Math.cos(s * 26)) - .17f * sunk) * (1 - gone);
        return out.set(wide, high, wide);
    }
    public static final int HEAP_TICKS = 260;

    /** How wide the splat under a heap has run by then, against its full width. */
    public static float spread(float age) { return .5f + .25f * ease(age / 3) + .25f * ease((age - 6) / 38); }

    public static float ease(float q) {
        q = Math.clamp(q, 0, 1);
        return q * q * (3 - 2 * q);
    }

    // ---- the shape of a lump: a ball of flat facets with folds, as squeezed paste has

    /** Corners of the round ball (unit vectors) and its facets, three corner indices each, wound outward. */
    private static final Vector3f[] BALL;
    private static final int[] FACETS;
    static {
        float t = (1 + (float) Math.sqrt(5)) / 2;
        var points = new ArrayList<Vector3f>();
        for (float[] p : new float[][]{{-1, t, 0}, {1, t, 0}, {-1, -t, 0}, {1, -t, 0}, {0, -1, t}, {0, 1, t}, {0, -1, -t}, {0, 1, -t}, {t, 0, -1}, {t, 0, 1}, {-t, 0, -1}, {-t, 0, 1}})
            points.add(new Vector3f(p[0], p[1], p[2]).normalize());
        int[] facets = {0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11, 1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6, 7, 1, 8,
                3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9, 4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1};
        for (int round = 0; round < 2; round++) {
            var middles = new java.util.HashMap<Long, Integer>();
            var finer = new int[facets.length * 4];
            int at = 0;
            for (int f = 0; f < facets.length; f += 3) {
                int a = facets[f], b = facets[f + 1], c = facets[f + 2];
                int x = middle(points, middles, a, b), y = middle(points, middles, b, c), z = middle(points, middles, c, a);
                for (int corner : new int[]{a, x, z, b, y, x, c, z, y, x, y, z}) finer[at++] = corner;
            }
            facets = finer;
        }
        BALL = points.toArray(Vector3f[]::new);
        FACETS = facets;
    }
    private static int middle(List<Vector3f> points, java.util.Map<Long, Integer> middles, int a, int b) {
        return middles.computeIfAbsent((long) Math.min(a, b) << 32 | Math.max(a, b), key -> {
            points.add(new Vector3f(points.get(a)).add(points.get(b)).normalize());
            return points.size() - 1;
        });
    }

    public static int[] facets() { return FACETS; }

    /** The corners of one lump of radius about one. */
    public static Vector3f[] shape(long seed) {
        var random = new Random(seed);
        var folds = new Vector3f[8];
        var high = new float[8];
        var sharp = new float[8];
        for (int i = 0; i < folds.length; i++) {
            folds[i] = new Vector3f((float) random.nextGaussian(), (float) random.nextGaussian(), (float) random.nextGaussian()).normalize();
            high[i] = .25f + .3f * random.nextFloat();
            sharp[i] = 4 + 5 * random.nextFloat();
        }
        float longer = 1 + .25f * random.nextFloat(), mean = 0;
        var out = new Vector3f[BALL.length];
        for (int v = 0; v < BALL.length; v++) {
            float r = 1;
            for (int i = 0; i < folds.length; i++) r += high[i] * (float) Math.exp(sharp[i] * (BALL[v].dot(folds[i]) - 1));
            out[v] = new Vector3f(BALL[v]).mul(r);
            mean += r / BALL.length;
        }
        for (var p : out) p.div(mean).mul(1, 1, longer);
        return out;
    }
}

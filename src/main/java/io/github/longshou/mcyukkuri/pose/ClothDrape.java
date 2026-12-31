package io.github.longshou.mcyukkuri.pose;

import org.joml.Vector3f;

/**
 * A small wet cloth under a hand: a square sheet that lies on what is really drawn there, hangs a little over where nothing is, trails behind the way it is
 * rubbed and gathers into a twisted roll while it is wrung. No Minecraft imports.
 */
public final class ClothDrape {
    /** Corners along one side of the sheet. */
    public static final int CORNERS = 11;
    /** Half its width, how far off the skin it lies, how far its free edge hangs down at most and how far round a corner it feels for the surface (blocks). */
    private static final float HALF = .17f, OFF = .008f, HANGS = .075f, FEELS = .05f;

    public final Vector3f[] points = new Vector3f[CORNERS * CORNERS];
    private final float[] height = new float[points.length], other = new float[points.length];

    public ClothDrape() { for (int i = 0; i < points.length; i++) points[i] = new Vector3f(); }

    /**
     * Lays the sheet out round {@code middle}. {@code out} is the way off the skin, {@code along} the way the arm points; {@code trail} (blocks, along the skin)
     * is how far its edges are behind; {@code wrung} 0..1.
     */
    public void lay(HandTouch.Surface drawn, Vector3f middle, Vector3f out, Vector3f along, Vector3f trail, float wrung) {
        var v = new Vector3f(along).fma(-along.dot(out), out);
        if (v.lengthSquared() < 1e-6f) v.set(Math.abs(out.y) < .9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0)).fma(-v.set(0, 1, 0).dot(out), out);
        v.normalize();
        var u = v.cross(out, new Vector3f());
        java.util.Arrays.fill(height, -HANGS);
        float reach = HALF + FEELS;
        for (int i = 0, k = 0; i < drawn.count(); i++, k += 3) {
            float dx = drawn.points()[k] - middle.x, dy = drawn.points()[k + 1] - middle.y, dz = drawn.points()[k + 2] - middle.z;
            float a = dx * u.x + dy * u.y + dz * u.z, b = dx * v.x + dy * v.y + dz * v.z;
            if (Math.abs(a) > reach || Math.abs(b) > reach) continue;
            float h = dx * out.x + dy * out.y + dz * out.z;
            // The far side of the body, or a hat that stands up beside the hand, is not what it lies on.
            if (h < -HANGS || h > .06f) continue;
            int low = cell(a - FEELS), high = cell(a + FEELS), from = cell(b - FEELS), to = cell(b + FEELS);
            for (int x = low; x <= high; x++) for (int y = from; y <= to; y++) height[y * CORNERS + x] = Math.max(height[y * CORNERS + x], h);
        }
        // Cloth does not break over an edge: it is drawn along by its neighbours, never into the skin.
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < CORNERS; y++) for (int x = 0; x < CORNERS; x++) {
                float sum = 0;
                int n = 0;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (nx >= 0 && ny >= 0 && nx < CORNERS && ny < CORNERS) { sum += height[ny * CORNERS + nx]; n++; }
                }
                other[y * CORNERS + x] = Math.max(height[y * CORNERS + x], sum / n);
            }
            System.arraycopy(other, 0, height, 0, height.length);
        }
        float open = 1 - wrung;
        for (int y = 0; y < CORNERS; y++) for (int x = 0; x < CORNERS; x++) {
            float a = 2f * x / (CORNERS - 1) - 1, b = 2f * y / (CORNERS - 1) - 1, edge = Math.max(a * a, b * b);
            // Little folds where it bunches up before the way it goes.
            float fold = .012f * edge * (float) Math.sin(9 * a + 5 * b) * Math.min(1, trail.length() * 12);
            float h = Math.max(height[y * CORNERS + x] + OFF, height[y * CORNERS + x] + OFF + fold) * open;
            float roll = 2.6f * wrung * b + (float) Math.PI * a * wrung, thin = HALF * (1 - .8f * wrung);
            float across = wrung > 0 ? thin * a * (open + wrung * (float) Math.cos(roll)) : HALF * a, lift = wrung * thin * .9f * (float) Math.sin(roll);
            points[y * CORNERS + x].set(middle).fma(across, u).fma(HALF * b * (1 + .15f * wrung), v).fma(h + lift, out).fma(-edge * open, trail);
        }
    }
    private static int cell(float at) { return Math.clamp(Math.round((at / HALF + 1) / 2 * (CORNERS - 1)), 0, CORNERS - 1); }
}

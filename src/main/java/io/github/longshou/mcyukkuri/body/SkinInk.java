package io.github.longshou.mcyukkuri.body;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * The pixel pictures of filling that lie on a body's own skin: the ragged edge of skin split by a squeeze, what is left at the
 * mouth, what stands in the open mouth. Each is cut out of the triangles the body is drawn with, so it bends with them and never
 * leaves them. No Minecraft imports: the game and the offline pictures lay the same ones.
 */
public final class SkinInk {
    /** One folder per filling palette (standards/yukkuri-library/drafts/body-marks/squeeze-paint/author.py). */
    public static final String TEXTURE_DIR = "textures/filling/";
    /** How far it lies off the skin, over the lift every projected wound has; the run at the mouth lies over a split it crosses. */
    private static final float LIFT = .014f, MOUTH_LIFT = .02f;
    private static final float CRACK_TEXEL = .1f, MOUTH_TEXEL_U = .1275f, MOUTH_TEXEL_V = .143f;

    /** What brings a picture out: it is there with its wound, or comes with the stain or with the filling in the mouth. */
    public enum Shows { ALWAYS, STAIN, POOL }

    /** One laid picture; it is drawn in {@code bands} strips so that it can come out strip by strip. */
    public record Decal(WoundInk.Plane plane, String picture, Shows shows, int bands, float lift) {
        /** The share (0..1) at which strip {@code band}, counted from the top, is out: a run comes down, a mouth fills from below. */
        public float from(int band) {
            return switch (shows) {
                case ALWAYS -> 0;
                case STAIN -> bands == 1 ? .02f : (band + 1f) / bands;
                case POOL -> (float) (bands - band) / bands;
            };
        }
    }

    private SkinInk() {}

    /** Skin split by a squeeze, along {@link BodyWound#crackAngle}: one fine line with an edge of filling, longer and wider with the wound's own severity. */
    public static Decal crack(WoundSurface mesh, BodyWound wound) {
        float size = Math.min(1, wound.size()) * CRACK_TEXEL / 2;
        String picture = "crack_" + Math.clamp(wound.severity(), 1, 3) + ((wound.triangle() / 3 & 1) == 0 ? "a" : "b");
        var n = mesh.normal(wound.triangle());
        var side = WoundSurface.tangent(n);
        var along = new Vector3f(side).mul((float) Math.cos(wound.crackAngle())).fma((float) Math.sin(wound.crackAngle()), new Vector3f(n).cross(side));
        if (along.y < 0) along.negate();
        return new Decal(new WoundInk.Plane(mesh, wound.origin(), along, 26 * size, 46 * size), picture, Shows.ALWAYS, 1, LIFT);
    }

    /** Filling at this mouth: it runs from one corner over the chin, has touched the other corner, and stands in the open mouth. */
    public static List<Decal> mouth(WoundSurface mesh, Vector3f mouth) {
        var out = new ArrayList<Decal>(3);
        add(out, mesh, mouth.x + 1.02f, mouth.y - 1.72f, 8, 24, "chin", Shows.STAIN, 12);
        add(out, mesh, mouth.x - 1.11f, mouth.y - .53f, 7, 6, "mouth_right", Shows.STAIN, 1);
        add(out, mesh, mouth.x, mouth.y - .38f, 14, 9, "pool", Shows.POOL, 9);
        return out;
    }

    private static void add(List<Decal> out, WoundSurface mesh, float x, float y, int wide, int high, String picture, Shows shows, int bands) {
        var hit = mesh.ray(new Vector3f(x, y, -24), new Vector3f(0, 0, 1), null, List.of());
        if (hit == null) return;
        out.add(new Decal(new WoundInk.Plane(mesh, new BodyWound.Site(hit.triangle(), hit.u(), hit.v()), new Vector3f(0, 1, 0),
                wide * MOUTH_TEXEL_U / 2, high * MOUTH_TEXEL_V / 2), picture, shows, bands, MOUTH_LIFT));
    }

    /**
     * Whether a face card's rest corner lies on the body's own skin, given as {@code count} model vertices of eight numbers from
     * {@code start}: a corner of a card that sticks out past a rounding carries no ink.
     */
    public static boolean onSkin(float[] vertices, int start, int count, Vector3f p) {
        for (int i = start * 8; i < (start + count) * 8; i += 24) {
            float ax = vertices[i], ay = vertices[i + 1], bx = vertices[i + 8] - ax, by = vertices[i + 9] - ay, cx = vertices[i + 16] - ax, cy = vertices[i + 17] - ay;
            float det = bx * cy - by * cx;
            if (Math.abs(det) < 1e-9f) continue;
            float x = p.x - ax, y = p.y - ay, u = (x * cy - y * cx) / det, v = (bx * y - by * x) / det;
            if (u < -1e-4f || v < -1e-4f || u + v > 1.0001f) continue;
            float z = vertices[i + 2] + u * (vertices[i + 10] - vertices[i + 2]) + v * (vertices[i + 18] - vertices[i + 2]);
            if (Math.abs(z - p.z) < .3f) return true;
        }
        return false;
    }
}

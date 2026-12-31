package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * One wipe with a wet cloth, from the hand's landing to its leaving: it rubs one place to and fro, slides on over the skin to a second, comes off to be wrung
 * out, rubs a third and ends with two dabs. The places are where the dirt is as far as the hand gets round the body, then cheek, brow and belly. Places are
 * directions from the middle of the body: {@code turn} degrees round it from the side the hand comes from (positive toward the face), {@code up} degrees over
 * level. No Minecraft imports.
 */
public final class WipeCourse {
    /** A place on the body to rub. */
    public record Area(float turn, float up) {}

    /** Where the cloth is at one moment, how it moves (degrees a tick), how hard it is pressed on (0..1), and how far it is wrung (0..1, off the skin then). */
    public record At(float turn, float up, float turning, float rising, float press, float wrung) {}

    /**
     * The hand goes no farther round the body than this from its own side, toward the face and toward the back, and no lower. Only one who stands before the
     * face gets to the far cheek ({@code FACING}).
     */
    public static final float FACING = 124, FORE = 78, REAR = 62, LOWEST = -38, HIGHEST = 48;
    /** Under a hat's brim it goes no higher. */
    private static final float BRIM = 8;
    private static final Area CHEEK = new Area(12, -16), BROW = new Area(38, 34), BELLY = new Area(44, -34);
    /** Two of dirt this near each other (degrees) are one place. */
    private static final float NEAR = 26;
    /** One stroke there and back, and how far it goes to either side and up. */
    private static final float STROKE = 8, WIDE = 19, HIGH = 6;
    /** When the parts end, in ticks since the cloth is on the skin: first place, on the way, second, wringing, third, and the dabs. */
    private static final float FIRST = 17, SLID = 24, SECOND = 36, WRUNG = 46, THIRD = 56;
    public static final int TICKS = 65;
    private static final float DAB = (TICKS - THIRD) / 2;

    public final List<Area> areas;

    private WipeCourse(List<Area> areas) { this.areas = areas; }

    /** The course over this dirt (nearest first is not needed), {@code brim}: something wide sits on the head; {@code facing}: the one who wipes stands on the side of its face. */
    public static WipeCourse over(List<Area> dirt, boolean brim, boolean facing) {
        var out = new ArrayList<Area>();
        for (var each : dirt) add(out, each, brim, facing);
        for (var each : List.of(CHEEK, BROW, BELLY, new Area(-24, -20))) add(out, each, brim, facing);
        return new WipeCourse(List.copyOf(out.subList(0, 3)));
    }
    private static void add(List<Area> out, Area area, boolean brim, boolean facing) {
        var at = new Area(Math.clamp(area.turn, -REAR + WIDE, (facing ? FACING : FORE) - WIDE), Math.clamp(area.up, LOWEST + HIGH, (brim ? BRIM : HIGHEST) - HIGH));
        for (var other : out) if (Math.hypot(at.turn - other.turn, at.up - other.up) < NEAR) return;
        out.add(at);
    }

    /** The cloth {@code s} ticks after it came down. */
    public At at(float s) {
        var now = raw(s);
        var next = raw(s + .5f);
        return new At(now[0], now[1], (next[0] - now[0]) * 2, (next[1] - now[1]) * 2, now[2], now[3]);
    }

    private float[] raw(float s) {
        s = Math.clamp(s, 0, TICKS);
        Area one = areas.get(0), two = areas.get(1), three = areas.get(2);
        if (s < FIRST) return rub(one, s, FIRST, 1);
        if (s < SLID) return between(one, two, (s - FIRST) / (SLID - FIRST), .7f, 0);
        if (s < SECOND) return rub(two, s - SLID, SECOND - SLID, 1);
        if (s < WRUNG) {
            float x = (s - SECOND) / (WRUNG - SECOND), off = smooth(x / .3f) * (1 - smooth((x - .7f) / .3f));
            return between(two, three, x, 1 - smooth(x / .15f) * (1 - smooth((x - .85f) / .15f)), off);
        }
        if (s < THIRD) return rub(three, s - WRUNG, THIRD - WRUNG, 1);
        float x = (s - THIRD) % DAB / DAB;
        return new float[]{three.turn, three.up, .35f + .9f * (float) Math.sin(Math.PI * x), 0};
    }
    /** To and fro along the skin, a little higher on the way back; it starts and ends in the middle of the place. */
    private static float[] rub(Area area, float s, float length, float press) {
        float ends = Math.min(1, Math.min(s, length - s) / 2.5f);
        double phase = 2 * Math.PI * s / (length / Math.max(1, Math.round(length / STROKE)));
        return new float[]{area.turn + WIDE * ends * (float) Math.sin(phase), area.up + HIGH * ends * (float) Math.sin(2 * phase), press * (.75f + .25f * ends), 0};
    }
    private static float[] between(Area a, Area b, float x, float press, float wrung) {
        float t = smooth(x);
        return new float[]{a.turn + (b.turn - a.turn) * t, a.up + (b.up - a.up) * t, press, wrung};
    }
    private static float smooth(float x) {
        float v = Math.clamp(x, 0, 1);
        return v * v * (3 - 2 * v);
    }

    /** The place on the body a direction points at (as the hand comes from {@code from}), and the way out from it. */
    static HandTouch.Spot spot(float turn, float up, HandTouch.From from, HandTouch.Frame body) {
        var way = way(turn, up, from);
        // A rounded block: its corners stand out farther than an ellipse's.
        float x = Math.abs(way.x), y = Math.abs(way.y), z = Math.abs(way.z), round = 1 / (float) Math.cbrt(x * x * x + y * y * y + z * z * z);
        var out = new Vector3f().fma(way.x, body.across()).fma(way.y * 1.15f, body.up()).fma(way.z, body.back()).normalize();
        return new HandTouch.Spot(body.at(way.x * round, way.y * round, way.z * round), out);
    }
    private static Vector3f way(float turn, float up, HandTouch.From from) {
        // Positive goes from the hand's side toward the face, whichever side that is.
        double base = Math.atan2(from.side(), from.front()), sign = from.side() >= 0 ? -1 : 1, a = base + sign * Math.toRadians(turn), e = Math.toRadians(up);
        return new Vector3f((float) (Math.cos(e) * Math.sin(a)), (float) Math.sin(e), (float) (-Math.cos(e) * Math.cos(a)));
    }
    /** The way back: the place of a point given in half sizes of the body ({@code x} toward +X, {@code z} toward its back). */
    public static Area area(float x, float y, float z, HandTouch.From from) {
        double base = Math.atan2(from.side(), from.front()), sign = from.side() >= 0 ? -1 : 1, a = Math.toDegrees(sign * (Math.atan2(x, -z) - base));
        return new Area((float) (a - 360 * Math.rint(a / 360)), (float) Math.toDegrees(Math.atan2(y, Math.hypot(x, z))));
    }
    /** When the cloth last passes nearest to this place: dirt there is gone from then on. */
    public float passes(Area dirt) {
        float best = Float.MAX_VALUE, when = TICKS;
        for (float s = 0; s < THIRD; s += .5f) {
            var at = raw(s);
            if (at[3] > .2f) continue;
            float far = (float) Math.hypot(at[0] - dirt.turn, at[1] - dirt.up);
            // It takes more than one pass: the last of those equally near.
            if (far <= best + 2) { best = Math.min(best, far); when = s; }
        }
        return when;
    }
}

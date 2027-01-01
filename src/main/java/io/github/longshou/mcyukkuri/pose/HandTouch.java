package io.github.longshou.mcyukkuri.pose;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A player's hand that touches a body standing on its own: when it is there, where it goes over the skin, how it comes to rest on what
 * is really drawn there (skin, hair, hat) and how the body gives to it. One path for every kind and size: nothing here knows a species.
 * Times are game ticks since the arm set out; body directions are the model's (+X the side Marisa's braid hangs on, +Y up, -Z its face). No Minecraft imports.
 */
public final class HandTouch {
    /** What the hand does, with the ticks it takes to get there, stays and goes back in. */
    public enum Kind {
        STROKE(6, 28, 9), WIPE(6, WipeCourse.TICKS, 8), KNEAD(7, 66, 8), FEED(6, 3, 8), FLICK(7, 2, 7), DRESS(6, 18, 8);

        public final int reach, stay, leave;

        Kind(int reach, int stay, int leave) {
            this.reach = reach;
            this.stay = stay;
            this.leave = leave;
        }

        public int total() { return reach + stay + leave; }
        /** Whether what is asked of the server waits until the hand is there: the food is at the lips, the cloth on the skin, the finger at the brow, the hat in the hand. */
        public boolean actsOnContact() { return this != STROKE && this != KNEAD; }
    }

    /** Where on the body: the top of the head (or of a flat hat), the cheek below a hat that comes to a point, the lips, the brow, the side of its ornament. */
    public enum Place { CROWN, CHEEK, MOUTH, BROW, BRIM }

    /** How the body gives to the hand: shares of its height the top goes sideways (+X) and forward (-Z), and how much taller it stands. */
    public record Lean(float side, float front, float rise) {
        public static final Lean NONE = new Lean(0, 0, 0);
        public boolean still() { return side == 0 && front == 0 && rise == 0; }

        /** The feet stay where they are and the top goes over, as a soft body leans; a body that reaches up gets as much thinner. */
        public Matrix4f matrix() {
            float up = 1 + rise, wide = 1 / (float) Math.sqrt(up);
            return new Matrix4f(wide, 0, 0, 0, side, up, -front, 0, 0, 0, wide, 0, 0, 0, 0, 1);
        }
    }

    /**
     * Which side of the body the hand comes from, level and of length one: {@code side} toward the model's +X, {@code front} toward its face. One that turns
     * under the hand takes the hand over its cheek to the back of its head and on, never through itself.
     */
    public record From(float side, float front) {
        /** The arm's side and the way to its player, both as (toward +X, toward the face): the hand lands between the two, nearer the arm. */
        public static From of(float armSide, float armFront, float playerSide, float playerFront) {
            float side = .86f * armSide + .5f * playerSide, front = .86f * armFront + .5f * playerFront, length = (float) Math.hypot(side, front);
            return new From(side / length, front / length);
        }
    }

    /** One pass of a stroking hand there and back, and one press of a kneading one. */
    private static final float PASS = 14, PRESS = 13.2f;
    /** The most a body leans to a hand (the tangent of some eight degrees) and stretches up to it. */
    private static final float MOST = .15f, RISE = .06f;
    /** Ticks a body looks after a hand it wanted more of. */
    private static final int LONGING = 14;
    /** What is worn on the head comes to a point when it stands higher over it than this many half heights of the body. */
    private static final float POINTED = 1.9f;
    /** A head whose half width is less than the hand's half width through this is smaller than the hand. */
    private static final float SMALL = .55f;
    /** Nearer than this (blocks) before the eyes a body is held up to them. */
    private static final float CLOSE = .8f;

    private HandTouch() {}

    /** How far the arm is on its way: 0 at the player's side, 1 on the body. */
    public static float share(Kind kind, float t) {
        if (t <= 0 || t >= kind.total()) return 0;
        if (t < kind.reach) return smooth(t / kind.reach);
        float left = kind.total() - t;
        return left >= kind.leave ? 1 : smooth(left / kind.leave);
    }

    /**
     * Where the hand is over its place, in half sizes of the body: on the crown sideways (away from the arm's side is negative) and toward the back, on the
     * cheek toward the back and up. A stroke goes with the hair, from the brow back, and lightly forward again.
     */
    public static float[] over(Kind kind, Place place, float t) {
        float s = Math.clamp(t - kind.reach, 0, kind.stay);
        return switch (kind) {
            case STROKE -> {
                double phase = 2 * Math.PI * s / PASS;
                float along = (float) Math.cos(phase);
                yield place == Place.CROWN ? new float[]{.06f * (float) Math.sin(phase), -.12f - .34f * along}
                        : new float[]{.1f * (float) Math.sin(phase), .02f + .16f * along};
            }
            // It rolls the little one under the hand, one way and then the other.
            case KNEAD -> new float[]{.24f * rolled(t), .16f - .07f * pressed(t)};
            // The wipe has a course of its own (WipeCourse).
            case WIPE, FEED, FLICK, DRESS -> new float[]{0, 0};
        };
    }

    /** How hard a kneading hand presses (0..1): slowly down, held a moment and quicker up, the presses not all alike. */
    public static float pressed(float t) {
        float s = t - Kind.KNEAD.reach;
        if (s <= 0 || s >= Kind.KNEAD.stay) return 0;
        int press = (int) (s / PRESS);
        float x = s / PRESS - press;
        return (press % 2 == 0 ? .82f : 1) * smooth(x / .42f) * (1 - smooth((x - .6f) / .4f));
    }
    /** Which way (-1..1) it rolls what it kneads. */
    private static float rolled(float t) {
        float s = Math.clamp(t - Kind.KNEAD.reach, 0, Kind.KNEAD.stay);
        return (float) Math.sin(Math.PI * s / PRESS) * Math.min(1, (Kind.KNEAD.stay - s) / 8);
    }
    /** How the little one gives in the kneading: rolled over to the side the hand goes, and its cheeks out as the hand comes down. */
    public static SqueezeDeform.Wring kneaded(float t) { return new SqueezeDeform.Wring(9 * rolled(t), 5 * rolled(t - 2), pressed(t)); }

    /** How far the finger stands off the brow before it snaps, in half sizes of the body. */
    public static float cocked(Kind kind, float t) {
        return kind != Kind.FLICK || t >= kind.reach ? 0 : .3f * smooth(Math.min(1, (kind.reach - t) / 1.5f));
    }

    /**
     * How the body gives: one that likes the hand ({@code welcome} up to 1) pushes into it, goes along with each pass and stretches after it when it
     * leaves; one that does not (down to -1) draws off as the hand comes, holds still under it and only comes back once it is gone.
     */
    public static Lean lean(Kind kind, Place place, From from, float welcome, float t) {
        if (welcome == 0 || t <= 0) return Lean.NONE;
        float w = Math.min(1, Math.abs(welcome)) * MOST, there = share(kind, t);
        if (welcome < 0) {
            // It sees the hand coming and is off before it lands, and takes its time to trust the air again.
            float off = t < kind.reach ? smooth(Math.min(1, t / (kind.reach * .7f))) : smooth(1 - Math.clamp((t - kind.reach - kind.stay) / 20f, 0, 1));
            return new Lean(-from.side * w * off * (place == Place.CHEEK ? 1.1f : .6f), -from.front * w * off * (place == Place.CHEEK ? .7f : 1.6f), 0);
        }
        if (kind == Kind.FLICK || kind == Kind.KNEAD) return Lean.NONE;
        float after = kind.reach + kind.stay, gone = t - after;
        var with = under(kind, place, from, w, welcome * RISE, Math.min(t, after));
        if (gone <= 0) return with;
        if (gone >= LONGING) return Lean.NONE;
        // The hand goes and the body goes after it a little, then sinks back.
        float x = gone / LONGING, stays = 1 - smooth(x), longing = (float) Math.sin(Math.PI * x) * stays;
        return new Lean(with.side * stays + from.side * w * .3f * longing, with.front * stays + from.front * w * 1.6f * longing, with.rise * stays + welcome * RISE * .8f * longing);
    }

    /** The lean of one that likes it while the hand is on it. */
    private static Lean under(Kind kind, Place place, From from, float w, float rise, float t) {
        var over = over(kind, place, t);
        float press = smooth(Math.clamp((t - kind.reach * .6f) / 5f, 0, 1));
        // It leans into the cloth and is rocked by every stroke.
        if (kind == Kind.WIPE) {
            float rocked = .22f * (float) Math.sin(2 * Math.PI * (t - kind.reach) / 8.5f);
            return new Lean(from.side * w * press * (.85f + rocked), from.front * w * press * (.7f - rocked), .3f * rise * press);
        }
        return place == Place.CHEEK
                ? new Lean(from.side * w * press * (.9f + over[1]), from.front * w * .6f * press, 0)
                : new Lean(from.side * w * (.5f + over[0]) * press, -over[1] * w * 1.1f * press, rise * press);
    }

    /** How long after the arm set out the body still answers to it. */
    public static int lasts(Kind kind) { return kind.reach + kind.stay + Math.max(20, kind.leave); }

    static float smooth(float x) {
        float v = Math.clamp(x, 0, 1);
        return v * v * (3 - 2 * v);
    }

    /** The body's own frame as it is drawn: its middle, unit axes and half sizes along them. */
    public record Frame(Vector3f middle, Vector3f across, Vector3f up, Vector3f back, float halfWidth, float halfHeight, float halfDepth) {
        public Vector3f at(float x, float y, float z) {
            return new Vector3f(middle).fma(x * halfWidth, across).fma(y * halfHeight, up).fma(z * halfDepth, back);
        }
        Vector3f way(float x, float y, float z) { return new Vector3f().fma(x, across).fma(y, up).fma(z, back).normalize(); }
        /** How far a point lies along each axis from the middle, in half sizes. */
        public Vector3f shares(float x, float y, float z) {
            float dx = x - middle.x, dy = y - middle.y, dz = z - middle.z;
            return new Vector3f((dx * across.x + dy * across.y + dz * across.z) / halfWidth, (dx * up.x + dy * up.y + dz * up.z) / halfHeight,
                    (dx * back.x + dy * back.y + dz * back.z) / halfDepth);
        }
    }

    /** What is drawn of the body, as points of its surface ({@code xyz} triples). */
    public record Surface(float[] points, int count) {}

    /**
     * Where a stroke goes on this body: over the crown, unless what it wears there comes to a point or the hand ({@code half}: half its width) is bigger than the
     * whole head; those are stroked on the cheek, a small one with the fingertips.
     */
    public static Place strokePlace(Surface drawn, Frame body, float half) {
        return half > SMALL * body.halfWidth || pointed(drawn, body) ? Place.CHEEK : Place.CROWN;
    }
    /** Whether what it wears on its head comes to a point. */
    public static boolean pointed(Surface drawn, Frame body) {
        float top = 1;
        for (int i = 0; i < drawn.count; i++) {
            var s = body.shares(drawn.points[i * 3], drawn.points[i * 3 + 1], drawn.points[i * 3 + 2]);
            if (Math.abs(s.x) < .6f && Math.abs(s.z) < .6f) top = Math.max(top, s.y);
        }
        return top - 1 > POINTED;
    }
    /** Whether something wide sits on its head, that a hand on the brow would come under. */
    public static boolean brimmed(Surface drawn, Frame body) {
        for (int i = 0; i < drawn.count; i++) {
            var s = body.shares(drawn.points[i * 3], drawn.points[i * 3 + 1], drawn.points[i * 3 + 2]);
            if (s.y > .75f && s.y < 1.7f && s.z < -1.22f) return true;
        }
        return false;
    }

    /** The outward way of the skin where the hand rests, and the point of the body it is over (before it has come down on anything). */
    public record Spot(Vector3f at, Vector3f out) {}

    /** Where the cloth is on this body at this moment of its course. */
    public static Spot spot(WipeCourse course, From from, float t, Frame body) {
        var at = course.at(t - Kind.WIPE.reach);
        return WipeCourse.spot(at.turn(), at.up(), from, body);
    }

    /** {@code mark}: the lips, or the middle of the ornament for {@link Place#BRIM}. */
    public static Spot spot(Kind kind, Place place, From from, float t, Frame body, Vector3f mark) {
        var over = over(kind, place, t);
        return switch (place) {
            case CROWN -> new Spot(body.at(from.side * .14f + over[0], 1, over[1]), new Vector3f(body.up));
            case CHEEK -> new Spot(body.at(.95f * from.side + over[0] * from.front, -.42f + over[1], -.95f * from.front + over[0] * from.side),
                    body.way(from.side, .1f, -from.front));
            case MOUTH -> new Spot(new Vector3f(mark), body.way(0, 0, -1));
            // The ornament takes the hand along as it goes up.
            case BRIM -> new Spot(new Vector3f(mark).fma(from.side * body.halfWidth, body.across).fma(-from.front * body.halfDepth, body.back), body.way(from.side, .1f, -from.front));
            case BROW -> new Spot(body.at(from.side * .58f, .62f, -(2 * from.front) * (1 + cocked(kind, t))), body.way(from.side * .4f, .45f, -2 * from.front));
        };
    }

    /**
     * Where the arm comes from in the first person, in the eyes' own frame: to the arm's side, up and ahead. Always out of the picture, and so that the arm leaves the face to be seen.
     * One held up to the eyes ({@code far} blocks before them) is touched from beside it: an arm from below would lie across the picture.
     */
    public static Vector3f shoulder(Place place, float far) {
        if (far < CLOSE) return new Vector3f(1.1f, place == Place.CROWN || place == Place.BRIM ? -.05f : -.4f, far);
        return switch (place) {
            case CROWN, BRIM -> new Vector3f(.7f, -.6f, .3f);
            case CHEEK -> new Vector3f(.6f, -.68f, .3f);
            case MOUTH -> new Vector3f(.3f, -.7f, .3f);
            case BROW -> new Vector3f(.95f, -.25f, .25f);
        };
    }

    /** A hand at rest: the middle of the arm's end, the arm's frame (+Y runs to the hand), and how far off the spot the hand had to stay. */
    public record Rest(Vector3f tip, Matrix3f turn, float rise, float contact) {}

    /**
     * Lays the straight arm from {@code shoulder} on the surface at {@code spot}: it comes in along the outward way until any part of it touches, so it neither
     * floats nor goes into skin, hair or hat. Where the forearm would touch first, the elbow gives way until the hand does.
     */
    public static Rest rest(Surface drawn, Spot spot, Vector3f shoulder, float halfX, float halfZ, float pad) {
        var elbow = new Vector3f(shoulder);
        Rest best = null;
        for (int tries = 0; tries < 7; tries++) {
            var tip = new Vector3f(spot.at).fma(halfZ, spot.out);
            Matrix3f turn = null;
            float rise = 0, contact = 0;
            // The arm turns a little as its end goes out: twice is enough for it to settle.
            for (int settle = 0; settle < 3; settle++) {
                var to = new Vector3f(tip);
                turn = frame(to.sub(elbow), spot.out);
                float length = tip.distance(elbow);
                var met = meet(drawn, spot, turn, halfX, halfZ, length);
                rise = met[0] + pad;
                contact = met[1];
                tip.set(spot.at).fma(rise, spot.out);
            }
            var rest = new Rest(tip, turn, rise, contact);
            if (best == null || rest.rise < best.rise - 1e-4f) best = rest;
            if (contact > -2.2f * halfZ) return rest;
            elbow.fma(1.2f * halfZ, spot.out);
        }
        return best;
    }

    /** The arm's frame: +Y along it, one flat side turned to the skin. */
    static Matrix3f frame(Vector3f along, Vector3f out) {
        var y = along.normalize(new Vector3f());
        var x = y.cross(out, new Vector3f());
        if (x.lengthSquared() < 1e-5f) y.cross(Math.abs(y.y) < .9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0), x);
        x.normalize();
        return new Matrix3f(x, y, x.cross(y, new Vector3f()));
    }

    /** How far out along the spot's way the arm's end is when the first point of the surface touches the arm, and where along the arm that is (0 its end). */
    private static float[] meet(Surface drawn, Spot spot, Matrix3f turn, float halfX, float halfZ, float length) {
        var out = turn.transformTranspose(new Vector3f(spot.out));
        float ox = out.x, oy = out.y, oz = out.z;
        float invOx = Math.abs(ox) < 1e-5f ? 0 : 1f / ox;
        float invOy = Math.abs(oy) < 1e-5f ? 0 : 1f / oy;
        float invOz = Math.abs(oz) < 1e-5f ? 0 : 1f / oz;
        float sx = spot.at.x, sy = spot.at.y, sz = spot.at.z;
        float rise = Float.NEGATIVE_INFINITY, contact = 0;
        float x0 = turn.m00, x1 = turn.m01, x2 = turn.m02, y0 = turn.m10, y1 = turn.m11, y2 = turn.m12, z0 = turn.m20, z1 = turn.m21, z2 = turn.m22;
        float[] pts = drawn.points;
        for (int i = 0, n = drawn.count, k = 0; i < n; i++, k += 3) {
            float dx = pts[k] - sx, dy = pts[k + 1] - sy, dz = pts[k + 2] - sz;
            float px = dx * x0 + dy * x1 + dz * x2, py = dx * y0 + dy * y1 + dz * y2, pz = dx * z0 + dy * z1 + dz * z2;
            float from = Float.NEGATIVE_INFINITY, to = Float.POSITIVE_INFINITY;
            if (invOx == 0) {
                if (px <= -halfX || px >= halfX) continue;
            } else {
                float a = (px - halfX) * invOx, b = (px + halfX) * invOx;
                if (a < b) { from = a; to = b; } else { from = b; to = a; }
            }
            if (invOy == 0) {
                if (py <= -length || py >= 0) continue;
            } else {
                float a = py * invOy, b = (py + length) * invOy;
                if (a < b) { if (a > from) from = a; if (b < to) to = b; } else { if (b > from) from = b; if (a < to) to = a; }
                if (from >= to) continue;
            }
            if (invOz == 0) {
                if (pz <= -halfZ || pz >= halfZ) continue;
            } else {
                float a = (pz - halfZ) * invOz, b = (pz + halfZ) * invOz;
                if (a < b) { if (a > from) from = a; if (b < to) to = b; } else { if (b > from) from = b; if (a < to) to = a; }
            }
            if (from < to && to > rise) {
                rise = to;
                contact = py - to * oy;
            }
        }
        return rise == Float.NEGATIVE_INFINITY ? new float[]{halfZ, 0} : new float[]{rise, contact};
    }
}

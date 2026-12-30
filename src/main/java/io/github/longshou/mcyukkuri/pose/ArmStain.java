package io.github.longshou.mcyukkuri.pose;

import java.util.List;
import org.joml.Vector3f;

/**
 * Filling on the skin of a player's arm. The arm is the plain box of the player model; its sides are unrolled into one strip
 * ({@code around} it, {@code along} it from the shoulder), and what reaches past the end of the arm folds over onto it. So a stain
 * lies on the arm's own surface and bends over its edges. Lengths are in blocks. No Minecraft imports.
 */
public record ArmStain(float around, float along, float radius) {
    /** The box of an arm: half its two widths and how far its end is from the shoulder. */
    public record Box(float halfX, float halfZ, float end) {
        float girth() { return 4 * (halfX + halfZ); }
    }

    /** One flat piece of a stain on a face of the arm: its corners, their place in the picture (0..1), the way the face looks. */
    @FunctionalInterface
    public interface Piece { void lay(Vector3f[] corners, float[] u, float[] v, Vector3f normal); }

    /** The stain a lump of {@code lump} leaves where it touches the arm at {@code touch} (arm space, the end of the arm at {@code +y}). */
    public static ArmStain at(Box box, Vector3f touch, float lump) {
        float x = Math.clamp(touch.x, -box.halfX, box.halfX), z = Math.clamp(touch.z, -box.halfZ, box.halfZ);
        // The side it is nearest to; over the end of the arm it is as far past the edge as it is in from that side.
        float[] deep = {box.halfZ + z, box.halfX - x, box.halfZ - z, box.halfX + x};
        int side = 0;
        for (int i = 1; i < 4; i++) if (deep[i] < deep[side]) side = i;
        float around = switch (side) {
            case 0 -> box.halfX + x;
            case 1 -> 2 * box.halfX + box.halfZ + z;
            case 2 -> 3 * box.halfX + 2 * box.halfZ - x;
            default -> 4 * box.halfX + 3 * box.halfZ - z;
        };
        float along = touch.y >= box.end - .004f ? box.end + deep[side] : Math.max(0, touch.y);
        return new ArmStain(around, along, Math.clamp(lump * 1.4f, .04f, .08f));
    }

    /** Whether filling at {@code other} runs into this stain. */
    public boolean meets(Box box, ArmStain other) {
        float girth = box.girth(), a = Math.abs(around - other.around);
        a = Math.min(a, girth - a);
        float reach = Math.max(radius, other.radius) * .8f;
        return a * a + (along - other.along) * (along - other.along) < reach * reach;
    }

    /** This stain with another run into it: most of that lies on what is there already. */
    public ArmStain with(ArmStain other) {
        return new ArmStain(around, along, Math.min(.11f, (float) Math.sqrt(radius * radius + .3f * other.radius * other.radius)));
    }

    /**
     * Lays the part {@code u0..u1}, {@code v0..v1} of its picture on the arm, moved {@code down} toward the hand; {@code v} runs from the
     * shoulder to the end of the arm.
     */
    public void lay(Box box, float u0, float u1, float v0, float v1, float down, Piece out) {
        float girth = box.girth();
        float left = around + (2 * u0 - 1) * radius, right = around + (2 * u1 - 1) * radius;
        float high = along + (2 * v0 - 1) * radius + down, low = along + (2 * v1 - 1) * radius + down;
        if (right <= left || low <= high || right - left > girth) return;
        float turn = (float) Math.floor(left / girth) * girth;
        float start = turn;
        for (int face = 0; face < 8 && start < right; face++) {
            float wide = 2 * ((face & 1) == 0 ? box.halfX : box.halfZ), s0 = Math.max(left, start), s1 = Math.min(right, start + wide);
            if (s1 > s0) {
                float a0 = s0 - start - wide / 2, a1 = s1 - start - wide / 2;
                float ua = u0 + (u1 - u0) * (s0 - left) / (right - left), ub = u0 + (u1 - u0) * (s1 - left) / (right - left);
                strip(box, face & 3, a0, a1, ua, ub, high, low, v0, v1, false, out);
                strip(box, face & 3, a0, a1, ua, ub, high, low, v0, v1, true, out);
            }
            start += wide;
        }
    }

    private static void strip(Box box, int face, float a0, float a1, float ua, float ub, float high, float low, float v0, float v1, boolean past, Piece out) {
        float deepest = box.end + ((face & 1) == 0 ? box.halfZ : box.halfX);
        float y0 = past ? Math.max(high, box.end) : Math.max(high, 0), y1 = past ? Math.min(low, deepest) : Math.min(low, box.end);
        if (y1 <= y0) return;
        float va = v0 + (v1 - v0) * (y0 - high) / (low - high), vb = v0 + (v1 - v0) * (y1 - high) / (low - high);
        out.lay(new Vector3f[]{point(box, face, a0, y0), point(box, face, a1, y0), point(box, face, a1, y1), point(box, face, a0, y1)},
                new float[]{ua, ub, ub, ua}, new float[]{va, va, vb, vb}, past ? new Vector3f(0, 1, 0) : normal(face));
    }

    private static Vector3f normal(int face) {
        return switch (face) { case 0 -> new Vector3f(0, 0, -1); case 1 -> new Vector3f(1, 0, 0); case 2 -> new Vector3f(0, 0, 1); default -> new Vector3f(-1, 0, 0); };
    }

    /** {@code a}: along the face from its middle; a {@code y} past the end lies that far in over the end of the arm. */
    private static Vector3f point(Box box, int face, float a, float y) {
        float in = Math.max(0, y - box.end), at = Math.min(y, box.end);
        return switch (face) {
            case 0 -> new Vector3f(a, at, -box.halfZ + in);
            case 1 -> new Vector3f(box.halfX - in, at, a);
            case 2 -> new Vector3f(-a, at, box.halfZ - in);
            default -> new Vector3f(-box.halfX + in, at, -a);
        };
    }

    /** An arm as it holds a body: where its shoulder end is and its three directions, {@code y} toward the hand. */
    public record Placed(boolean right, Vector3f shoulder, Vector3f x, Vector3f y, Vector3f z) {
        private Vector3f local(Vector3f point) {
            var d = new Vector3f(point).sub(shoulder);
            return new Vector3f(d.dot(x), d.dot(y), d.dot(z));
        }
    }
    /** Where a falling lump touches an arm first: which arm, where on it (arm space) and after how many ticks. */
    public record Touch(boolean right, Vector3f at, int after) {}

    /** The first arm a lump of {@code radius} falls on that leaves {@code from} with {@code velocity} (blocks a tick); null when it passes them all. */
    public static Touch fall(Box box, List<Placed> arms, Vector3f from, Vector3f velocity, float radius) {
        var at = new Vector3f(from);
        var speed = new Vector3f(velocity);
        float near = radius + .045f;            // it clings to the chin and spreads as it brushes past
        for (int tick = 0; tick < 16; tick++) {
            for (int part = 0; part < 4; part++) {
                for (var arm : arms) {
                    var p = arm.local(at);
                    if (Math.abs(p.x) < box.halfX + near && Math.abs(p.z) < box.halfZ + near && p.y > 0 && p.y < box.end + near)
                        return new Touch(arm.right, p, tick);
                }
                at.fma(.25f, speed);
            }
            speed.y -= Gush.GRAVITY;
            speed.mul(Gush.DRAG);
        }
        return null;
    }
}

package io.github.longshou.mcyukkuri.pose;

import java.util.List;
import java.util.function.ToDoubleFunction;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A strand that hangs on each side of the face, in the hands (BRAID.md, 成对的侧束：像尾巴和长耳朵). It moves as an animal's tail or a lop ear does: it
 * hangs by its own weight along the cheek, inside a hand that lies there. A strike lifts it for a moment: its root leans to where it will go, the tip hooks
 * over by itself, the bend runs up to the root; then the weight takes it, root first, down through hanging and a little past it, the tip last. The two sides take
 * turns and are never each other's mirror image. How high and how slow follows from the length and the weight of the strand ({@link StruggleLimbs.Lash}).
 */
final class SideStrands {
    /** How far a big strike lifts the tip, by the bend of all its joints, in degrees; how far the root leans ahead of it. */
    private static final float LIFT = 108, LEAN = 4;
    /** Seconds after the tip has struck in which the lifted root begins to fall, how much later its tip does, how long it takes to get clear of an arm it lay on, and how long a strand of {@link #LONG} units falls. */
    private static final float CLEARS = .2f, UP = .28f, TRAIL = .10f, FALL = .24f, LONG = 8;
    /** How far in it is moved at most to hang inside a hand, in degrees, and from how many on it counts as held in there. */
    static final float INSIDE = 26, ALONE = 28, HELD = 8;
    /** The share of its half thickness by which it keeps off the skin and off the hand: hair gives. */
    private static final float SKIN = 1, HAND = .9f;
    /** A wide strand is pressed flat by the hand: no more of it than this counts, of one of a pair and of a single one. */
    private static final float WIDE = 1.25f, LOOSE = 1.6f;
    /** It goes in round the front of the cheek: so much forward for one part in. */
    private static final float ROUND = .9f;

    private final StruggleLimbs.Limb limb;
    private final ToDoubleFunction<Vector3f> skin;
    private final Vector3f root;
    /** What lies behind each joint at rest: its way, half its thickness and how far its end is off the skin. */
    private final Vector3f[] piece;
    private final float[] thick, room;
    private final float slow;
    private final Vector3f at = new Vector3f(), end = new Vector3f(), way = new Vector3f(), spot = new Vector3f(), drawn = new Vector3f();
    private final Quaternionf turn = new Quaternionf();

    SideStrands(StruggleLimbs.Limb limb, Rig.Bone[] bones, float[] thick, ToDoubleFunction<Vector3f> skin) {
        this.limb = limb; this.thick = thick; this.skin = skin;
        int n = limb.bones.length;
        root = new Vector3f(bones[limb.bones[0]].x, bones[limb.bones[0]].y, bones[limb.bones[0]].z);
        piece = new Vector3f[n];
        room = new float[n];
        float length = 0;
        for (int k = 0; k < n; k++) {
            piece[k] = new Vector3f(limb.end[k]).sub(bones[limb.bones[k]].x, bones[limb.bones[k]].y, bones[limb.bones[k]].z);
            room[k] = (float) skin.applyAsDouble(limb.end[k]);
            length += limb.length[k];
        }
        slow = (float) Math.sqrt(length / LONG);
    }

    /** The turn of a joint against the head: as far as {@code out} and {@code fore} say together, straight to where they point. */
    static Quaternionf aim(float side, float out, float fore, Quaternionf turn) {
        float x = fore * Compose.DEGREES, z = side * out * Compose.DEGREES, angle = (float) Math.sqrt(x * x + z * z);
        return angle < 1e-5f ? turn.identity() : turn.rotationAxis(angle, x / angle, 0, z / angle);
    }

    /** How far in it has to hang (degrees) so that no hand is in it; the arms are in the space of the drawn body, {@code head} carries the strand. */
    float inside(Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, List<StruggleLimbs.ArmBox> arms) {
        if (free(0, head, squeeze, frame, arms)) return 0;
        // A single thick one is not squeezed in at the face for a hand it cannot get clear of.
        float low = 0, high = limb.paired ? INSIDE : ALONE;
        for (int step = 0; step < 7; step++) {
            float middle = (low + high) / 2;
            if (free(middle, head, squeeze, frame, arms)) high = middle; else low = middle;
        }
        return high;
    }
    private boolean free(float in, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, List<StruggleLimbs.ArmBox> arms) {
        for (int k = 0; k < piece.length; k++) { limb.out[k] = -in * lean(k); limb.fore[k] = ROUND * in * lean(k); }
        clear(in);
        at.set(root);
        for (int k = 0; k < piece.length; k++) {
            at.add(aim(limb.side, limb.out[k], limb.fore[k], turn).transform(piece[k], way));
            squeeze.warp(frame, head.transformPosition(at, drawn));
            if (k > 0) for (var arm : arms) if (arm.depth(drawn, HAND * Math.min(limb.paired ? WIDE : LOOSE, thick[k])) > 0) return false;
        }
        return true;
    }
    /** What a joint takes of the way in: the root little, and the end hangs down again. */
    private float lean(int k) { return .25f + .75f * StruggleLimbs.smooth(limb.along[k] / .3f) - .3f * StruggleLimbs.smooth((limb.along[k] - .55f) / .4f); }

    /** Lays the strand on the skin where it would sink into it: every piece is turned off it along the skin's own outward way. */
    private void clear(float in) {
        float held = Math.min(1, in / HELD);
        at.set(root);
        for (int k = 0; k < piece.length; k++) {
            float need = StruggleLimbs.mix(Math.min(room[k], SKIN * thick[k]), SKIN * thick[k], limb.paired ? held : 1), length = Math.max(1, limb.length[k]);
            for (int step = 0; step < (limb.paired ? 3 : 8); step++) {
                at.add(aim(limb.side, limb.out[k], limb.fore[k], turn).transform(piece[k], way), end);
                // A piece lies on the skin with its end or with its middle.
                float here = (float) skin.applyAsDouble(end), half = k == 0 ? here : (float) skin.applyAsDouble(at.lerp(end, .5f, spot));
                if (half < here) here = half; else spot.set(end);
                float deep = need - here;
                if (deep <= .01f) break;
                off(skin, spot, here, drawn);
                float more = (float) Math.toDegrees(Math.min(.35f, deep / length));
                limb.out[k] += limb.side * drawn.x * more;
                limb.fore[k] -= drawn.z * more;
            }
            at.set(end);
        }
    }

    /** The way off the skin, level, at a point that is {@code here} from it. */
    static Vector3f off(ToDoubleFunction<Vector3f> skin, Vector3f at, float here, Vector3f out) {
        float x = (float) skin.applyAsDouble(out.set(at.x + .1f, at.y, at.z)) - here, z = (float) skin.applyAsDouble(out.set(at.x, at.y, at.z + .1f)) - here;
        return out.set(x, 0, z).div(Math.max(1e-4f, (float) Math.sqrt(x * x + z * z)));
    }

    /**
     * Where every joint is in this frame. {@code clock} is this strand's own; {@code share} says how much of each strike it takes, {@code in} how far in it
     * hangs; the head tilts by {@code pitch} and {@code roll}, and what hangs stays plumb under it. {@code height} is the share of its lift it has room for.
     * With {@code from} before {@code to} it does not strike: it is swung up over the arm at the one and comes back at the other (seconds of its clock), and
     * something else moves it in between.
     */
    void strike(SqueezeStruggle.Rhythm r, int which, float clock, float[] share, float in, float pitch, float roll, float height, float from, float to) {
        var b = r.burst();
        int n = piece.length;
        float pace = b.pace(), held = Math.min(1, in / HELD), hard = StruggleLimbs.force(r) * limb.lash.size(), jerk = r.timid() ? 1.55f : 1.5f;
        float gather = StruggleLimbs.gathered(r, r.clock()) * StruggleLimbs.DRAWN * (.5f + .5f * r.strength()) * limb.lash.size();
        float quiver = r.timid() ? 3 * StruggleLimbs.raised(b, clock, 1) * (float) Math.sin(r.seconds() * Math.PI * 2 * 8 + which) : 0;
        float bent = 0, own = 0;
        for (int k = 0; k < n; k++) {
            float q = limb.along[k], plumb = .8f * q;
            bent += limb.share[k];
            own += limb.tip[k];
            limb.out[k] = -in * lean(k) - plumb * limb.side * roll;
            limb.fore[k] = ROUND * in * lean(k) - plumb * pitch;
            float idle = own * (quiver - gather + StruggleLimbs.TWITCH * b.force() * Math.max(.7f, limb.lash.size()) * StruggleLimbs.twitch((clock - pace * StruggleLimbs.WAVE * (1 - q) - b.jerk()) / pace));
            add(k, idle, 1, held, 20);
            for (int i = 0; i < share.length; i++) {
                float since = (clock - b.at()[i]) / pace, size = b.size()[i], force = hard * share[i];
                if (i == 0) add(k, k > 1 ? 0 : LEAN * limb.lash.size() * share[0] * StruggleLimbs.smooth((r.clock() + b.gather()) / (.4f * b.gather())) * (1 - StruggleLimbs.smooth((since - .3f) / .2f)), 1, held, 20);
                if (since <= 0 || share[i] == 0 || from < to) continue;
                float up = StruggleLimbs.smooth((since - StruggleLimbs.ALONE - StruggleLimbs.WAVE * (1 - q)) / .12f) * fall((since - UP - TRAIL * q) / (FALL * slow));
                // A small strike is a flick of the tip alone: what it lifts shrinks faster than that.
                float most = height * LIFT * (.55f + .45f * size) * (r.timid() ? .6f : 1) * force * share[i];
                float whip = StruggleLimbs.mix(StruggleLimbs.WHIP, StruggleLimbs.WHIP_MOST, size) * jerk * force * whip(since - StruggleLimbs.WAVE * (1 - q));
                // Round the hand: up in front of it, outward over it if it comes that high, and back down in front of it.
                float high = StruggleLimbs.smooth((most - 30) / 40) * StruggleLimbs.smooth((since - .02f) / .34f) * (1 - StruggleLimbs.smooth((since - UP - .5f * TRAIL) / (.9f * FALL * slow)));
                float lean = b.way()[i] * (10 + 24 * r.chance(b.number(), 50 + i)), over = 5 + 35 * r.chance(b.number(), 70 + 2 * i + which);
                float toward = StruggleLimbs.mix(lean, StruggleLimbs.mix(90, over, high), held);
                add(k, bent * most * up + (k == 0 ? 5 * force * up : 0), 1, held, toward);
                add(k, own * whip, 1, held, toward);
            }
        }
        if (from < to && clock > from) {
            // Off the arm it goes forward while it is still up, and falls in front of it.
            float since = (clock - from) / pace, off = (clock - to) / pace, down = off - CLEARS;
            bent = own = 0;
            for (int k = 0; k < n; k++) {
                float q = limb.along[k], over = StruggleLimbs.smooth((since - .02f) / .28f) * (1 - StruggleLimbs.smooth(off / CLEARS));
                bent += limb.share[k];
                own += limb.tip[k];
                float up = StruggleLimbs.smooth((since - StruggleLimbs.ALONE - StruggleLimbs.WAVE * (1 - q)) / .12f) * fall((down - TRAIL * q) / (FALL * slow));
                float tip = StruggleLimbs.WHIP_MOST * (StruggleLimbs.line(since - StruggleLimbs.WAVE * (1 - q), 0, 0, .08f, 1, .3f, 0) + StruggleLimbs.line(down - .1f * q, 0, 0, .12f, .45f, .28f, -.3f, .44f, .08f, .56f, 0));
                add(k, (bent * LIFT * up + own * tip) * hard, 1, held, StruggleLimbs.mix(90, 12, over));
            }
        }
        for (int k = 0; k < n; k++) {
            float most = k == 0 ? StruggleLimbs.ROOT : StruggleLimbs.CURLED, all = (float) Math.hypot(limb.out[k], limb.fore[k]);
            if (all > most) { limb.out[k] *= most / all; limb.fore[k] *= most / all; }
            if (k == 0) continue;
            float x = limb.out[k] - limb.out[k - 1], z = limb.fore[k] - limb.fore[k - 1], bend = (float) Math.hypot(x, z);
            if (bend > StruggleLimbs.JOINT) { limb.out[k] = limb.out[k - 1] + x * StruggleLimbs.JOINT / bend; limb.fore[k] = limb.fore[k - 1] + z * StruggleLimbs.JOINT / bend; }
        }
        clear(in);
    }
    /** Turns a joint {@code degrees} up toward {@code to} (0 outward, 90 forward). Below hanging there is the cheek: it swings past along it. */
    private void add(int k, float degrees, float share, float held, float to) {
        float x = (float) Math.cos(Math.toRadians(to)), z = (float) Math.sin(Math.toRadians(to));
        if (degrees < 0) { x = StruggleLimbs.mix(.3f, 1, held); z = StruggleLimbs.mix(Math.signum(z) * .95f, 0, held); }
        limb.out[k] += share * degrees * x;
        limb.fore[k] += share * degrees * z;
    }
    /** What is left of a lift when it falls: faster and faster down, a little past hanging, and still. */
    private static float fall(float x) {
        if (x <= 0) return 1;
        if (x < 1) return 1 - x * x;
        return -.42f * (float) (Math.sin((x - 1) * 4.7f) * Math.exp(-3 * (x - 1)));
    }
    /** The strike in the tip: over by itself, back as the bend comes up under it, left behind as the strand falls, and past it at the end. */
    private static float whip(float x) { return StruggleLimbs.line(x, 0, 0, .08f, 1, .13f, .9f, .27f, -.25f, .40f, .45f, .56f, -.3f, .72f, .08f, .84f, 0); }
}

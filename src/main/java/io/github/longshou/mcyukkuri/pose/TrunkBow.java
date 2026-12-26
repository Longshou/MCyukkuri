package io.github.longshou.mcyukkuri.pose;

import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * How a body with its face high on a trunk brings its mouth down, one after the other as far as the difference in height asks for it:
 * it settles, lower and wider; it bends in one even curve over its foot; and what is still missing it rocks forward over the front edge
 * of the foot like any other body going down to its food, keeping its shape, the back of the foot off the ground. Face, hair, hat and
 * held things go along, because the bone matrices themselves are carried. A round body has its mouth below its middle, so it has no
 * trunk to bow; with a belly it bows over that, and the root bone goes with the head while the skin below the chin stays behind.
 */
public final class TrunkBow {
    /** What the mouth goes to: another's, whose face she keeps in sight; the ground or a dish; or one at her side, to whom she only settles down. */
    public enum Toward { PARTNER, GROUND, SIDE }
    /** How far down a body is, toward what: how far it has settled and how far it leans, bending and then rocking, each from 0 to 1. */
    public record Held(Toward toward, float low, float lean) {
        /** Where it rests {@code way} down (0 upright, 1 as deep as it goes): it settles first, and leans over the rest of the way. */
        public static Held at(Toward toward, float way) {
            return new Held(toward, Clips.smooth(way / SETTLED), toward == Toward.SIDE ? 0 : Clips.smooth((way - LEANS) / (1 - LEANS)));
        }
        public boolean upright() { return low <= 0 && lean <= 0; }
        /** What a clip still tips the whole block forward by itself: the bow takes that over while the body settles, before it leans. */
        public float tipped() { return 1 - Math.min(1, low / Clips.smooth(LEANS / SETTLED)); }
    }
    /** The trunk ends this far under the mouth (model units): the face above it stays flat. */
    private static final float CHIN = 1;
    /** The most the body settles, as a share of its whole height, and how much of the way down is done by then. */
    private static final float SINK = 1 / 7f, SETTLED = .5f;
    private static final float LEANS = .1f;
    /** The most the trunk bends from the foot to the chin and the whole body rocks over its foot (radians). */
    private static final float BEND = 33 * Compose.DEGREES, ROCK = 30 * Compose.DEGREES;
    /** Over a belly it is the most the head turns, and so much an arch may add to it on the trunk under the head. */
    private static final float HEAD = 38 * Compose.DEGREES, ARCH = 60;
    /** Of the lean, the bend is done at this share and the rocking begins at that one. */
    private static final float BENT = .7f, ROCKS = .35f;
    /** Meeting another, the crown turns back up by this share of the bend, so the face stays in sight. */
    private static final float BACK = .25f;
    /** The front edge of the foot lies this share of the way to the front of the body: above it the front swells out. */
    private static final float EDGE = .78f;

    /** The front edge of the foot, and how low the mouth comes at the most. */
    private final float height, front, trunk, edge, low;
    private final boolean belly;
    /** The share of the trunk the body settles at the most, and how much of that widens the foot. */
    private final float gives, spreads;
    /** Over a belly, how much further than the head a tall trunk leans out close under it: 0 when the mouth gets down without. */
    private float arch;
    /** What the bow last applied does to the head of a body with a belly, and back. */
    private final Matrix4f head = new Matrix4f(), back = new Matrix4f();
    private final Matrix4f inverse = new Matrix4f(), frame = new Matrix4f(), bow = new Matrix4f();
    private final Vector3f at = new Vector3f(), axis = new Vector3f();
    /** The bow last laid: its settling, bend and rocking, the widening of the foot and how far the crown turns back. */
    private float sunk, bend, rock, wide, crownBack;
    /** The bones as they stood before the bow last applied, whose light the bent body keeps. */
    private Matrix4f[] upright;
    private boolean bowed;

    private TrunkBow(float height, float front, float edge, float mouthY, boolean belly, float low, float gives, float spreads) {
        this.height = height;
        this.front = front;
        this.edge = edge;
        this.belly = belly;
        this.low = low;
        trunk = mouthY - CHIN;
        this.gives = gives;
        this.spreads = spreads;
        settle(Held.at(Toward.PARTNER, 0));
    }
    /** The bow of this shape, or null when its mouth lies at or below its middle. */
    public static TrunkBow of(BodyShape shape, float mouthY) {
        if (mouthY <= shape.height() / 2) return null;
        float height = (float) shape.height(), front = (float) shape.front(), gives = SINK * height / (mouthY - CHIN);
        return new TrunkBow(height, front, front * EDGE, mouthY, false, Float.NEGATIVE_INFINITY, gives, gives);
    }
    /** The bow of this shape over so much of a belly, which has lifted its {@code mouth} (at rest): it comes down as low as it does without the belly. */
    public static TrunkBow of(BodyShape shape, Belly belly, float amount, Vector3f mouth) {
        float t = Math.clamp(amount, 0, 1);
        var lifted = new Vector3f(mouth);
        belly.swell(lifted, t, 0, Belly.Layer.FACE);
        var plain = of(shape, mouth.y);
        boolean round = plain == null;
        float trunk = lifted.y - CHIN, plainTrunk = mouth.y - CHIN, plainHeight = (float) shape.height();
        float gives = round ? SINK * t : 1 - (plainTrunk - SINK * plainHeight) / trunk;
        float spreads = round ? gives : SINK * plainHeight / plainTrunk;
        var bow = new TrunkBow(belly.height(t), belly.front(t), belly.foot(t), lifted.y, true,
                round ? mouth.y : plain.place(1, Toward.GROUND, mouth).y, gives, spreads);
        // The head bends no further than it has to for its face to stay in sight; a tall trunk leans out in an arch for the rest of the way.
        if (bow.place(1, Toward.GROUND, lifted).y > bow.low) {
            float less = 0, more = ARCH;
            for (int i = 0; i < 12; i++) {
                bow.arch = (less + more) / 2;
                if (bow.place(1, Toward.GROUND, lifted).y > bow.low) less = bow.arch; else more = bow.arch;
            }
            bow.arch = more;
        }
        return bow;
    }

    private static float sin(float a) { return (float) Math.sin(a); }
    private static float cos(float a) { return (float) Math.cos(a); }

    private void settle(Held held) {
        sunk = gives * held.low;
        wide = 1 / (float) Math.sqrt(1 - spreads * held.low);
        float left = 1 - Math.min(1, held.lean / BENT), over = Math.max(0, held.lean - ROCKS) / (1 - ROCKS);
        float curved = (belly ? HEAD : BEND) * (1 - left * left), rocked = ROCK * over * over;
        // Over a belly the sole stays flat on the ground: the waist above it takes the whole turn.
        bend = curved;
        rock = belly ? 0 : rocked;
        crownBack = belly || held.toward == Toward.GROUND ? 0 : BACK;
    }
    /** How far the body is bent forward at {@code y} (its height at rest). */
    private float turn(float y) {
        if (y < trunk) {
            float u = Math.max(0, y) / trunk;
            return bend * (belly ? u * u * (1 + arch * u * u * u * u * (1 - u)) : u);
        }
        return bend * (1 - crownBack * Clips.smooth((y - trunk) / (height - trunk)));
    }
    /** Where the middle of the body at {@code y} (its height at rest) lies: x ahead, y up. */
    private void middle(float y, Vector3f out) {
        if (!belly) {
            float half = turn(Math.min(y, trunk)) / 2, length = Math.clamp(y, 0, trunk) * (1 - sunk) * (half < 1e-4f ? 1 : sin(half) / half);
            out.set(length * sin(half), length * cos(half), 0);
        } else {
            out.zero();
            float top = Math.clamp(y, 0, trunk), step = top / 8;
            for (int i = 0; i < 8 && top > 0; i++) {
                float turn = turn((i + .5f) * step);
                out.add(step * (1 - sunk) * sin(turn), step * (1 - sunk) * cos(turn), 0);
            }
        }
        for (int i = 0; i < 4 && y > trunk; i++) {
            float step = (y - trunk) / 4, turn = turn(trunk + (i + .5f) * step);
            out.add(step * sin(turn), step * cos(turn), 0);
        }
    }
    /** What the bow last laid does to the slice of the body at {@code y} (its height at rest), in root space. */
    private Matrix4f slice(float y) {
        float over = edge * wide;
        middle(y, at);
        bow.translation(0, 0, -over).rotateX(-rock).translate(0, at.y, over - at.x).rotateX(-turn(y));
        if (y < trunk) {
            float widened = 1 + (wide - 1) * Clips.smooth(2 * (1 - Math.max(0, y) / trunk));
            bow.scale(widened, 1 - sunk, widened);
        }
        return bow.translate(0, -y, 0);
    }
    /** The turn of the head at {@code y} (its height at rest) in the bow last laid, before {@code root}, which over a belly has turned already. */
    public Matrix4f face(Matrix4f root, float y) { return belly ? new Matrix4f(root) : new Matrix4f(root).mul(slice(y)); }
    /** Where a place on the face (root space at rest) has gone {@code way} down. */
    public Vector3f place(float way, Toward toward, Vector3f rest) {
        settle(Held.at(toward, way));
        return slice(rest.y).transformPosition(new Vector3f(rest));
    }
    /** How far down this resting mouth (root space) has to go to be at height {@code y}: 0 when it is there or lower, 1 at the most. */
    public float reach(Vector3f mouth, float y, Toward toward) {
        y = Math.max(y, low);
        if (!(mouth.y > y)) return 0;
        if (place(1, toward, mouth).y >= y) return 1;
        float less = 0, more = 1;
        for (int i = 0; i < 12; i++) {
            float middle = (less + more) / 2;
            if (place(middle, toward, mouth).y > y) less = middle; else more = middle;
        }
        return more;
    }

    /** How far down a mouth goes that dips as low as one on the front of the body does when the whole of it tips {@code degrees} forward. */
    public float nod(Vector3f mouth, float degrees) {
        return degrees <= 0 ? 0 : reach(mouth, mouth.y - front * sin(degrees * Compose.DEGREES), Toward.GROUND);
    }

    /** How many ticks it takes this resting mouth to come down to height {@code y}. */
    public int ticks(Vector3f mouth, float y, Toward toward) { return Ease.ticks(Held.at(toward, reach(mouth, y, toward))); }

    /** How far ahead of its middle (model units) the face reaches this far down to a partner, counting only what is no higher than {@code under}. */
    public float ahead(float way, float under) {
        settle(Held.at(Toward.PARTNER, way));
        float most = 0;
        for (int i = 0; i <= 8; i++) {
            float y = trunk + (height - trunk) * i / 8;
            var skin = slice(y).transformPosition(new Vector3f(0, y, -front));
            if (i == 0 || skin.y <= under) most = Math.max(most, -skin.z);
        }
        return most;
    }

    /** Carry every bone below the root along the bow. The matrices of one round of composing are changed once, after it. */
    public void apply(Rig.Bone[] bones, Matrix4f[] world, int root, Held held) {
        settle(held);
        bowed = !held.upright();
        if (!bowed) return;
        if (belly) {
            head.set(slice(trunk)).invert(back);
            inverse.set(world[root]).invert();
            frame.set(world[root]).mul(head).mul(inverse);
            for (int i = 0; i < bones.length; i++) if (i == root || Rig.descends(bones, i, root)) world[i].mulLocal(frame);
            return;
        }
        if (upright == null) upright = Rig.matrices(world.length);
        for (int i = 0; i < world.length; i++) upright[i].set(world[i]);
        world[root].transformDirection(axis.set(1, 0, 0)).normalize();
        inverse.set(world[root]).invert();
        for (int i = 0; i < bones.length; i++) {
            if (i == root || !Rig.descends(bones, i, root)) continue;
            float y = inverse.transformPosition(world[i].transformPosition(at.set(bones[i].x, bones[i].y, bones[i].z))).y;
            world[i].set(frame.set(world[root]).mul(slice(y)).mul(inverse).mul(world[i]));
        }
    }
    /** The bones as they stood before the bow last applied, or null when the body is upright: its skin is lit as it was there, and {@link #light turned}. */
    public Matrix4f[] upright() { return bowed ? upright : null; }
    /** Leave a point of the belly's skin (root space, on the belly) over the foot, though the root bone has gone with the head; false when nothing has moved. */
    boolean stay(Vector3f point) {
        if (!belly || !bowed) return false;
        if (point.y < trunk) back.transformPosition(slice(point.y).transformPosition(point));
        return true;
    }
    /** Turn the light (a normal) of the upright body's skin at {@code y} (its height at rest) with the bow last applied. */
    public void light(Vector3f normal, float y) { normal.rotateAxis(-turn(y) - rock, axis.x, axis.y, axis.z); }

    /**
     * One body's bow from draw to draw. One and the same push moves it however far it goes: it gathers speed over the first half of the
     * way and loses it over the second, so a deep bow takes longer than a small one and both begin and end softly. The body settles, or
     * rises, first and the trunk follows a little later. It turns from one thing to another only once the trunk is up.
     */
    public static final class Ease {
        /** The push, in shares of the deepest bow per tick and tick, and how many ticks the trunk stays behind the body. */
        private static final float PUSH = .04f, BEHIND = 1.5f;
        /** The longest step it is reckoned in (ticks), how close counts as there, and how far up the trunk has to be to turn to something else. */
        private static final float STEP = .25f, THERE = .02f, TURNS = .1f;
        /** A body not drawn for this long (ticks) is where it wants to be at once. */
        private static final double UNSEEN = 16;
        private final Pushed body = new Pushed(), trunk = new Pushed();
        private Held held = Held.at(Toward.PARTNER, 0);
        private double seen = Double.NaN;

        /** Something moved by the push, slowing down in time to stop where it is wanted. */
        private static final class Pushed {
            private float at, speed;

            private void step(float to, float ticks) {
                float left = Math.abs(to - at), most = PUSH * ticks;
                float stops = Math.min(left / ticks, most * ((float) Math.sqrt(.25f + 2 * left / (most * ticks)) - .5f));
                speed += Math.clamp(Math.copySign(stops, to - at) - speed, -most, most);
                at += speed * ticks;
                if (Math.abs(to - at) < 1e-3f && Math.abs(speed) <= most) at = to;
            }
            private void put(float to) { at = to; speed = 0; }
        }

        public Held held() { return held; }
        /** Where it is at {@code now} (ticks) when it wants to be there. */
        public Held next(Held wanted, double now) {
            double passed = now - seen;
            seen = now;
            if (!(passed >= 0 && passed <= UNSEEN)) {
                body.put(wanted.low);
                trunk.put(wanted.lean);
                return held = wanted;
            }
            int steps = (int) Math.ceil(passed / STEP);
            float ticks = steps == 0 ? 0 : (float) passed / steps, follows = 1 - (float) Math.exp(-ticks / BEHIND);
            for (int i = 0; i < steps; i++) {
                var toward = held.lean <= TURNS ? wanted.toward : held.toward;
                body.step(wanted.low, ticks);
                trunk.step(toward == wanted.toward ? wanted.lean : 0, ticks);
                float left = trunk.at - held.lean;
                held = new Held(toward, body.at, Math.abs(left) < 1e-3f ? trunk.at : held.lean + left * follows);
            }
            return held;
        }
        /** How many ticks an upright body takes to be there. */
        static int ticks(Held wanted) {
            var ease = new Ease();
            ease.next(Held.at(wanted.toward, 0), 0);
            int ticks = 0;
            while (wanted.low - ease.held.low > THERE || wanted.lean - ease.held.lean > THERE) ease.next(wanted, ++ticks);
            return ticks;
        }
    }
}

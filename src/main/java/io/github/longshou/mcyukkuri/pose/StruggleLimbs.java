package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The struggle of a held body, laid over its pose: the body twists, bucks and kicks with its bottom between the hands, and the organs its form has for
 * it ({@link StruggleOrgans}) lash. The motion is that of the water clips the user passed (hair_chain_keys and lock_arc of the lore recipe: shares of
 * the joints, sag and tip force), on the beats of {@link SqueezeStruggle.Rhythm}:
 * <ul><li>force comes from the tip: in every beat the tip strikes first and the bend runs up the lower part after it, the root hardly turns;</li>
 * <li>a hanging strand then falls back by its weight, the root at rest first and the tip last;</li>
 * <li>where an arm of the holder is in the way, the strand lies over it from its upper joints on and lashes from there;</li>
 * <li>where the form's own headwear hangs beside it ({@link HangingCloth}), the strand leaves below the hem and only curls up outside it, which the arms
 * do not outweigh.</li></ul>
 * Everything else, side hair and ribbons, only trails after the head. No Minecraft imports.
 */
public final class StruggleLimbs {
    /** The farthest the root of a strand or tail turns (BRAID.md, root_max), and the most one joint bends against the one above it, in a stroke and lying over an arm, in degrees. */
    private static final float ROOT = 16, JOINT = 44, LAID = 34;
    /** How far a piece of a strand is thrown up from hanging at most, at the root and at the tip, and how far it is turned at most to lie on an arm: level. */
    private static final float LIFTED = 100, CURLED = 145, LEVEL = 94;
    /** Seconds in which a strand settles onto an arm that comes near, or off it. */
    private static final float SETTLE = .12f;
    /** Hair gives where it lies on an arm: the share of its half thickness that stays above it. */
    private static final float SOFT = .9f;
    private static final float KNEE = .6f;

    /** An arm of the holder in model units: from its shoulder end {@code hyMax} along the second axis of {@code basis}, {@code hx} and {@code hz} to either side. */
    public record ArmBox(Vector3f origin, Matrix3f basis, float hx, float hyMax, float hz) {
        /** How deep a point lies in the arm grown by {@code margin}; 0 outside. */
        public float depth(Vector3f p, float margin) { return depth(p, margin, 0); }
        /** The same, with an arm at one side of the body ({@code side} -1 or 1) reaching all the way in to it: no strand hangs down between the two. */
        float depth(Vector3f p, float margin, float side) {
            float dx = p.x - origin.x, dy = p.y - origin.y, dz = p.z - origin.z;
            float x = dx * basis.m00 + dy * basis.m01 + dz * basis.m02, y = dx * basis.m10 + dy * basis.m11 + dz * basis.m12, z = dx * basis.m20 + dy * basis.m21 + dz * basis.m22;
            float across = side == 0 ? Math.abs(x) : x * side * Math.signum(basis.m00);
            return Math.max(0, Math.min(Math.min(hx + margin - across, hz + margin - Math.abs(z)), Math.min(y + margin, hyMax + margin - y)));
        }
        /** Which side of the body the hand holds. */
        private float hand() { return origin.x + basis.m10 * hyMax; }
    }

    /**
     * How one kind of strand or tail lashes, in degrees at its end: {@code out} away from the head, {@code fore} forward and back by turns, {@code flick}
     * the extra stroke of the tip alone; {@code share} of the bend by joint, root to tip; {@code sag} the part of the lift the lower half gives back to its weight.
     */
    private record Lash(float[] share, float out, float fore, float flick, float sag) {}
    private static Lash lash(StruggleOrgans.Kind kind) {
        return switch (kind) {
            // Shares of puff_teary (the double whip) and of flourishes.lock_arc; swings of water_flail and water_struggle.
            case BRAID -> new Lash(new float[]{.02f, .10f, .16f, .19f, .20f, .18f, .15f}, 100, 40, 30, .35f);
            case SIDEBURN -> new Lash(new float[]{.01f, .10f, .22f, .28f, .20f, .11f, .08f}, 100, 36, 36, .35f);
            case CHEEK_LOCK -> new Lash(new float[]{.02f, .08f, .16f, .24f, .24f, .16f, .10f}, 14, 44, 16, .45f);
            case TAIL -> new Lash(new float[]{.05f, .15f, .19f, .19f, .17f, .14f, .11f}, 100, 24, 34, 0);
            default -> null;
        };
    }

    /** One body in the hands between two frames: its rhythm, and how its strands lie over the arms. */
    public static final class Held {
        private final SqueezeStruggle.Rhythm rhythm;
        private float[][] lain;
        private double time = Double.NaN;
        private float settled;
        public Held(int seed) { rhythm = new SqueezeStruggle.Rhythm(seed); }
        /** Moves on to {@code now} (seconds) with the struggle the state asks for; whether there is anything to show. */
        public boolean step(double now, SqueezeStruggle.Motion wanted) {
            settled = Double.isNaN(time) ? 1 : 1 - (float) Math.exp(-Math.max(0, now - time) / SETTLE);
            time = now;
            if (rhythm.step(now, wanted)) return true;
            lain = null;
            return false;
        }
        public SqueezeStruggle.Rhythm rhythm() { return rhythm; }
    }

    private static final class Limb {
        final StruggleOrgans.Kind kind;
        final float side;
        /** The joints, root first; the shares of its bend; where the piece behind each joint ends at rest, and half the thickness of the strand. */
        final int[] bones;
        final float[] share;
        final Vector3f[] end;
        final float thick;
        final Lash lash;
        /** Lift and forward turn of every joint against the head, this frame. */
        final float[] out, fore;
        final Quaternionf[] turned;
        /** The turn of every joint in the pose under the struggle. */
        final float[][] under;
        /** How far from straight down the piece behind each joint points at rest, and how long it is. */
        final float[] hang, length;
        /** What the cloth beside it leaves each joint: how far it may be lifted and swung back, or null with no cloth there; and the cloth read. */
        float[] most, back;
        HangingCloth cloth;
        Limb(StruggleOrgans.Kind kind, float side, int[] bones, Vector3f[] end, float thick) {
            this.kind = kind; this.side = side; this.bones = bones; this.end = end; this.thick = thick; lash = lash(kind);
            int n = bones.length;
            out = new float[n]; fore = new float[n]; turned = new Quaternionf[n]; share = new float[n]; under = new float[n][3];
            Arrays.setAll(turned, i -> new Quaternionf());
            hang = new float[n]; length = new float[n];
            if (lash == null) return;
            float all = 0;
            for (int k = 0; k < n; k++) all += share[k] = lash.share[Math.min(k, lash.share.length - 1)];
            for (int k = 0; k < n; k++) share[k] /= all;
        }
        float along(int k) { return bones.length == 1 ? 1 : k / (bones.length - 1f); }
    }

    private final Rig.Bone[] bones;
    private final float[] rest;
    private final Skin.Binding[] bindings;
    /** The bone a strand is turned by for each that carries its hair ({@link LockJoints}): of a fine joint the one of these pieces it lies in. */
    private final int[] turnedBy;
    private final int bodyBone;
    private final float middle;
    private final List<Limb> limbs = new ArrayList<>();
    /** Side hair that is no organ, and the two ears of a ribbon. */
    private final int[] loose, ribbons;
    private final Matrix4f local = new Matrix4f();
    private final Vector3f point = new Vector3f(), spare = new Vector3f(), angles = new Vector3f();
    private final Quaternionf from = new Quaternionf(), to = new Quaternionf();

    /** @param middle height of the middle of the body, where the hands hold it, in model units */
    public StruggleLimbs(String form, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, float middle) {
        this.bones = bones; this.rest = rest; this.bindings = bindings; this.middle = middle;
        int motion = Rig.index(bones, "body_motion");
        bodyBone = motion < 0 ? Rig.index(bones, "root") : motion;
        turnedBy = LockJoints.turnedBy(bones);
        var used = new HashSet<Integer>();
        for (var organ : StruggleOrgans.of(form)) {
            int[] chain = chain(bones, organ.root());
            // A puff tail is one piece on its root: the joints behind it carry nothing.
            while (chain.length > 1 && bounds(chain[chain.length - 1])[0].x == Float.MAX_VALUE) chain = Arrays.copyOf(chain, chain.length - 1);
            for (int bone : chain) used.add(bone);
            var end = new Vector3f[chain.length];
            for (int k = 0; k + 1 < end.length; k++) end[k] = new Vector3f(bones[chain[k + 1]].x, bones[chain[k + 1]].y, bones[chain[k + 1]].z);
            var last = bounds(chain[chain.length - 1]);
            end[end.length - 1] = new Vector3f((last[0].x + last[1].x) / 2, last[0].y, (last[0].z + last[1].z) / 2);
            var limb = new Limb(organ.kind(), organ.root().endsWith("left") ? -1 : 1, chain, end, (last[1].x - last[0].x) / 2);
            for (int k = 0; k < chain.length; k++) {
                point.set(end[k]).sub(bones[chain[k]].x, bones[chain[k]].y, bones[chain[k]].z);
                limb.hang[k] = (float) Math.toDegrees(Math.atan2(limb.side * point.x, -point.y));
                limb.length[k] = point.length();
            }
            limbs.add(limb);
        }
        loose = java.util.stream.IntStream.of(Rig.index(bones, "hand_left"), Rig.index(bones, "hand_right")).filter(b -> b >= 0 && !used.contains(b)).toArray();
        ribbons = java.util.stream.IntStream.of(Rig.index(bones, "bow_left"), Rig.index(bones, "bow_right")).filter(b -> b >= 0).toArray();
    }

    /** The joints of an organ from the body to its tip; the rim of an ear is no part of it. */
    static int[] chain(Rig.Bone[] bones, String root) {
        var chain = new ArrayList<Integer>();
        for (int bone = Rig.index(bones, root); bone >= 0; ) {
            chain.add(bone);
            int next = -1;
            for (int i = 0; i < bones.length && next < 0; i++) if (bones[i].parent == bone && bones[i].name.startsWith(root + "_") && !bones[i].name.endsWith("_rim")) next = i;
            bone = next;
        }
        return chain.stream().mapToInt(i -> i).toArray();
    }

    /** The lowest and highest corner at rest of what a bone carries. */
    private Vector3f[] bounds(int bone) {
        var low = new Vector3f(Float.MAX_VALUE);
        var high = new Vector3f(-Float.MAX_VALUE);
        for (int v = 0; v < bindings.length; v++) if (turnedBy[bindings[v].weight() > .5f ? bindings[v].second() : bindings[v].first()] == bone) {
            low.min(point.set(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]));
            high.max(point);
        }
        return new Vector3f[]{low, high};
    }

    /** The joints of every organ of this form, root first, for whoever measures them. */
    public List<int[]> joints() { return limbs.stream().map(limb -> limb.bones.clone()).toList(); }

    /**
     * Lays the struggle over {@code pose}. {@code world} is a buffer for the bones; the caller composes them again afterwards.
     * @param arms the holder's arms in the drawn (squeezed) body's space
     * @param cloth the drawn headwear, or null without any
     */
    public void pose(float[][] pose, Matrix4f[] world, Compose composer, Held held, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, List<ArmBox> arms,
            HangingCloth cloth) {
        var rhythm = held.rhythm;
        if (rhythm.strength() <= 0) return;
        for (var limb : limbs) for (int k = 0; k < limb.bones.length; k++) System.arraycopy(pose[limb.bones[k]], 3, limb.under[k], 0, 3);
        lie(pose, world, composer, held, squeeze, frame, arms);
        var tilt = body(pose[bodyBone], rhythm);
        composer.world(pose, world, -1, 1, null);
        for (var limb : limbs) if (limb.cloth != cloth) hang(limb, cloth);
        // Within the first strokes an organ comes out of the pose it had, and back into it at the end.
        float share = smooth(rhythm.strength() / .3f);
        for (int i = 0; i < limbs.size(); i++) {
            var limb = limbs.get(i);
            switch (limb.kind) {
                case WING -> wing(limb, i, pose, rhythm, share);
                case EAR -> ear(limb, i, pose, rhythm);
                case TAIL -> { tail(limb, i, rhythm); turn(limb, pose, world, share); }
                default -> {
                    strand(limb, i, rhythm);
                    onto(limb, held.lain[i], tilt[0], tilt[1]);
                    turn(limb, pose, world, share);
                }
            }
        }
        trail(pose, rhythm);
    }

    private static float smooth(float x) { x = Math.clamp(x, 0, 1); return x * x * (3 - 2 * x); }

    /**
     * How far one joint is into the stroke of a beat, 0..1 of its size. {@code q} is 0 at the root and 1 at the tip: the tip goes at once, the joints above it
     * the later the nearer to the root; at {@link #UP} all are up; then the root is down first and the tip last.
     */
    private static final float UP = .61f;
    private static float stroke(float x, float q) {
        float start = .34f * (1 - q);
        return x < UP ? smooth((x - start) / (.36f - .1f * (1 - q))) : 1 - smooth((x - UP - .08f * q) / (.22f + .09f * q));
    }
    /** The stroke of the tip alone: over before the rest of the strand is up. */
    private static float flick(float x) { return smooth(x / .18f) * (1 - smooth((x - .24f) / .34f)); }

    /** Twisting from side to side, bucking against the hands, the bottom kicking out under the thumb. It turns about the middle, where the hands are. Returns pitch and roll. */
    private float[] body(float[] value, SqueezeStruggle.Rhythm r) {
        double beats = r.beats();
        long beat = (long) Math.floor(beats);
        float x = (float) (beats - beat), way = smooth(x / .7f), kick = stroke(x, .6f), strong = r.strength();
        float alone = limbs.isEmpty() ? 1.35f : 1;
        float twist = alone * mix(side(r, beat - 1, 21), side(r, beat, 21), way), tilt = alone * mix(side(r, beat - 1, 22), side(r, beat, 22), way), size = r.size(beat, 23) * kick * alone;
        float yaw, roll, pitch, hop;
        if (r.timid()) {   // drawn in and stiff, short jerks and a tremble
            float shiver = (float) Math.sin(beats * 21) * 1.1f * strong;
            yaw = 9 * twist + shiver; roll = 5 * tilt; pitch = -2.5f * strong - 4 * size; hop = .2f * size;
        } else {
            float hard = r.bold() ? 1 : .8f;
            yaw = 9 * hard * twist; roll = 3.8f * hard * tilt;
            // Mostly the bottom kicks forward at the hand; now and then she throws her face at it.
            pitch = (r.chance(beat, 24) < .72f ? 6.2f : -4.5f) * hard * size; hop = .38f * hard * size;
        }
        value[3] += pitch; value[4] += yaw; value[5] += roll;
        var bone = bones[bodyBone];
        point.set(bone.x, bone.y - middle, bone.z);
        to.rotationZYX(roll * Compose.DEGREES, yaw * Compose.DEGREES, pitch * Compose.DEGREES).transform(point, spare);
        value[0] += spare.x - point.x; value[1] += spare.y - point.y + hop; value[2] += spare.z - point.z;
        return new float[]{pitch, roll};
    }
    private static float side(SqueezeStruggle.Rhythm r, long beat, int question) {
        return ((beat & 1) == 0 ? 1 : -1) * (r.chance(beat, question) < .2f ? -.6f : 1) * r.size(beat, question);
    }
    private static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** A hanging strand: every beat it is thrown from the tip and falls back; in a burst it is not quite down when the next one comes. */
    private void strand(Limb limb, int which, SqueezeStruggle.Rhythm r) {
        // The second lock answers the first, not in step with it.
        double beats = r.beats() + (which == 0 ? 0 : .42);
        long beat = (long) Math.floor(beats);
        float x = (float) (beats - beat), size = r.size(beat, which), before = .14f * Math.min(r.size(beat - 1, which), size), after = .14f * Math.min(size, r.size(beat + 1, which));
        float hard = r.timid() ? .72f : r.bold() ? 1 : .85f, lean = (2 * r.chance(beat, 31 + which) - 1) * limb.lash.fore;
        boolean cheek = limb.kind == StruggleOrgans.Kind.CHEEK_LOCK;
        int n = limb.bones.length;
        float out = 0, fore = 0;
        for (int k = 0; k < n; k++) {
            float q = limb.along(k), stroke = stroke(x, q), lift = mix(x < UP ? before : after, size, stroke) * hard;
            float tip = tip(k, n) * flick(x) * size * hard * limb.lash.flick;
            out += limb.share[k] * lift * limb.lash.out;
            fore += limb.share[k] * (cheek ? lift * limb.lash.fore : stroke * size * hard * lean);
            if (cheek) fore += tip; else out += tip;
            // Gravity: what the stroke does not hold up falls back toward hanging, the more the lower.
            float held = 1 - limb.lash.sag * q * q * (1 - stroke);
            limb.out[k] = out * held; limb.fore[k] = fore * held;
        }
    }
    /** The share of the tip's own stroke that falls on a joint: on the last three. */
    private static float tip(int k, int n) { return k == n - 1 ? .4f : k == n - 2 ? .35f : k == n - 3 ? .25f : 0; }

    /** A tail is held by muscle: it goes from side to side, thrown from its tip; frightened it hangs low and only its end jerks. */
    private void tail(Limb limb, int which, SqueezeStruggle.Rhythm r) {
        double beats = r.beats() + (which == 0 ? 0 : .37);
        long beat = (long) Math.floor(beats);
        float x = (float) (beats - beat), hard = r.timid() ? .55f : r.bold() ? 1 : .85f;
        float was = wag(r, beat - 1, which), will = wag(r, beat, which), size = r.size(beat, which), turned = Math.signum(will - was);
        int n = limb.bones.length;
        float out = 0, rise = 0;
        for (int k = 0; k < n; k++) {
            float q = limb.along(k), go = smooth((x - .48f * (1 - q)) / .46f);
            out += limb.share[k] * mix(was, will, go) * hard * limb.lash.out + turned * tip(k, n) * flick(x) * size * hard * limb.lash.flick;
            rise += limb.share[k] * ((r.timid() ? 14 : -24) * r.strength() - stroke(x, q) * size * (r.chance(beat, 41 + which) - .3f) * limb.lash.fore * (r.timid() ? .4f : 1.6f));
            limb.out[k] = out; limb.fore[k] = rise;
        }
    }
    /** Where a beat throws a tail, as a share of its swing: outward and back across by turns; in a pause it hangs a little apart. */
    private static float wag(SqueezeStruggle.Rhythm r, long beat, int which) {
        float size = r.size(beat, which);
        return size < .1f ? .14f : (beat & 1) == 0 ? size : -.55f * size;
    }

    /** A wing has one joint: it beats like predator_flap, down fast and up slower, and is held half open in the pauses. */
    private void wing(Limb limb, int which, float[][] pose, SqueezeStruggle.Rhythm r, float share) {
        double beats = r.beats() * (r.timid() ? 1.5 : 1.25);
        long beat = (long) Math.floor(beats);
        float x = (float) (beats - beat), hard = r.timid() ? .5f : r.bold() ? 1 : .85f, size = r.size(beat, 51);
        // Up from the pause, down through it, back: one closed stroke, quarter-turned in the other two axes.
        float turn = (float) (Math.PI * 2) * (x < .4f ? x / .4f * .5f : .5f + (x - .4f) / .6f * .5f), high = (float) Math.sin(turn), around = 1 - (float) Math.cos(turn);
        float swing = size * hard;
        spare.set(-3 + 8 * swing * high * .6f - 5 * swing * around, limb.side * (-23 + 9 * swing * around), limb.side * (-18 + 20 * r.strength() + 40 * swing * high));
        lay(pose[limb.bones[0]], to.rotationZYX(spare.z * Compose.DEGREES, spare.y * Compose.DEGREES, spare.x * Compose.DEGREES), share);
    }

    /** Pressed flat by the mood (ChenBodyLanguage), an ear only quivers, from its tip. */
    private void ear(Limb limb, int which, float[][] pose, SqueezeStruggle.Rhythm r) {
        long beat = (long) Math.floor(r.beats());
        float size = .35f * r.strength() + r.size(beat, which), quick = (float) Math.sin(r.beats() * (r.timid() ? 13 : 17) + which * 1.9f);
        for (int k = 0; k < limb.bones.length; k++) pose[limb.bones[k]][5] += limb.side * quick * size * 5 * limb.along(k);
    }

    /** What no organ is trails after the head: it lags behind the twist and the tilt and keeps to hanging, a few degrees. */
    private void trail(float[][] pose, SqueezeStruggle.Rhythm r) {
        double beats = r.beats() - .3;
        long beat = (long) Math.floor(beats);
        float way = smooth((float) (beats - beat) / .7f), late = mix(side(r, beat - 1, 21), side(r, beat, 21), way), tilt = mix(side(r, beat - 1, 22), side(r, beat, 22), way);
        for (int bone : loose) {
            float side = bones[bone].name.endsWith("left") ? -1 : 1;
            pose[bone][3] += 2.5f * late * side;
            pose[bone][5] += side * Math.max(0, 2 + 3 * side * -tilt) * r.strength();
        }
        for (int bone : ribbons) {
            float side = bones[bone].name.endsWith("left") ? -1 : 1;
            pose[bone][3] -= 4 * Math.abs(late);
            pose[bone][5] += side * 3 * tilt;
        }
    }

    /** The turn of joint {@code k} against the head. */
    private Quaternionf aim(Limb limb, int k) {
        float out = limb.out[k] * Compose.DEGREES, fore = limb.fore[k] * Compose.DEGREES;
        return limb.kind == StruggleOrgans.Kind.TAIL ? limb.turned[k].rotationYXZ(limb.side * out, fore, 0) : limb.turned[k].rotationZYX(limb.side * out, 0, fore);
    }
    /** Keeps the root at the head and no joint bent like a hinge, then turns the joints. */
    private void turn(Limb limb, float[][] pose, Matrix4f[] world, float share) {
        float root = Math.abs(limb.out[0]) + Math.abs(limb.fore[0]);
        if (root > ROOT) { limb.out[0] *= ROOT / root; limb.fore[0] *= ROOT / root; }
        for (float[] turn : new float[][]{limb.out, limb.fore})
            for (int k = 1; k < limb.bones.length; k++) turn[k] = Math.clamp(turn[k], turn[k - 1] - JOINT, turn[k - 1] + JOINT);
        for (int k = 0; k < limb.bones.length; k++) {
            if (limb.most != null) {
                limb.out[k] = give(limb.out[k], limb.most[k]);
                if (k > 0) limb.out[k] = Math.min(limb.out[k], limb.out[k - 1] + JOINT);
                limb.fore[k] = Math.max(limb.fore[k], -limb.back[k]);
            }
            joint(limb, k, pose, world, share);
        }
    }
    /**
     * Reads once what the cloth leaves a strand: joint by joint from the root, each lifted as far as it comes out clear with the joints above it lifted so.
     * The cloth moves with the head as the root does, so this holds through the whole struggle and nothing in it can jump.
     */
    private void hang(Limb limb, HangingCloth cloth) {
        limb.cloth = cloth;
        limb.most = limb.back = null;
        if (cloth == null || !limb.kind.strand()) return;
        var root = bones[limb.bones[0]];
        // Cloth that reaches no further than halfway down the first piece is a brim over the root, not something to hang under.
        var hem = cloth.beside(limb.side, new Vector3f(root.x, root.y, root.z), limb.end[limb.end.length - 1].z, limb.thick, (root.y + limb.end[0].y) / 2);
        if (hem == null) return;
        int n = limb.bones.length;
        limb.most = new float[n];
        limb.back = new float[n];
        float x = limb.side * root.x, y = root.y, z = root.z;
        for (int k = 0; k < n; k++) {
            // Never further in than it rests: at rest it is clear of the cloth.
            float most = Math.max(0, hem.lift(x, y, limb.length[k]) - limb.hang[k]);
            limb.most[k] = k == 0 ? most : Math.min(most, limb.most[k - 1] + JOINT);
            limb.back[k] = hem.swing(z, limb.length[k]);
            double angle = Math.toRadians(limb.hang[k] + limb.most[k]);
            x += limb.length[k] * (float) Math.sin(angle);
            y -= limb.length[k] * (float) Math.cos(angle);
            z += limb.length[k] * (float) Math.sin(Math.toRadians(limb.back[k]));
        }
    }
    /** A stroke that would pass {@code most} slows into it from {@link #KNEE} of the way: it never stops flat against the cloth. */
    private static float give(float lift, float most) {
        float knee = KNEE * most;
        if (lift <= knee) return lift;
        float room = most - knee;
        return room <= 0 ? most : knee + room * (1 - (float) Math.exp((knee - lift) / room));
    }
    private void joint(Limb limb, int k, float[][] pose, Matrix4f[] world, float share) {
        aim(limb, k);
        if (k == 0) to.set(limb.turned[0]);
        else to.set(limb.turned[k - 1]).conjugate().mul(limb.turned[k]);
        int bone = limb.bones[k];
        System.arraycopy(limb.under[k], 0, pose[bone], 3, 3);
        lay(pose[bone], to, share);
        Compose.local(local.identity(), bones[bone], pose[bone]);
        world[bone].set(world[bones[bone].parent]).mul(local);
    }
    private void lay(float[] value, Quaternionf turn, float share) {
        if (share < 1) from.rotationZYX(value[5] * Compose.DEGREES, value[4] * Compose.DEGREES, value[3] * Compose.DEGREES).slerp(turn, share).getEulerAnglesZYX(angles);
        else turn.getEulerAnglesZYX(angles);
        value[3] = angles.x / Compose.DEGREES; value[4] = angles.y / Compose.DEGREES; value[5] = angles.z / Compose.DEGREES;
    }

    /**
     * How the strands lie over the arms while the body is still: every joint in turn is lifted until its piece runs along the arm instead of into it, past the
     * arm it hangs again, and the joints above take over what one alone would have to bend.
     */
    private void lie(float[][] pose, Matrix4f[] world, Compose composer, Held held, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, List<ArmBox> arms) {
        boolean fresh = held.lain == null;
        if (fresh) held.lain = new float[limbs.size()][];
        composer.world(pose, world, -1, 1, null);
        for (int i = 0; i < limbs.size(); i++) {
            var limb = limbs.get(i);
            int n = limb.bones.length;
            if (fresh) held.lain[i] = new float[n];
            if (!limb.kind.strand()) continue;
            Arrays.fill(limb.out, 0);
            Arrays.fill(limb.fore, 0);
            var turn = way(limb);
            joint(limb, 0, pose, world, 1);
            for (int k = 1; k < n; k++) {
                joint(limb, k, pose, world, 1);
                if (free(limb, k, world, squeeze, frame, arms)) continue;
                float low = 0, high = LEVEL;
                for (int step = 0; step < 7; step++) {
                    turn[k] = (low + high) / 2;
                    joint(limb, k, pose, world, 1);
                    if (free(limb, k, world, squeeze, frame, arms)) high = turn[k]; else low = turn[k];
                }
                turn[k] = high;
                joint(limb, k, pose, world, 1);
            }
            for (int k = n - 1; k > 0; k--) turn[k - 1] = Math.max(turn[k - 1], turn[k] - LAID);
            turn[0] = Math.min(turn[0], ROOT);
            for (int k = 1; k < n; k++) turn[k] = Math.clamp(turn[k], turn[k - 1] - JOINT, turn[k - 1] + LAID);
            for (int k = 0; k < n; k++) held.lain[i][k] += (turn[k] - held.lain[i][k]) * (fresh ? 1 : held.settled);
            for (int k = 0; k < n; k++) System.arraycopy(limb.under[k], 0, pose[limb.bones[k]], 3, 3);
        }
    }
    /** A cheek lock gives way forward along the arm, the others outward. */
    private static float[] way(Limb limb) { return limb.kind == StruggleOrgans.Kind.CHEEK_LOCK ? limb.fore : limb.out; }
    /** The stroke goes on from where the strand lies, up from the arm and back onto it; the root and the piece at it lie still. What lies on
     * the arm stays on it while the head tilts over it by {@code pitch} and {@code roll}. */
    private static void onto(Limb limb, float[] lain, float pitch, float roll) {
        var turn = way(limb);
        // The root goes down with the head as well: that much more the strand turns up to stay where it lies.
        float back = -1.8f * limb.side * roll - (turn == limb.fore ? pitch : 0);
        for (int k = 0; k < turn.length; k++) {
            float lying = Math.min(1, lain[k] / LEVEL);
            turn[k] = Math.min(mix(LIFTED, CURLED, limb.along(k)), lain[k] + (k == 0 ? 0 : back * lying) + turn[k] * (1 - .4f * lying));
        }
    }
    /** Whether the piece behind a joint ends clear of the arms. */
    private boolean free(Limb limb, int k, Matrix4f[] world, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, List<ArmBox> arms) {
        squeeze.warp(frame, world[limb.bones[k]].transformPosition(limb.end[k], point));
        for (var arm : arms) if (arms.size() < 2 ? arm.depth(point, SOFT * limb.thick) > 0
                : arm.hand() * limb.side > 0 && arm.depth(point, SOFT * limb.thick, limb.side) > 0) return false;
        return true;
    }

    /** Dead or spent in the hand: the body sinks forward and the organs hang from their roots; hair that is no organ just hangs. */
    public void limp(float[][] pose) {
        pose[bodyBone][3] += 4;
        for (var limb : limbs) switch (limb.kind) {
            case BRAID, SIDEBURN, CHEEK_LOCK -> { pose[limb.bones[0]][3] += 4; pose[limb.bones[0]][5] += limb.side * 6; }
            case WING -> pose[limb.bones[0]][5] += limb.side * 28;
            case EAR -> { for (int bone : limb.bones) { pose[bone][3] += 26; pose[bone][5] += limb.side * 22; } }
            case TAIL -> { for (int bone : limb.bones) pose[bone][3] -= 22; }
        }
        for (int bone : ribbons) { pose[bone][3] += 4; pose[bone][5] += bones[bone].name.endsWith("left") ? -6 : 6; }
    }
}

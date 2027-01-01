package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.function.ToDoubleFunction;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The struggle of a held body, laid over its pose, on the bursts of {@link SqueezeStruggle.Rhythm} (BRAID.md, 被双手捏住时的挣扎). One strike begins at the
 * end that is farthest from the hands and runs to them:
 * <ul><li>the tip of every organ its form has ({@link StruggleOrgans}) draws back while all is still, then hooks over by itself; the bend runs up joint
 * by joint, the smaller the nearer to the root, and when it is halfway the tip is already whipping back;</li>
 * <li>only when it has come to the root does the body answer: its free end wrings itself ({@link SqueezeDeform.Wring}), then the whole of it bucks;</li>
 * <li>the strand stays held up between the strikes and sinks at the end of the burst, its root first and its tip last;</li>
 * <li>a body without an organ strikes with its own free end first, and its cheeks.</li></ul>
 * Where an arm of the holder is in the way, a strand lies over it from its upper joints on and strikes from there; where the form's own headwear hangs
 * beside it ({@link HangingCloth}), it leaves below the hem and only curls up outside it, which the arms do not outweigh. Everything else, side hair and
 * ribbons, only trails after the head. No Minecraft imports.
 */
public final class StruggleLimbs {
    /** The farthest the root of a strand or tail turns (BRAID.md, root_max), and the most one joint bends against the one above it, in a stroke and lying over an arm, in degrees. */
    static final float ROOT = 16, JOINT = 44, LAID = 34;
    /** How far a piece of a strand is thrown up from hanging at most, at the root and at the tip, and how far it is turned at most to lie on an arm: level. */
    static final float LIFTED = 100, CURLED = 160, LEVEL = 94;
    /** Seconds in which a strand settles onto an arm that comes near, or off it. */
    private static final float SETTLE = .12f;
    /** Hair gives where it lies on an arm: the share of its half thickness that stays above it. */
    private static final float SOFT = .9f;
    private static final float KNEE = .6f;
    /** The share of its lift that a strand has under a hem. */
    private static final float LOW = .5f;
    /** Seconds in which a strike runs from the tip to the root of an organ. */
    static final float WAVE = .22f;
    /** Seconds the tip has struck by itself before anything above it bends. */
    static final float ALONE = .03f;
    /** How far a strand is held up through a burst, and what a strike adds to it above its tip, for the smallest and the biggest strike, in degrees. */
    private static final float HELD = 52, BENT = 25, BENT_MOST = 45;
    /** How far the end of an organ bends by itself in a strike, draws back before it and twitches in the pause. */
    static final float WHIP = 40, WHIP_MOST = 70, DRAWN = 22, TWITCH = 18;
    /** How far the free end of the body wrings itself. */
    private static final float WRUNG = 8, WRUNG_MOST = 13;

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
        float hand() { return origin.x + basis.m10 * hyMax; }
    }

    /**
     * How one kind of strand or tail is built to strike: {@code share} of the bend above its tip by joint, root to tip (that of the water clips the user
     * passed, hair_chain_keys and lock_arc of the lore recipe); {@code size} of its strikes; {@code sag} the part of the lift its lower half gives back
     * to its weight while it is held up; {@code end} how far along it that begins which strikes by itself.
     */
    record Lash(float[] share, float size, float sag, float end) {}
    private static Lash lash(StruggleOrgans.Kind kind) {
        return switch (kind) {
            case BRAID -> new Lash(new float[]{.02f, .10f, .16f, .19f, .20f, .18f, .15f}, 1, .35f, .4f);
            case SIDEBURN -> new Lash(new float[]{.01f, .07f, .16f, .23f, .24f, .16f, .13f}, 1, .35f, .48f);
            // Long and heavy: she lifts it little, the end of it most.
            case CHEEK_LOCK -> new Lash(new float[]{.01f, .03f, .08f, .18f, .28f, .25f, .17f}, .42f, .45f, .65f);
            case TAIL -> new Lash(new float[]{.05f, .15f, .19f, .19f, .17f, .14f, .11f}, .85f, 0, .4f);
            default -> null;
        };
    }

    /** One body in the hands between two frames: its rhythm, and how its strands lie over the arms. */
    public static final class Held {
        private final SqueezeStruggle.Rhythm rhythm;
        /** Of a strand every joint's lift onto the arm, of one of a pair only how far in it hangs. */
        private float[][] lain;
        private double time = Double.NaN;
        private float settled, cheeks;
        /** How far (0..1) its strands have given way to the hands that hold it. */
        private float laid;
        private boolean touched;
        /** Whether its single strand has room on the hand, and how far (0..1) it has got onto it. */
        private boolean on;
        private float onto = Float.NaN;
        private SqueezeDeform.Wring wring = SqueezeDeform.Wring.NONE;
        public Held(int seed) { rhythm = new SqueezeStruggle.Rhythm(seed); }
        /**
         * Moves on to {@code now} (seconds) with the struggle the state asks for in a body of {@code scale} (1 grown), {@code inHands} while hands lie on it;
         * whether there is anything to show.
         */
        public boolean step(double now, SqueezeStruggle.Motion wanted, float scale, boolean inHands) {
            settled = Double.isNaN(time) ? 1 : 1 - (float) Math.exp(-Math.max(0, now - time) / SETTLE);
            laid = Double.isNaN(time) && inHands ? 1 : laid + ((inHands ? 1 : 0) - laid) * settled;
            time = now;
            if (rhythm.step(now, wanted, (scale - .25f) / .55f)) return true;
            wring = SqueezeDeform.Wring.NONE;
            cheeks = 0;
            if (laid > .01f) return true;
            lain = null;
            return false;
        }
        /** Whether a strand lies against a hand. */
        public boolean givesWay() { return touched; }
        public SqueezeStruggle.Rhythm rhythm() { return rhythm; }
        /** How the body wrings itself in this frame, and how full (0..1) it blows its cheeks against the hand. */
        public SqueezeDeform.Wring wring() { return wring; }
        public float cheeks() { return cheeks; }
    }

    static final class Limb {
        final StruggleOrgans.Kind kind;
        final float side;
        /** The joints, root first; the shares of its bend; where the piece behind each joint ends at rest, and half the thickness of the strand. */
        final int[] bones;
        final float[] share;
        final Vector3f[] end;
        final float thick;
        final Lash lash;
        /** How a strand hangs beside the cheek and swings from there, or null: always when there is one on each side of the face ({@code paired}), and a single one
         * in this frame ({@code tucked}) when it hangs between the cheek and a hand it cannot get onto. */
        SideStrands swing;
        boolean paired, tucked, given;
        /** The bone that carries all of the end of a paired strand, which spreads as it hits an arm. */
        int brush = -1;
        /** How a single strand goes at a hand in its reach, that hand in this frame (or null), and the cloth over it. */
        PryingStrand pry;
        ArmBox pried;
        HangingCloth.Near near;
        /** Where each joint is along its length, 0 at the root and 1 at the last joint, and its share of what the tip does by itself. */
        final float[] along, tip;
        /** Lift and forward turn of every joint against the head, this frame; and what the tip's own stroke adds to them. */
        final float[] out, fore, whipOut, whipFore;
        final Quaternionf[] turned;
        /** The turn of every joint in the pose under the struggle. */
        final float[][] under;
        /** How far from straight down the piece behind each joint points at rest, and how long it is. */
        final float[] hang, length;
        /** What the cloth beside it leaves each joint: how far it may be lifted and swung back, or null with no cloth there; and the cloth read. */
        float[] most, back;
        HangingCloth cloth, nearCloth;
        Limb(StruggleOrgans.Kind kind, float side, int[] bones, Vector3f[] end, float thick) {
            this.kind = kind; this.side = side; this.bones = bones; this.end = end; this.thick = thick; lash = lash(kind);
            int n = bones.length;
            along = new float[n]; tip = new float[n]; whipOut = new float[n]; whipFore = new float[n];
            out = new float[n]; fore = new float[n]; turned = new Quaternionf[n]; share = new float[n]; under = new float[n][3];
            Arrays.setAll(turned, i -> new Quaternionf());
            hang = new float[n]; length = new float[n];
            if (lash == null) return;
            float all = 0;
            for (int k = 0; k < n; k++) all += share[k] = lash.share[Math.min(k, lash.share.length - 1)];
            for (int k = 0; k < n; k++) share[k] /= all;
        }
        /** Reads the way along the strand from the lengths of its pieces: its tip is what lies beyond {@link Lash#end}, whatever the number of joints there. */
        void measure() {
            int n = bones.length;
            float all = 0, before = 0, sum = 0;
            for (float piece : length) all += piece;
            for (int k = 0; k < n; k++) { along[k] = before / all; before += length[k]; sum += tip[k] = n == 1 ? 1 : smooth((along[k] - (lash == null ? 0 : lash.end)) / .25f); }
            float last = along[n - 1];
            for (int k = 0; k < n; k++) { tip[k] /= sum; along[k] = n == 1 ? 1 : along[k] / last; }
        }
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
    private final int mouth;
    /** Whether it has an organ to strike with; without one the body strikes first. */
    private boolean moving;
    private final Matrix4f local = new Matrix4f();
    private final Vector3f point = new Vector3f(), spare = new Vector3f(), angles = new Vector3f();
    private final Quaternionf from = new Quaternionf(), to = new Quaternionf();

    /**
     * @param middle height of the middle of the body, where the hands hold it, in model units
     * @param skin how far a point is off the body at rest ({@link HairSim#skin})
     */
    public StruggleLimbs(String form, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, float middle, ToDoubleFunction<Vector3f> skin) {
        this.bones = bones; this.rest = rest; this.bindings = bindings; this.middle = middle;
        int motion = Rig.index(bones, "body_motion");
        bodyBone = motion < 0 ? Rig.index(bones, "root") : motion;
        turnedBy = LockJoints.turnedBy(bones);
        var used = new HashSet<Integer>();
        var organs = StruggleOrgans.of(form);
        for (var organ : organs) {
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
            limb.measure();
            if (organ.kind().strand()) {
                var thick = new float[chain.length];
                for (int k = 0; k < thick.length; k++) { var b = bounds(chain[k]); thick[k] = Math.max(0, Math.min(b[1].x - b[0].x, b[1].z - b[0].z) / 2); }
                limb.swing = new SideStrands(limb, bones, organs.size() == 2 ? thick : corners(stands(limb, -1)), skin);
                limb.paired = limb.tucked = organs.size() == 2;
                if (limb.paired) for (int bone = 0; bone < bones.length && limb.brush < 0; bone++) if (turnedBy[bone] == chain[chain.length - 2] && bones[bone].name.contains("_strand_")) limb.brush = bone;
                limb.pry = new PryingStrand(limb, bones, stands(limb, -1), stands(limb, 0), skin);
            }
            limbs.add(limb);
        }
        loose = java.util.stream.IntStream.of(Rig.index(bones, "hand_left"), Rig.index(bones, "hand_right")).filter(b -> b >= 0 && !used.contains(b)).toArray();
        ribbons = java.util.stream.IntStream.of(Rig.index(bones, "bow_left"), Rig.index(bones, "bow_right")).filter(b -> b >= 0).toArray();
        mouth = Rig.index(bones, "face_mouth");
        for (var limb : limbs) moving |= limb.kind != StruggleOrgans.Kind.EAR;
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

    /** The blocks of a braid stand off with their corners when they turn. */
    private static float[] corners(float[] stands) {
        for (int k = 0; k < stands.length; k++) stands[k] *= 1.55f;
        return stands;
    }
    /** How far the hair of every joint stands off the line through the joints, toward the head ({@code way} -1) or any way (0). */
    private float[] stands(Limb limb, int way) {
        var out = new float[limb.bones.length];
        for (int v = 0; v < bindings.length; v++) {
            int bone = turnedBy[bindings[v].weight() > .5f ? bindings[v].second() : bindings[v].first()];
            for (int k = 0; k < out.length; k++) if (limb.bones[k] == bone) {
                var from = bones[bone];
                float down = Math.clamp((from.y - rest[v * 8 + 1]) / Math.max(.1f, from.y - limb.end[k].y), 0, 1);
                float x = limb.side * (rest[v * 8] - from.x - down * (limb.end[k].x - from.x)), z = rest[v * 8 + 2] - from.z - down * (limb.end[k].z - from.z);
                out[k] = Math.max(out[k], way == 0 ? (float) Math.hypot(x, z) : way * x);
            }
        }
        return out;
    }

    /** Where, at rest, a strand comes out from under what this form wears, and how thick it is there (w), or null. */
    public org.joml.Vector4f covered(HangingCloth cloth) {
        for (var limb : limbs) {
            if (limb.cloth != cloth) hang(limb, cloth);
            if (limb.most != null) return new org.joml.Vector4f(limb.end[0], limb.thick);
        }
        return null;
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
        for (var limb : limbs) for (int k = 0; k < limb.bones.length; k++) System.arraycopy(pose[limb.bones[k]], 3, limb.under[k], 0, 3);
        for (var limb : limbs) if (limb.cloth != cloth) hang(limb, cloth);
        lie(pose, world, composer, held, squeeze, frame, arms);
        var tilt = body(pose, held, squeeze.mode());
        composer.world(pose, world, -1, 1, null);
        // Within the first strokes an organ comes out of the pose it had, and back into it at the end.
        float share = smooth(rhythm.strength() / .3f);
        held.touched = false;
        for (int i = 0; i < limbs.size(); i++) {
            var limb = limbs.get(i);
            held.touched |= limb.pried != null || limb.tucked && held.lain[i][0] > 0;
            switch (limb.kind) {
                case WING -> wing(limb, i, pose, rhythm, share);
                case EAR -> ear(limb, i, pose, rhythm);
                case TAIL -> { tail(limb, i, rhythm); turn(limb, pose, world, share); }
                default -> {
                    if (limb.tucked) {
                        // What hangs in a hand's way gives way to it whether she struggles or not.
                        float gives = Math.max(share, held.laid * smooth(held.lain[i][0] / SideStrands.HELD));
                        if (limb.paired && limb.pried != null && !rhythm.timid() && rhythm.burst().at().length > 0) {
                            beat(limb, i, held, world[bones[limb.bones[0]].parent], squeeze, frame, tilt);
                            for (int k = 0; k < limb.bones.length; k++) joint(limb, k, pose, world, gives);
                            limb.given = false;
                            float hit = share * PryingStrand.hit(rhythm, own(rhythm, i));
                            if (limb.brush >= 0) { pose[limb.brush][6] *= 1 - .16f * hit; pose[limb.brush][8] *= 1 + .38f * hit; }
                            continue;
                        }
                        limb.swing.strike(rhythm, i, rhythm.clock() - after(rhythm, i), taken(rhythm, i), held.lain[i][0], tilt[0], tilt[1], limb.most == null ? 1 : LOW, 0, 0);
                        if (limb.paired || limb.pried == null) {
                            turn(limb, pose, world, gives);
                            continue;
                        }
                    }
                    if (limb.pried != null) {
                        var swung = limb.tucked ? swung(limb) : null;
                        limb.pry.lay(rhythm, limb.pried, world[bones[limb.bones[0]].parent], squeeze, frame, near(limb), limb.most != null, null);
                        if (swung != null) {
                            for (int k = 0; k < swung.length; k++) limb.turned[k].slerp(swung[k], 1 - held.onto);
                            limb.pry.clear(limb.pried, world[bones[limb.bones[0]].parent], squeeze, frame);
                        }
                        limb.given = true;
                        for (int k = 0; k < limb.bones.length; k++) joint(limb, k, pose, world, Math.max(share, held.laid));
                        limb.given = false;
                        continue;
                    }
                    strand(limb, i, rhythm);
                    onto(limb, held.lain[i], tilt[1]);
                    turn(limb, pose, world, share);
                }
            }
        }
        trail(pose, rhythm);
    }

    static float smooth(float x) { x = Math.clamp(x, 0, 1); return x * x * (3 - 2 * x); }

    /** A line through pairs of time and value, smooth between them: 0 before the first pair, the last value after the last. */
    static float line(float x, float... keys) {
        if (x <= keys[0]) return 0;
        for (int i = 2; i < keys.length; i += 2) if (x < keys[i]) return mix(keys[i - 1], keys[i + 1], smooth((x - keys[i - 2]) / (keys[i] - keys[i - 2])));
        return keys[keys.length - 1];
    }
    static float mix(float a, float b, float t) { return a + (b - a) * t; }
    /** One strike in the tip, seconds after it begins: over, back past where it was as the bend comes up under it, and once more as the body answers. */
    private static float whip(float x) { return line(x, 0, 0, .08f, 1, .13f, .9f, .25f, -.5f, .36f, .4f, .48f, 0); }
    /** The same strike in a joint above the tip once it has come there. */
    private static float bend(float x) { return line(x, 0, 0, .10f, 1, .36f, 0); }
    /** The answer of the body: thrown over and springing back. */
    private static float answer(float x) { return line(x, 0, 0, SqueezeStruggle.Rhythm.HEIGHT, 1, .30f, -.3f, .44f, 0); }
    /** The last twitch in the pause. */
    static float twitch(float x) { return line(x, 0, 0, .07f, 1, .20f, -.35f, .32f, 0); }

    /** How far a body has gathered itself before the first strike: soon, held, and let go with it. */
    static float gathered(SqueezeStruggle.Rhythm r, float clock) {
        var b = r.burst();
        return smooth((clock + b.gather()) / (.4f * b.gather())) * (1 - smooth(clock / (.06f * b.pace())));
    }
    /** How far what is held up through the burst is up, for a joint {@code along} the way to the tip: it comes up with the first strike and sinks root first. */
    static float raised(SqueezeStruggle.Burst b, float clock, float along) {
        return b.at().length == 0 ? 0 : smooth((clock - b.pace() * (ALONE + WAVE * (1 - along))) / (.32f * b.pace())) * (1 - sunk(b, clock, along));
    }
    private static float sunk(SqueezeStruggle.Burst b, float clock, float along) { return b.at().length == 0 ? 1 : smooth((clock - b.fall() - .45f * b.settle() * along) / (.75f * b.settle())); }
    static float force(SqueezeStruggle.Rhythm r) { return r.burst().force() * (.55f + .45f * r.strength()); }

    /**
     * Bucking against the hands about the middle, where they are, and its free end wringing: after the strike of its organs has come to their roots, or, in a
     * body without one, first of all. Between the strikes it is drawn in and trembles, afterwards it sags and pants. Returns pitch and roll.
     */
    private float[] body(float[][] pose, Held held, SqueezeDeform.Mode grip) {
        var r = held.rhythm;
        var b = r.burst();
        float clock = r.clock(), pace = b.pace(), in = smooth(r.strength() / .3f), hard = force(r) * (moving ? 1 : 1.1f), first = moving ? SqueezeStruggle.Rhythm.ANSWER : 0;
        float roll = 0, yaw = 0, push = 0, kick = 0, twist = 0, tilt = 0, open = 0;
        float away = 0;
        for (var limb : limbs) if (limb.pried != null && !limb.paired) away = -limb.side;
        for (int i = 0; i < b.at().length; i++) {
            float way = away == 0 ? b.way()[i] : away;
            float since = (clock - b.at()[i]) / pace - first, size = b.size()[i], end = answer(since), whole = answer(since - (moving ? .05f : .14f));
            float wrung = mix(WRUNG, WRUNG_MOST, size) * size * way;
            roll += wrung * end;
            yaw -= .7f * wrung * end;
            push += size * end;
            // Mostly the bottom kicks forward at the hand; now and then she throws her face at it.
            kick += (r.chance(b.number(), 40 + i) < .72f ? 8.2f : -6) * size * whole;
            twist += 4 * size * way * whole;
            tilt += 2.2f * size * way * whole;
            open += size * Math.max(0, whole);
        }
        double seconds = r.seconds();
        float gather = gathered(r, clock), up = raised(b, clock, 1), weary = b.at().length == 0 ? 1 - gather
                : clock < 0 ? b.number() == 0 ? 0 : 1 - smooth((clock + b.gather()) / (.4f * b.gather())) : smooth((clock - b.fall()) / b.settle());
        float breath = (float) Math.sin(seconds * Math.PI * 2 * 1.7) * weary, shiver = (float) Math.sin(seconds * Math.PI * 2 * 9) * Math.max(1.3f * gather, r.timid() ? 1.1f * up : 0)
                // With its braid braced on the hand it trembles less.
                * (away == 0 ? 1 : .1f);
        held.wring = new SqueezeDeform.Wring(in * hard * roll, in * hard * yaw, Math.clamp(in * (hard * push - .7f * gather + .3f * breath), -1, 1));
        held.cheeks = moving ? 0 : in * Math.clamp(.22f * gather + .3f * hard * open, 0, .5f);
        // Two hands leave it to turn about the line between them; one hand holds it from above and below, so that it hardly turns as a whole.
        // A hard rim over the hand meets it when she tilts: then more of it stays in her free end.
        boolean rim = false;
        for (var limb : limbs) rim |= limb.pried != null && limb.most != null;
        float loose = in * force(r) * (rim ? .45f : 1) * (grip == SqueezeDeform.Mode.CLAMP ? 1 : .55f);
        float pitch = loose * kick + in * 1.5f * (weary - gather), hop = grip == SqueezeDeform.Mode.CLAMP ? loose * .35f * open - in * .12f * weary : 0;
        yaw = loose * twist + in * shiver;
        roll = loose * tilt;
        if (mouth >= 0) pose[mouth][7] *= 1 + in * (.3f * Math.min(1, hard * open) + .1f * Math.max(0, breath));
        var value = pose[bodyBone];
        value[3] += pitch; value[4] += yaw; value[5] += roll;
        var bone = bones[bodyBone];
        point.set(bone.x, bone.y - middle, bone.z);
        to.rotationZYX(roll * Compose.DEGREES, yaw * Compose.DEGREES, pitch * Compose.DEGREES).transform(point, spare);
        value[0] += spare.x - point.x; value[1] += spare.y - point.y + hop; value[2] += spare.z - point.z;
        return new float[]{pitch, roll};
    }

    /** The two of a pair do not strike together: which one leads changes from burst to burst, the other comes a little after it. */
    private static boolean leads(SqueezeStruggle.Rhythm r, int which) { return (r.chance(r.burst().number(), 9) < .5f ? 0 : 1) == (which & 1); }
    private float after(SqueezeStruggle.Rhythm r, int which) { return limbs.size() < 2 || leads(r, which) ? 0 : .11f * r.burst().pace(); }
    /** How much of a strike one of a pair takes: the first is both's, then they take turns. */
    private float mine(SqueezeStruggle.Rhythm r, int which, int strike) { return limbs.size() < 2 || strike == 0 || leads(r, which) == ((strike & 1) == 0) ? 1 : .6f; }

    /** The turns a strand has where {@link SideStrands} swings it. */
    private static Quaternionf[] swung(Limb limb) {
        var out = new Quaternionf[limb.bones.length];
        for (int k = 0; k < out.length; k++) out[k] = new Quaternionf(SideStrands.aim(limb.side, limb.out[k], limb.fore[k], limb.turned[k]));
        return out;
    }
    /** The strikes of a burst that one of a pair makes on the arm of its side: they come up with the first one, take turns, and which one begins changes. */
    private static float[] own(SqueezeStruggle.Rhythm r, int which) {
        var share = new float[r.burst().at().length];
        int first = leads(r, which) ? 0 : 1;
        if (first > 0 && share.length > 0) share[0] = .9f;
        for (int i = first; i < share.length; i++) share[i] = (i - first & 1) == 0 ? 1 : .45f + .25f * r.chance(r.burst().number(), 130 + i);
        // The one that began goes back to the cheek first.
        if (share.length > 2 && share[share.length - 1] < 1) share[share.length - 1] = 0;
        return share;
    }
    /**
     * One of a pair against the arm of its side: with its first strike it is swung up over the arm, beats on it from above, and after its last one slides off
     * and hangs at the cheek again until the next burst. The two come and go at different times.
     */
    private void beat(Limb limb, int which, Held held, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, float[] tilt) {
        var r = held.rhythm;
        var b = r.burst();
        var own = own(r, which);
        int first = 0, last = own.length - 1;
        while (first < own.length && own[first] == 0) first++;
        while (last > 0 && own[last] == 0) last--;
        float from = first < own.length ? b.at()[first] + (own[first] < 1 ? .06f * b.pace() : 0) : 1, to = first < own.length ? b.at()[last] + .66f * b.pace() : 0;
        limb.swing.strike(r, which, r.clock(), own, held.lain[which][0], tilt[0], tilt[1], 1, from, to);
        int n = limb.bones.length;
        var swung = swung(limb);
        limb.given = true;
        if (first == own.length || r.clock() < from || r.clock() > to + .6f * b.pace()) return;
        // The swing that brings it up is its first throw: it comes down on the arm out of it.
        var on = new float[n];
        for (int k = 0; k < n; k++) {
            float q = limb.along[k];
            on[k] = smooth(((r.clock() - from) / b.pace() + .04f - .25f * (1 - q)) / (.12f + .14f * q)) * (1 - smooth(((r.clock() - to) / b.pace() + .08f - .05f * q) / .12f));
        }
        // On its way up and down it gives way to the edge of the arm little by little, never at once.
        float near = smooth((r.clock() - from) / b.pace() / .16f) * (1 - smooth(((r.clock() - to) / b.pace() - .3f) / .3f));
        limb.pry.beat(r, limb.pried, head, squeeze, frame, near(limb), limb.most != null, own, swung, on, near);
        if (near < 1) for (int k = 0; k < n; k++) limb.turned[k].slerp(swung[k], 1 - near);
    }

    /** The same for a pair of side strands: they strike in turn, the other one now and then along with it, less; it is never both alike. */
    private float[] taken(SqueezeStruggle.Rhythm r, int which) {
        var b = r.burst();
        var share = new float[b.at().length];
        if (limbs.size() < 2) { Arrays.fill(share, 1); return share; }
        for (int i = 0; i < share.length; i++) share[i] = leads(r, which) == ((i & 1) == 0) ? 1 : i == 0 || r.chance(b.number(), 80 + i) < .3f ? .45f : 0;
        return share;
    }

    /** One hanging strand: held up through the burst, and struck from its tip. A timid one keeps it down at its face, and only the end jerks out. */
    private void strand(Limb limb, int which, SqueezeStruggle.Rhythm r) {
        var b = r.burst();
        int n = limb.bones.length;
        float pace = b.pace(), clock = r.clock() - after(r, which), hard = force(r) * limb.lash.size, lift = HELD * hard * (r.timid() ? .6f : 1), jerk = r.timid() ? 1.4f : 1, out = 0, fore = 0, high = 0, whipOut = 0, whipFore = 0;
        float way = b.at().length == 0 ? 1 : b.way()[0], gather = gathered(r, r.clock()) * DRAWN * (.5f + .5f * r.strength()) * limb.lash.size;
        float quiver = r.timid() ? 2 * raised(b, clock, 1) * (float) Math.sin(r.seconds() * Math.PI * 2 * 8 + which) : 0;
        for (int k = 0; k < n; k++) {
            float q = limb.along[k], here = clock - pace * WAVE * (1 - q);
            high += limb.share[k] * lift * raised(b, clock, q);
            // Before the strike the tip draws back from where it will go; in the pause it twitches once, and coming down it swings a little too far.
            float tip = -gather + TWITCH * b.force() * Math.max(.7f, limb.lash.size) * twitch((here - b.jerk()) / pace) - (b.at().length == 0 ? 0 : .15f * WHIP * hard * twitch((here - b.fall() - b.settle()) / pace)) + quiver, side = -way * gather;
            float bent = 0, across = 0;
            for (int i = 0; i < b.at().length; i++) {
                float since = (here - b.at()[i]) / pace;
                if (since <= 0 || since > .5f) continue;
                float size = b.size()[i], force = hard * mine(r, which, i), lean = (float) Math.toRadians(b.way()[i] * (10 + 24 * r.chance(b.number(), 50 + i)));
                float above = (limb.share[k] * mix(BENT, BENT_MOST, size) + (k == 0 ? 3 + 4 * size : 0)) * force * bend(since - ALONE), end = mix(WHIP, WHIP_MOST, size) * jerk * force * whip(since);
                float straight = (float) Math.cos(lean), aside = (float) Math.sin(lean);
                bent += above * straight; across += above * aside;
                tip += end * straight; side += end * aside;
            }
            out += bent; fore += across;
            whipOut += limb.tip[k] * tip; whipFore += limb.tip[k] * side;
            // Gravity: what is only held up droops, the more the lower.
            float up = high * (1 - limb.lash.sag * q * q) + out;
            limb.out[k] = up; limb.fore[k] = fore;
            limb.whipOut[k] = whipOut; limb.whipFore[k] = whipFore;
        }
    }

    /** A tail is held by muscle: it goes over from side to side, thrown from its tip; frightened it hangs low and only its end jerks. */
    private void tail(Limb limb, int which, SqueezeStruggle.Rhythm r) {
        var b = r.burst();
        int n = limb.bones.length;
        float pace = b.pace(), clock = r.clock() - after(r, which), hard = force(r) * limb.lash.size, out = 0, rise = 0;
        float gather = gathered(r, r.clock()) * DRAWN * (.5f + .5f * r.strength());
        for (int k = 0; k < n; k++) {
            float q = limb.along[k], here = clock - pace * WAVE * (1 - q), at = .14f, whip = TWITCH * b.force() * twitch((here - b.jerk()) / pace), lift = 0;
            for (int i = 0; i < b.at().length; i++) {
                float since = (here - b.at()[i]) / pace;
                if (since <= 0) break;
                float size = b.size()[i] * mine(r, which, i), over = b.way()[i] * limb.side > 0 ? size : -.5f * size;
                whip += Math.signum(over - at) * mix(WHIP, WHIP_MOST, size) * force(r) * whip(since);
                at = mix(at, over, smooth((since - ALONE) / .14f));
                lift += size * bend(since) * (r.chance(b.number(), 60 + i) - .3f);
            }
            float up = raised(b, clock, q);
            if (b.at().length > 0) whip -= Math.signum(b.way()[0] * limb.side) * gather;
            at = mix(at, .14f, sunk(b, clock, q));
            out += limb.share[k] * at * hard * (r.timid() ? 60 : 85) + limb.tip[k] * whip;
            rise += limb.share[k] * ((r.timid() ? 14 : -10 - 16 * up) * r.strength() - lift * hard * 38);
            limb.out[k] = out; limb.fore[k] = rise;
        }
    }

    /** A wing has one joint, so its end cannot go first: it is drawn up while all is still, struck down fast and raised again slower. */
    private void wing(Limb limb, int which, float[][] pose, SqueezeStruggle.Rhythm r, float share) {
        var b = r.burst();
        float clock = r.clock(), hard = force(r), high = .45f * gathered(r, clock) + .3f * twitch((clock - b.jerk()) / b.pace()), low = 0;
        for (int i = 0; i < b.at().length; i++) {
            float since = (clock - b.at()[i]) / b.pace(), size = b.size()[i] * mine(r, which, i);
            high += size * hard * line(since, 0, 0, .10f, -1, .36f, .7f, .50f, 0);
            low += size * hard * line(since, .04f, 0, .14f, 1, .40f, 0);
        }
        spare.set(-3 + 5 * high - 8 * low, limb.side * (-23 + 14 * low), limb.side * (-18 + 20 * r.strength() * raised(b, clock, 1) + 42 * high));
        lay(pose[limb.bones[0]], to.rotationZYX(spare.z * Compose.DEGREES, spare.y * Compose.DEGREES, spare.x * Compose.DEGREES), share);
    }

    /** Pressed flat by the mood (ChenBodyLanguage), an ear only quivers, from its tip, while she fights. */
    private void ear(Limb limb, int which, float[][] pose, SqueezeStruggle.Rhythm r) {
        float size = (.25f + .75f * Math.max(gathered(r, r.clock()), raised(r.burst(), r.clock(), 1))) * r.strength(), quick = (float) Math.sin(r.seconds() * Math.PI * 2 * 7 + which * 1.9f);
        for (int k = 0; k < limb.bones.length; k++) pose[limb.bones[k]][5] += limb.side * quick * size * 5 * limb.along[k];
    }

    /** What no organ is trails after the head: half a beat behind the body, and it keeps to hanging, a few degrees. */
    private void trail(float[][] pose, SqueezeStruggle.Rhythm r) {
        var b = r.burst();
        float late = 0, hard = force(r) * smooth(r.strength() / .3f);
        for (int i = 0; i < b.at().length; i++) late += b.way()[i] * b.size()[i] * hard * answer((r.clock() - b.at()[i]) / b.pace() - (moving ? SqueezeStruggle.Rhythm.ANSWER : 0) - .2f);
        for (int bone : loose) {
            float side = bones[bone].name.endsWith("left") ? -1 : 1;
            pose[bone][3] += 2.5f * late * side;
            pose[bone][5] += side * Math.max(0, 2 * r.strength() - 3 * side * late);
        }
        for (int bone : ribbons) {
            float side = bones[bone].name.endsWith("left") ? -1 : 1;
            pose[bone][3] -= 4 * Math.abs(late);
            pose[bone][5] += side * 3 * late;
        }
    }

    /** The turn of joint {@code k} against the head. */
    private Quaternionf aim(Limb limb, int k) {
        float out = limb.out[k] * Compose.DEGREES, fore = limb.fore[k] * Compose.DEGREES;
        if (limb.tucked) return SideStrands.aim(limb.side, limb.out[k], limb.fore[k], limb.turned[k]);
        return limb.kind == StruggleOrgans.Kind.TAIL ? limb.turned[k].rotationYXZ(limb.side * out, fore, 0) : limb.turned[k].rotationZYX(limb.side * out, 0, fore);
    }
    /** Keeps the root at the head and no joint bent like a hinge, then turns the joints. */
    private void turn(Limb limb, float[][] pose, Matrix4f[] world, float share) {
        if (!limb.tucked) {
            float root = Math.abs(limb.out[0]) + Math.abs(limb.fore[0]);
            if (root > ROOT) { limb.out[0] *= ROOT / root; limb.fore[0] *= ROOT / root; }
            for (float[] turn : new float[][]{limb.out, limb.fore})
                for (int k = 1; k < limb.bones.length; k++) turn[k] = Math.clamp(turn[k], turn[k - 1] - JOINT, turn[k - 1] + JOINT);
        }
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
        limb.near = null;
        limb.nearCloth = null;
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
    /** The distance grid of the cloth beside a strand, built only when an arm comes near it. */
    private HangingCloth.Near near(Limb limb) {
        if (limb.cloth == null || limb.pry == null) return null;
        if (limb.nearCloth != limb.cloth) {
            float length = 0;
            for (float piece : limb.length) length += piece;
            var root = bones[limb.bones[0]];
            limb.near = limb.cloth.near(new Vector3f(root.x, root.y, root.z), length + 1);
            limb.nearCloth = limb.cloth;
        }
        return limb.near;
    }
    /** A stroke that would pass {@code most} slows into it from {@link #KNEE} of the way: it never stops flat against the cloth. */
    private static float give(float lift, float most) {
        float knee = KNEE * most;
        if (lift <= knee) return lift;
        float room = most - knee;
        return room <= 0 ? most : knee + room * (1 - (float) Math.exp((knee - lift) / room));
    }
    private void joint(Limb limb, int k, float[][] pose, Matrix4f[] world, float share) {
        if (!limb.given) aim(limb, k);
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
     * How the strands lie while the body is still. One of a pair hangs between the cheek and the hand ({@link SideStrands}); a single one lies over the arm: every joint in turn is lifted until its piece runs along the arm instead of into it, past the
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
            if (limb.paired) {
                // Strong enough to be thrown over the arm, and not too frightened to.
                var hand = limb.lash.size < 1 || held.rhythm.timid() ? null : limb.pry.hand(arms, world[bones[limb.bones[0]].parent], squeeze, frame);
                var near = hand == null ? null : near(limb);
                limb.pried = hand != null && (near == null || limb.pry.fits(hand, world[bones[limb.bones[0]].parent], squeeze, frame, near, held.on)) ? hand : null;
                held.on |= limb.pried != null;
            } else {
                var hand = limb.pry.hand(arms, world[bones[limb.bones[0]].parent], squeeze, frame);
                var near = hand == null ? null : near(limb);
                boolean fits = hand != null && (near == null || limb.pry.fits(hand, world[bones[limb.bones[0]].parent], squeeze, frame, near, held.on));
                held.on = fits;
                held.onto = hand == null || Float.isNaN(held.onto) ? fits ? 1 : 0 : held.onto + ((fits ? 1 : 0) - held.onto) * held.settled;
                if (held.onto > .99f) held.onto = 1;
                if (held.onto < .01f) held.onto = 0;
                limb.pried = held.onto > 0 ? hand : null;
                limb.tucked = hand != null && held.onto < 1;
                if (limb.pried != null && !limb.tucked) {
                    Arrays.fill(held.lain[i], 0);
                    continue;
                }
            }
            if (limb.tucked) {
                float in = limb.swing.inside(world[bones[limb.bones[0]].parent], squeeze, frame, arms);
                held.lain[i][0] += (in - held.lain[i][0]) * (fresh ? 1 : held.settled);
                continue;
            }
            Arrays.fill(limb.out, 0);
            Arrays.fill(limb.fore, 0);
            var turn = limb.out;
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
    /** The strike goes on from where the strand lies, up from the arm and back onto it; the root and the piece at it lie still. What lies on
     * the arm stays on it while the head tilts over it by {@code roll}. The tip strikes by itself, but not into what is under it. */
    private static void onto(Limb limb, float[] lain, float roll) {
        var turn = limb.out;
        // The root goes down with the head as well: that much more the strand turns up to stay where it lies.
        float back = -1.8f * limb.side * roll;
        for (int k = 0; k < turn.length; k++) {
            float lying = Math.min(1, lain[k] / LEVEL), under = lain[k] + (k == 0 ? 0 : back * lying);
            turn[k] = Math.min(mix(LIFTED, CURLED, limb.along[k]), Math.max(under, under + turn[k] * (1 - .4f * lying) + limb.whipOut[k]));
            limb.fore[k] += limb.whipFore[k];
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

package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.TreeMap;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Runtime secondary motion of the hair chains that hang off the head: Reimu's tied sideburns and Patchouli's long cheek locks.
 * One particle chain per lock, on the pivots of the chain bones (the hand bone first, so the root segment bends a little behind
 * a stiff clamp) and the lock's far end.
 * <p>
 * The root particle plays the authored pose (the root drives); every other particle has inertia, gravity and air drag. Each joint
 * bends back toward the authored shape relative to its simulated parent with a per-joint frequency, and the bending part of the
 * relative velocity is damped near-critically or beyond, so a swing settles with almost no rebound while the lock moving with
 * the head is not damped at all. Of what the body itself does (a turn, a hop) it feels only a share ({@link #FELT}). Each segment keeps the length the authored pose gives it (a body that squashes shortens its locks
 * with it, so the simulated lock is the drawn one), exactly, by follow-the-leader projection (only the child moves), and a
 * projection only removes stretching motion, so it never turns into bounce. A soft cone per joint is the only angle limit; the skinned body (its
 * horizontal rings, each riding the blend of its slice bones) and the floor push particles and segment middles out with friction.
 * <p>
 * The solved particles turn each chain bone about its posed pivot, so skinning, wall yield and every reader of the bone matrices
 * see the simulated lock. Shared by the game renderer and the offline preview; model units, model space (y = 0 is the floor,
 * -Z is forward). Deterministic for one sequence of frame times.
 */
public final class HairSim {
    /** Fixed substep in seconds; a frame advances in whole substeps and keeps the remainder. */
    public static final float STEP = 1/120f;
    /** Substep of a far lock ({@link HairLod.Level#COARSE}): one a frame at 60 frames a second, the same frequencies and damping. */
    public static final float COARSE_STEP = 1/60f;
    /** Larger frame gaps (unseen, paused, teleported) restart from the posed lock instead of integrating a jump. */
    static final float RESTART_GAP = .5f, RESTART_MOVE = 24;
    /** Where under the head the floor is measured: below the locks in front of the cheeks. */
    private static final float FLOOR_AT = -5;
    /** Real gravity in model units (16 a block) per second squared. */
    static final float GRAVITY = 9.81f * 16;
    /**
     * The share of the body's own travel and turning the hair feels; for the rest it rides with the body. With all of it a lock flicks
     * past its line at the end of every turn (user 12-26: 果冻效果太夸张了，特别是转身的时候总会弹一下).
     */
    static final float FELT = .3f;
    /** Share of a soft-cone excess turned back each substep. */
    static final float CONE_RETURN = .6f;
    /** Hair slides over the cheek: static and kinetic friction against the body. */
    static final float BODY_STATIC = .3f, BODY_KINETIC = .2f;
    /**
     * The hair keeps this much clear of the body beyond touching. The body is a polygon of a few corners a ring and its slices bend
     * against each other, so a vertex a little to the side of a particle or segment middle meets a corner the held point's own
     * direction does not. Without it the shipped clips sink up to 0.15, with it none over 0.05 ({@code HairPenetrationGateTest}).
     * Model units; 16 = one block, so about a tenth of a pixel. Never more than the clearance a hair vertex has at rest, so a lock
     * lying on the cheek is not lifted off it.
     */
    static final float SKIN_MARGIN = .13f;
    /**
     * How far a {@link Profile#full} lock stands into the floor, where the ground hides it, before the floor bends it: loose strands give. A
     * short tuft held up to the last bit folds sideways over half its length to win a tenth of it, into a knot.
     */
    static final float GIVE = .5f;
    /** Bending damping per substep never removes more than this share of the relative velocity. */
    static final float DAMP_CAP = .95f;
    /**
     * Per-chain behaviour. Arrays run over the particles after the root (index 0 is the first particle below the root pivot); a
     * shorter array repeats its last value. hz: bending frequency of the joint above the particle; zeta: its damping ratio; cone:
     * degrees the segment may leave the authored bend before it is turned back softly; hold: first-order pull toward the authored
     * place per substep (moves the previous position too, so it stores no energy); drag: air drag per second; sideBend: how much
     * stiffer bending toward the body's sideways axis is (a flat thick lock is stiff edgewise); curl: forward and inward degrees
     * of built-in curvature on each joint from particle curlFrom down (the tuft); friction: static and kinetic floor friction;
     * pinned: how many particles after the root ride the authored pose exactly (the part of the lock that sits under the hair
     * mass, which the stand-off and the swing never move off it; the entries of the arrays for them are not used); gravity: the share
     * of gravity it feels (0: muscle holds it up, as a tail or an ear); felt: see {@link #FELT}; full: the lock is as wide one way as the
     * other and stays off the body by its half width whichever way the head turns under it, not only by the side it shows it at rest.
     * <p>
     * The numbers are the light feel the user picked: joints at critical damping, a hint of softness and no bounce. The angle of a
     * joint answers an acceleration of the body in proportion to 1 / its segment length, so a short tuft segment is stiffer than
     * the lock above it, never softer.
     */
    public record Profile(float[] hz, float[] zeta, float[] cone, float[] hold, float drag, float sideBend, float curlForward,
            float curlIn, int curlFrom, float staticFriction, float kineticFriction, int pinned, float gravity, float felt, boolean full) {
        /** Hair: it hangs, and rides along with the body. */
        public Profile(float[] hz, float[] zeta, float[] cone, float[] hold, float drag, float sideBend, float curlForward,
                float curlIn, int curlFrom, float staticFriction, float kineticFriction, int pinned) {
            this(hz, zeta, cone, hold, drag, sideBend, curlForward, curlIn, curlFrom, staticFriction, kineticFriction, pinned, 1, FELT);
        }
        public Profile(float[] hz, float[] zeta, float[] cone, float[] hold, float drag, float sideBend, float curlForward,
                float curlIn, int curlFrom, float staticFriction, float kineticFriction, int pinned, float gravity, float felt) {
            this(hz, zeta, cone, hold, drag, sideBend, curlForward, curlIn, curlFrom, staticFriction, kineticFriction, pinned, gravity, felt, false);
        }
        static float at(float[] values, int k) { return values[Math.min(k, values.length) - 1]; }
    }

    /** Reimu's thin tied sideburn: lock_1..4, the paper tube (particle 5), the black tuft below it (6, 7) with a small built-in hook. */
    public static final Profile SIDEBURN = new Profile(
            new float[]{12, 8, 6, 4.5f, 4, 7, 7}, new float[]{1.2f, 1.15f, 1.1f, 1.1f, 1.1f, 1, 1},
            new float[]{12, 25, 30, 35, 25, 40, 40}, new float[]{0, 0, .01f, .015f, .015f, .01f, 0},
            1.5f, 1, 10, 8, 6, .7f, .5f, 2);
    /**
     * The sideburn on fine joints: five short ones from under the head's hair to the paper tube (particles 3 to 7), three in the loose tuft
     * below it (8 to 10), a little softer than the lock, so that it comes after it. It feels more of the body than the lock of three long
     * joints did and moves through thicker air: it trails three times as far behind a turn and swings half as far past its line.
     */
    public static final Profile FINE_SIDEBURN = new Profile(
            new float[]{12, 12, 8, 7.5f, 7, 6.5f, 3.2f, 7, 6, 5.5f}, new float[]{1.2f, 1.2f, 1.1f, 1.1f, 1.1f, 1.1f, 1.1f, 1, 1, 1},
            new float[]{12, 12, 16, 18, 20, 22, 25, 30, 30, 30}, new float[]{0, 0, .01f, .01f, .01f, .01f, .015f, .01f, .005f, 0},
            5, 1, 5, 3, 8, .7f, .5f, 2, 1, .5f, true);
    /** Patchouli's thick cheek lock: stiff, small swing, stiff edgewise, grips the floor and buckles forward. */
    public static final Profile CHEEK_LOCK = new Profile(
            new float[]{16, 11, 9, 7, 6, 5, 8}, new float[]{1, 1, 1, 1, 1, .95f, .95f},
            new float[]{8, 14, 18, 22, 26, 30, 35}, new float[]{0, .01f, .02f, .02f, .02f, .01f, 0},
            2.5f, 3, 0, 0, 99, .85f, .7f, 0);

    /** The profile of a form's lock chains, or null when the form has none. */
    public static Profile profile(String id) {
        return switch (id) {
            case "patchouli" -> CHEEK_LOCK;
            case "reimu", "reimu_face", "reimu_deibu" -> SIDEBURN;
            default -> null;
        };
    }

    /**
     * One lock: bones root to tip, rest particles (pivots, then the end), particle radius and lowest height (the floor test), and how
     * far the hair around each particle, and around the middle of the segment above it, reaches toward the body (the body test).
     */
    private record Chain(int[] bones, Vector3f[] rest, float[] radius, float[] floor, float[] reach, float[] reachMid, float side) {}

    /**
     * One horizontal ring of the rest body surface, riding the blend of the two slice bones its vertices are skinned to (weight of
     * the second). The ring is the polygon of its vertices about the centre (angle, x and z relative to the centre, by angle), so
     * the corners and the chords of the drawn body are exact.
     */
    private record Ring(int first, int second, float weight, float y, float cx, float cz, float[] angle, float[] px, float[] pz) {
        /** Distance from the centre to the polygon along the direction at this angle. */
        float at(float a) {
            int n = angle.length, i = n - 1;
            for (int k = 0; k < n; k++) if (angle[k] <= a) i = k;
            int j = (i + 1) % n;
            float dx = (float) Math.cos(a), dz = (float) Math.sin(a), ex = px[j] - px[i], ez = pz[j] - pz[i];
            float t = -(px[i] * dz - pz[i] * dx) / (ex * dz - ez * dx);
            return (px[i] + t * ex) * dx + (pz[i] + t * ez) * dz;
        }
    }

    private final Profile profile;
    private final Chain[] chains;
    private final int root;
    private final Ring[] rings;
    // Per-step frame (sim space): sideways and forward axes of the root, the rings' blended bone matrices and their inverses.
    private final Vector3f axis = new Vector3f(), forward = new Vector3f();
    private final Matrix4f[] ringWorld, ringInverse;
    /** The body of this step: the rings, or a pregnant one's. */
    private Ring[] skin;
    // Scratch.
    private final Vector3f a = new Vector3f(), b = new Vector3f(), d = new Vector3f(), u = new Vector3f(), n = new Vector3f(),
            seg = new Vector3f(), rootVelocity = new Vector3f(), start = new Vector3f(), mid = new Vector3f(), before = new Vector3f();
    private final Quaternionf q = new Quaternionf(), turned = new Quaternionf();
    private final Matrix4f m = new Matrix4f();
    private final Vector3f[] authored, authoredBefore, drawn;
    /** Authored length of the segment above each particle at the current substep. */
    private final float[] span;
    private int[] riders = {}, parents = {};
    private Matrix4f[] carried = {};

    private HairSim(Profile profile, Chain[] chains, int root, Ring[] rings) {
        this.profile = profile; this.chains = chains; this.root = root; this.rings = rings;
        int most = Math.max(rings.length, Belly.RINGS);
        ringWorld = new Matrix4f[most];
        ringInverse = new Matrix4f[most];
        for (int i = 0; i < most; i++) { ringWorld[i] = new Matrix4f(); ringInverse[i] = new Matrix4f(); }
        most = 0;
        for (var chain : chains) most = Math.max(most, chain.rest.length);
        authored = points(most); authoredBefore = points(most); drawn = points(most);
        span = new float[most];
    }

    private static Vector3f[] points(int count) {
        var r = new Vector3f[count];
        for (int k = 0; k < count; k++) r[k] = new Vector3f();
        return r;
    }

    /**
     * The simulation for a model, or null when the form has no simulated chain. Chains (one for each side that has lock bones)
     * are hand_{side} and its fine joints ({@link LockJoints}), or hand_{side} → hand_{side}_lock_1..4 → hand_{side}_tip → hand_{side}_tip_2.. (the tuft bones, when the form has them),
     * the end being the far end of the lock on its centre line. The body is the rings of the rest body surface; the hair keeps the
     * reach it has at rest (see {@link #reach}), so a lock lying on the cheek is in contact, not in collision.
     */
    public static HairSim of(String id, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var profile = profile(id);
        if (profile == SIDEBURN && LockJoints.joints(bones, "hand_left").length > 0) profile = FINE_SIDEBURN;
        return profile == null ? null : of(id, profile, bones, rest, bindings, names, starts, counts);
    }

    static HairSim of(String id, Profile profile, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var chains = new ArrayList<int[]>();
        for (String side : new String[]{"left", "right"}) {
            String hand = "hand_" + side;
            int[] fine = LockJoints.joints(bones, hand);
            if (fine.length == 0 && Rig.index(bones, hand + "_lock_1") < 0) continue;
            var list = new ArrayList<Integer>();
            list.add(Rig.index(bones, hand));
            if (fine.length > 0) {
                for (int joint : fine) list.add(joint);
                chains.add(list.stream().mapToInt(Integer::intValue).toArray());
                continue;
            }
            for (int k = 1; k <= 4; k++) list.add(Rig.index(bones, hand + "_lock_" + k));
            list.add(Rig.index(bones, hand + "_tip"));
            for (int k = 2; Rig.index(bones, hand + "_tip_" + k) >= 0; k++) list.add(Rig.index(bones, hand + "_tip_" + k));
            chains.add(list.stream().mapToInt(Integer::intValue).toArray());
        }
        return of(id, profile, chains, bones, rest, bindings, names, starts, counts);
    }

    /** The simulation of any chains of bones, each from its root to its tip. */
    public static HairSim of(String id, Profile profile, List<int[]> bonesOfChains, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings,
            String[] names, int[] starts, int[] counts) {
        int root = Rig.index(bones, "root");
        var rings = rings(rest, bindings, names, starts, counts);
        var chains = new ArrayList<Chain>();
        for (int[] chain : bonesOfChains) {
            int count = chain.length;
            for (int k = 0; k < count; k++) if (chain[k] < 0 || k > 0 && bones[chain[k]].parent != chain[k - 1])
                throw new IllegalArgumentException(id + ": broken hair chain " + bones[chain[0]].name);
            var points = new Vector3f[count + 1];
            for (int k = 0; k < count; k++) points[k] = new Vector3f(bones[chain[k]].x, bones[chain[k]].y, bones[chain[k]].z);
            points[count] = lockEnd(points[count - 1], chain[count - 1], rest, bindings);
            var radius = new float[count + 1];
            var floor = new float[count + 1];
            for (int k = 1; k <= count; k++) {
                radius[k] = radius(points[k - 1], points[k], chain[k - 1], rest, bindings);
                // Highest floor contact of the particle (see collide); never above its rest height (rest contact is not a collision).
                floor[k] = Math.min(k == count ? 0 : radius[k], points[k].y);
            }
            var reach = reach(rings, points, chain, rest, bindings, profile.full);
            chains.add(new Chain(chain, points, radius, floor, reach[0], reach[1], Math.signum(points[0].x)));
        }
        var sim = new HairSim(profile, chains.toArray(Chain[]::new), root, rings);
        sim.riders(bones);
        return sim;
    }

    private static boolean bound(Skin.Binding w, int bone) {
        return w.first() == bone && w.weight() < .5f || w.second() == bone && w.weight() >= .5f;
    }

    private static Vector3f vertex(float[] rest, int v) { return new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]); }

    /**
     * The far end of the lock: the point of its centre line (from the last joint through the centre of the vertices that ride the
     * last bone) at the farthest of those vertices. The last segment is then as long as the hair it carries.
     */
    private static Vector3f lockEnd(Vector3f joint, int tip, float[] rest, Skin.Binding[] bindings) {
        var points = new ArrayList<Vector3f>();
        var centre = new Vector3f();
        for (int v = 0; v < bindings.length; v++) if (bound(bindings[v], tip)) { var p = vertex(rest, v); points.add(p); centre.add(p); }
        var along = centre.div(points.size()).sub(joint).normalize();
        float reach = 0;
        for (var p : points) reach = Math.max(reach, new Vector3f(p).sub(joint).dot(along));
        return new Vector3f(joint).fma(reach, along);
    }

    /** Hair half-thickness of a segment: 0.8 of the median distance of its vertices from the segment's axis. */
    private static float radius(Vector3f from, Vector3f to, int bone, float[] rest, Skin.Binding[] bindings) {
        var along = new Vector3f(to).sub(from).normalize();
        var distances = new ArrayList<Float>();
        for (int v = 0; v < bindings.length; v++) if (bound(bindings[v], bone)) {
            var p = vertex(rest, v).sub(from);
            distances.add(p.fma(-p.dot(along), along).length());
        }
        if (distances.isEmpty()) return .3f;
        distances.sort(null);
        return Math.clamp(.8f * distances.get(distances.size() / 2), .15f, 1.2f);
    }

    /**
     * How far inward the hair around each particle (first array) and around the middle of the segment above it (second) reaches,
     * measured at rest: the horizontal clearance of the point from the body minus the least clearance of the lock vertices nearest
     * to it (a vertex already in the skin counts as touching), and the {@link #SKIN_MARGIN}, at most that least clearance. The point stays this far from the
     * body, so the nearest hair vertex stays off the skin. Particle 0 is the root, which plays the authored pose, and has none.
     */
    private static float[][] reach(Ring[] rings, Vector3f[] points, int[] chain, float[] rest, Skin.Binding[] bindings, boolean full) {
        int count = points.length;
        // The points the hair is held by: the particles, then the middle of each segment (index count + k, above particle k).
        var held = new Vector3f[2 * count];
        for (int k = 0; k < count; k++) held[k] = points[k];
        for (int k = 1; k < count; k++) held[count + k] = new Vector3f(points[k - 1]).add(points[k]).mul(.5f);
        held[count] = held[0];
        var least = new float[2 * count];
        Arrays.fill(least, Float.MAX_VALUE);
        var wide = new float[2 * count];
        for (int v = 0; v < bindings.length; v++) {
            boolean rides = false;
            for (int bone : chain) rides |= bound(bindings[v], bone);
            if (!rides) continue;
            var p = vertex(rest, v);
            int nearest = 0;
            for (int h = 1; h < held.length; h++) if (h != count && p.distanceSquared(held[h]) < p.distanceSquared(held[nearest])) nearest = h;
            if (nearest == 0) continue;
            least[nearest] = Math.min(least[nearest], clearance(rings, p));
            if (full) wide[nearest] = Math.max(wide[nearest], (float) Math.hypot(p.x - held[nearest].x, p.z - held[nearest].z));
        }
        var reach = new float[2][count];
        for (int k = 1; k < count; k++) {
            float at = clearance(rings, held[k]), between = clearance(rings, held[count + k]);
            reach[0][k] = Math.max(reach(at, least[k]), Math.min(at, wide[k]));
            reach[1][k] = Math.max(reach(between, least[count + k]), Math.min(between, wide[count + k]));
        }
        return reach;
    }

    /**
     * The reach of one held point of clearance {@code clearance} from the body whose nearest hair vertex has clearance {@code least}: the hair
     * keeps the {@link #SKIN_MARGIN} off the skin, but never more than the room it has at rest, so a point that is authored at or
     * under the skin is never pushed further out than the authored pose puts it.
     */
    private static float reach(float clearance, float least) {
        float room = Math.max(0, least);
        return clearance - room + Math.min(room, SKIN_MARGIN);
    }

    /** Body rings: rest body-surface vertices grouped by height, each ring a polygon about its centre. */
    private static Ring[] rings(float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var byHeight = new HashMap<Integer, ArrayList<Integer>>();
        for (int p = 0; p < names.length; p++) if (LeashRing.bodySurface(names[p]))
            for (int v = starts[p]; v < starts[p] + counts[p]; v++) byHeight.computeIfAbsent(Math.round(rest[v * 8 + 1] * 100), key -> new ArrayList<>()).add(v);
        var rings = new ArrayList<Ring>();
        for (var entry : byHeight.entrySet()) {
            var ring = entry.getValue();
            if (ring.size() < 12) continue;
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            var votes = new HashMap<List<Integer>, Integer>();
            var weights = new HashMap<List<Integer>, Float>();
            for (int v : ring) {
                minX = Math.min(minX, rest[v * 8]); maxX = Math.max(maxX, rest[v * 8]);
                minZ = Math.min(minZ, rest[v * 8 + 2]); maxZ = Math.max(maxZ, rest[v * 8 + 2]);
                var w = bindings[v];
                var pair = List.of(w.first(), w.second());
                votes.merge(pair, 1, Integer::sum);
                weights.merge(pair, w.weight(), Float::sum);
            }
            float cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
            var corners = new TreeMap<Float, float[]>();
            for (int v : ring) {
                float dx = rest[v * 8] - cx, dz = rest[v * 8 + 2] - cz;
                if (dx * dx + dz * dz > 1e-4f) corners.put((float) Math.atan2(dz, dx), new float[]{dx, dz});
            }
            var skin = votes.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).orElseThrow();
            rings.add(ring(skin.getKey().get(0), skin.getKey().get(1), weights.get(skin.getKey()) / skin.getValue(), entry.getKey() / 100f, cx, cz, corners));
        }
        rings.sort((x, y) -> Float.compare(x.y, y.y));
        return rings.size() < 2 ? new Ring[0] : rings.toArray(Ring[]::new);
    }

    private static Ring ring(int first, int second, float weight, float y, float cx, float cz, TreeMap<Float, float[]> corners) {
        var angle = new float[corners.size()];
        var px = new float[angle.length];
        var pz = new float[angle.length];
        int c = 0;
        for (var corner : corners.entrySet()) { angle[c] = corner.getKey(); px[c] = corner.getValue()[0]; pz[c] = corner.getValue()[1]; c++; }
        return new Ring(first, second, weight, y, cx, cz, angle, px, pz);
    }

    /** Horizontal clearance of a rest point from the rest body (negative inside); the body goes straight on past its end rings. */
    private static float clearance(Ring[] rings, Vector3f p) {
        int i = 0;
        while (i + 2 < rings.length && p.y > rings[i + 1].y) i++;
        var lo = rings[i]; var hi = rings[i + 1];
        float s = Math.clamp((p.y - lo.y) / (hi.y - lo.y), 0, 1);
        float cx = lo.cx + (hi.cx - lo.cx) * s, cz = lo.cz + (hi.cz - lo.cz) * s;
        float dx = p.x - cx, dz = p.z - cz;
        float angle = (float) Math.atan2(dz, dx);
        float body = lo.at(angle) + (hi.at(angle) - lo.at(angle)) * s;
        return (float) Math.sqrt(dx * dx + dz * dz) - body;
    }

    /** One entity's chain particles. */
    public static final class State {
        final Vector3f[][] pos, vel, x, target, last;
        boolean ready;
        float carry;
        private float size = 1, drop, amount, contraction;
        /** Where the body's root stood and how it was turned at the last call. */
        private final Vector3f bodyAt = new Vector3f();
        private final Quaternionf bodyTurn = new Quaternionf();
        /** The skin of a pregnant body in the frame of its head, or null. */
        private Ring[] pregnant;
        State(Chain[] chains) {
            pos = points(chains); vel = points(chains); x = points(chains);
            target = points(chains); last = points(chains);
        }
        private static Vector3f[][] points(Chain[] chains) {
            var r = new Vector3f[chains.length][];
            for (int i = 0; i < r.length; i++) r[i] = HairSim.points(chains[i].rest.length);
            return r;
        }
        /**
         * Body size relative to a standard adult (growth and form scale): a smaller body's hair is faster, as real hair of that
         * length (frequencies scale by 1/sqrt(size), gravity in model units by 1/size).
         */
        public void size(float size) { this.size = size; }
        /** Forget the motion: the next step starts at the posed lock. */
        public void reset() { ready = false; carry = 0; }
        /** Simulated lock end of a chain (0 left, 1 right), sim space; for tests and checks. */
        public Vector3f end(int chain) { return new Vector3f(pos[chain][pos[chain].length - 1]); }
        /** Particles of a chain: the root, one per joint and the end. */
        public int points(int chain) { return pos[chain].length; }
        public Vector3f point(int chain, int k) { return new Vector3f(pos[chain][k]); }
    }

    public State state() { return new State(chains); }
    /**
     * The belly of this body from now on. The simulation stays in the frame of the ordinary head, which the drawing carries up with
     * the solved locks ({@link Belly#crown}): there the floor lies deeper, and the skin is the belly as the head sees it.
     */
    public void belly(State s, Belly belly, float amount, float contraction) {
        if (amount == s.amount && contraction == s.contraction) return;
        s.amount = amount; s.contraction = contraction;
        if (amount <= 0) { s.drop = 0; s.pregnant = null; return; }
        var under = belly.crown(amount, contraction, m).invert();
        s.drop = -under.transformPosition(a.set(0, 0, FLOOR_AT)).y;
        s.pregnant = new Ring[Belly.RINGS];
        for (int r = 0; r < s.pregnant.length; r++) {
            // It rides the bones that the ordinary skin there does.
            float height = belly.rest[r][0].y;
            var near = rings[0];
            for (var ring : rings) if (Math.abs(ring.y - height) < Math.abs(near.y - height)) near = ring;
            var side = new Vector3f[belly.rest[r].length];
            float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE, y = 0;
            for (int c = 0; c < side.length; c++) {
                belly.besideHead(r, c, amount, under, side[c] = new Vector3f());
                minZ = Math.min(minZ, side[c].z); maxZ = Math.max(maxZ, side[c].z); y += side[c].y / side.length;
            }
            var corners = new TreeMap<Float, float[]>();
            for (var point : side) for (int sign = -1; sign <= 1; sign += 2) {
                float dx = sign * point.x, dz = point.z - (minZ + maxZ) / 2;
                corners.put((float) Math.atan2(dz, dx), new float[]{dx, dz});
            }
            s.pregnant[r] = ring(near.first, near.second, near.weight, y, 0, (minZ + maxZ) / 2, corners);
        }
    }
    public int chains() { return chains.length; }

    /** {@link #step(State, Matrix4f[], float, Matrix4f, boolean)} at full detail. */
    public void step(State s, Matrix4f[] world, float dt, Matrix4f delta) { step(s, world, dt, delta, false); }

    /**
     * Advance a state by dt seconds toward the authored bone pose in world (sim space, read only). delta maps points of the
     * previous call's frame into this one when the body moved through the world (null: the frame did not move). coarse: a far
     * lock, advanced in {@link #COARSE_STEP} substeps.
     */
    public void step(State s, Matrix4f[] world, float dt, Matrix4f delta, boolean coarse) {
        for (int i = 0; i < chains.length; i++) targets(chains[i], world, s.target[i]);
        if (delta != null && s.ready) {
            if (Math.abs(delta.m30()) + Math.abs(delta.m31()) + Math.abs(delta.m32()) > RESTART_MOVE) s.ready = false;
            else {
                move(s, delta);
                delta.transformPosition(s.bodyAt);
                s.bodyTurn.premul(delta.getUnnormalizedRotation(q));
            }
        }
        if (s.ready) ride(s, world[root]);
        s.bodyAt.set(world[root].m30(), world[root].m31(), world[root].m32());
        world[root].getUnnormalizedRotation(s.bodyTurn);
        if (!s.ready || dt > RESTART_GAP || dt < 0) {
            for (int i = 0; i < chains.length; i++) for (int k = 0; k < chains[i].rest.length; k++) {
                s.pos[i][k].set(s.target[i][k]); s.last[i][k].set(s.target[i][k]); s.vel[i][k].zero();
            }
            s.ready = true; s.carry = 0;
            return;
        }
        float h = coarse ? COARSE_STEP : STEP;
        s.carry += dt;
        int steps = (int) (s.carry / h);
        s.carry -= steps * h;
        if (steps == 0) return;
        forward.set(0, 0, -1); world[root].transformDirection(forward).normalize();
        axis.set(1, 0, 0); world[root].transformDirection(axis).normalize();
        skin = s.pregnant == null ? rings : s.pregnant;
        for (int r = 0; r < skin.length; r++) {
            ringWorld[r].set(world[skin[r].first]);
            if (skin[r].weight > 0) ringWorld[r].lerp(world[skin[r].second], skin[r].weight);
            ringInverse[r].set(ringWorld[r]).invert();
        }
        for (int i = 0; i < chains.length; i++) {
            var t = s.target[i]; var l = s.last[i];
            int count = chains[i].rest.length;
            for (int step = 1; step <= steps; step++) {
                float share = step / (float) steps, previous = (step - 1) / (float) steps;
                for (int k = 0; k < count; k++) { authored[k].set(l[k]).lerp(t[k], share); authoredBefore[k].set(l[k]).lerp(t[k], previous); }
                for (int k = 1; k < count; k++) span[k] = l[k].distance(l[k - 1]) * (1 - share) + t[k].distance(t[k - 1]) * share;
                integrate(chains[i], s, i, h);
            }
            for (int k = 0; k < count; k++) l[k].set(t[k]);
        }
    }

    /** The hair goes along with what the body has done since the last call, but for the share it feels. */
    private void ride(State s, Matrix4f body) {
        body.getUnnormalizedRotation(turned).mul(s.bodyTurn.conjugate(q));
        q.identity().slerp(turned, 1 - profile.felt);
        a.set(body.m30(), body.m31(), body.m32()).sub(s.bodyAt).mul(1 - profile.felt).add(s.bodyAt);
        move(s, m.translation(a).rotate(q).translate(-s.bodyAt.x, -s.bodyAt.y, -s.bodyAt.z));
    }

    private void move(State s, Matrix4f by) {
        for (int i = 0; i < chains.length; i++) for (int k = 0; k < chains[i].rest.length; k++) {
            by.transformPosition(s.pos[i][k]); by.transformPosition(s.last[i][k]); by.transformDirection(s.vel[i][k]);
        }
    }

    private void targets(Chain chain, Matrix4f[] world, Vector3f[] out) {
        out[0].set(chain.rest[0]); world[chain.bones[0]].transformPosition(out[0]);
        for (int k = 1; k < chain.rest.length; k++) { out[k].set(chain.rest[k]); world[chain.bones[k - 1]].transformPosition(out[k]); }
    }

    private void integrate(Chain chain, State s, int i, float h) {
        var p = profile; var A = authored;
        var pos = s.pos[i]; var vel = s.vel[i]; var x = s.x[i];
        int last = chain.rest.length - 1;
        float gravity = p.gravity * GRAVITY / s.size;
        // Radians a joint of 1 Hz turns through in one substep, at this body's tempo.
        float turn = (float) (2 * Math.PI * h / Math.sqrt(s.size));
        rootVelocity.set(A[0]).sub(authoredBefore[0]).div(h);
        x[0].set(A[0]); pos[0].set(A[0]); vel[0].set(rootVelocity);
        // The pinned particles ride the authored pose with its velocity; the rest are free.
        for (int k = 1; k <= p.pinned; k++) { x[k].set(A[k]); pos[k].set(A[k]); vel[k].set(A[k]).sub(authoredBefore[k]).div(h); }
        for (int k = p.pinned + 1; k <= last; k++) {
            vel[k].y -= h * gravity;
            vel[k].mul(1 - p.drag * h);
            x[k].set(pos[k]).fma(h, vel[k]);
        }
        for (int k = p.pinned + 1; k <= last; k++) {
            // Bend: the authored segment, carried by the turn of the authored parent segment onto the simulated one.
            seg.set(A[k]).sub(A[k - 1]).normalize(span[k]);
            if (k >= 2) { q.rotationTo(a.set(A[k - 1]).sub(A[k - 2]), b.set(x[k - 1]).sub(x[k - 2])); q.transform(seg); }
            if (k >= p.curlFrom && (p.curlForward != 0 || p.curlIn != 0)) {
                q.identity().rotateAxis((float) Math.toRadians(p.curlForward), axis.x, axis.y, axis.z)
                        .rotateAxis((float) Math.toRadians(p.curlIn * chain.side), forward.x, forward.y, forward.z);
                q.transform(seg);
            }
            float w = Profile.at(p.hz, k) * turn, beta = Math.min(1, w * w);
            d.set(x[k - 1]).add(seg).sub(x[k]);
            float sideways = d.dot(axis);
            x[k].fma(beta, d).fma((Math.min(1, beta * p.sideBend) - beta) * sideways, axis);
            float hold = Profile.at(p.hold, k);
            if (hold > 0) { n.set(A[k]).sub(x[k]).mul(hold); x[k].add(n); pos[k].add(n); }
            // Soft cone: a joint bent far past the authored bend turns part of the excess back.
            u.set(x[k]).sub(x[k - 1]);
            float angle = u.angle(seg), cone = (float) Math.toRadians(Profile.at(p.cone, k));
            if (angle > cone) {
                n.set(u).cross(seg);
                if (n.lengthSquared() < 1e-12f) n.set(axis);
                n.normalize();
                q.rotationAxis(CONE_RETURN * (angle - cone), n.x, n.y, n.z).transform(u);
                x[k].set(x[k - 1]).add(u);
            }
            collide(chain, k, x[k], x[k - 1], pos[k], s.drop);
            // Follow the leader: the authored length, exactly; only the child moves, so the root drives.
            u.set(x[k]).sub(x[k - 1]);
            float len = u.length();
            if (len > 1e-6f) x[k].set(x[k - 1]).fma(span[k] / len, u);
        }
        for (int k = p.pinned + 1; k <= last; k++) vel[k].set(x[k]).sub(pos[k]).div(h);
        // Bending damping: only the part of the velocity relative to the parent that bends the joint.
        for (int k = p.pinned + 1; k <= last; k++) {
            d.set(vel[k]).sub(vel[k - 1]);
            u.set(x[k]).sub(x[k - 1]).normalize();
            d.fma(-d.dot(u), u);
            vel[k].fma(-Math.min(DAMP_CAP, 2 * Profile.at(p.zeta, k) * Profile.at(p.hz, k) * turn), d);
        }
        for (int k = p.pinned + 1; k <= last; k++) pos[k].set(x[k]);
    }

    /**
     * Push a particle out of the floor and the body; the tangential move this substep meets friction. The hair around a joint
     * reaches below it by the lock's half thickness times how far its segment leans from upright (a lock hanging straight down
     * has only more hair under the joint, a lock lying down rests on its side); the end particle is the hair's end face and
     * comes down to the floor itself. So a lock that hangs a little low on a landing does not fold its tuft on air.
     */
    private void collide(Chain chain, int k, Vector3f point, Vector3f parent, Vector3f previous, float drop) {
        float floor = chain.floor[k];
        if (k < chain.rest.length - 1) {
            float sx = point.x - parent.x, sy = point.y - parent.y, sz = point.z - parent.z, flat = sx * sx + sz * sz;
            floor = Math.min(floor, chain.radius[k] * (float) Math.sqrt(flat / (flat + sy * sy)));
        }
        floor -= profile.full ? drop + GIVE : drop;
        if (point.y < floor) {
            float depth = floor - point.y;
            point.y = floor;
            friction(point, previous, n.set(0, 1, 0), depth, profile.staticFriction, profile.kineticFriction);
        }
        // The middle of the segment above (only the child moves, so it takes the push twice over), then the particle itself.
        mid.set(point).add(parent).mul(.5f);
        before.set(mid);
        if (pushOut(mid, chain.reachMid[k]) > 0) point.add(mid.sub(before).mul(2));
        float depth = pushOut(point, chain.reach[k]);
        if (depth > 0) friction(point, previous, n, depth, BODY_STATIC, BODY_KINETIC);
    }

    /**
     * Push a point out of the body to its reach from the surface (in the rings' frame, the horizontal distance of the point from
     * the ring centre to the ring polygon). Returns the depth pushed, 0 when clear, and leaves the outward direction in n.
     */
    private float pushOut(Vector3f point, float reach) {
        for (int r = 0; r + 1 < skin.length; r++) {
            ringInverse[r].transformPosition(a.set(point));
            var lo = skin[r]; var hi = skin[r + 1];
            if (a.y < lo.y || a.y > hi.y) continue;
            float s = (a.y - lo.y) / (hi.y - lo.y);
            float cx = lo.cx + (hi.cx - lo.cx) * s, cz = lo.cz + (hi.cz - lo.cz) * s;
            float dx = a.x - cx, dz = a.z - cz, dist = (float) Math.sqrt(dx * dx + dz * dz);
            float angle = (float) Math.atan2(dz, dx);
            float need = lo.at(angle) + (hi.at(angle) - lo.at(angle)) * s + reach;
            if (dist >= need || dist <= 1e-5f) return 0;
            a.x = cx + dx / dist * need; a.z = cz + dz / dist * need;
            ringWorld[r].transformPosition(a);
            n.set(dx / dist, 0, dz / dist);
            ringWorld[r].transformDirection(n).normalize();
            float depth = a.distance(point);
            point.set(a);
            return depth;
        }
        return 0;
    }

    /** Position-based Coulomb friction: a tangential move below muS x depth is cancelled, a larger one shortened by muK x depth. */
    private void friction(Vector3f point, Vector3f previous, Vector3f normal, float depth, float muS, float muK) {
        b.set(point).sub(previous);
        b.fma(-b.dot(normal), normal);
        float slide = b.length();
        if (slide < 1e-7f) return;
        if (slide < muS * depth) point.sub(b);
        else point.fma(-Math.min(1, muK * depth / slide), b);
    }

    /** Turn each chain bone of the authored pose in world (sim space) so the lock runs through the simulated particles. */
    public void apply(State s, Matrix4f[] world) {
        if (!s.ready) return;
        for (int i = 0; i < riders.length; i++) carried[i].set(world[parents[i]]).invert().mul(world[riders[i]]);
        for (int i = 0; i < chains.length; i++) {
            var chain = chains[i]; var t = drawn; var pos = s.pos[i];
            targets(chain, world, t);
            // Each bone keeps its posed pivot on the simulated parent and turns its posed direction onto the simulated one.
            start.set(t[0]);
            for (int k = 0; k < chain.bones.length; k++) {
                a.set(t[k + 1]).sub(t[k]);
                b.set(pos[k + 1]).sub(k == 0 ? t[0] : pos[k]);
                q.rotationTo(a, b);
                var w = world[chain.bones[k]];
                m.translation(start).rotate(q).translate(-t[k].x, -t[k].y, -t[k].z).mul(w);
                w.set(m);
                // The next bone starts at the end of this one as drawn (lengths are exact, so this is the simulated particle).
                start.set(chain.rest[k + 1]); w.transformPosition(start);
            }
        }
        for (int i = 0; i < riders.length; i++) world[riders[i]].set(world[parents[i]]).mul(carried[i]);
    }

    /** The bones that hang on a chain without being part of it go along with it as posed: the riders, parents first, and the parent of each. */
    private void riders(Rig.Bone[] bones) {
        var chained = new java.util.HashSet<Integer>();
        for (var chain : chains) for (int bone : chain.bones) chained.add(bone);
        var found = new ArrayList<Integer>();
        for (int i = 0; i < bones.length; i++)
            if (!chained.contains(i) && (chained.contains(bones[i].parent) || found.contains(bones[i].parent))) found.add(i);
        riders = found.stream().mapToInt(i -> i).toArray();
        parents = found.stream().mapToInt(i -> bones[i].parent).toArray();
        carried = Rig.matrices(riders.length);
    }
}

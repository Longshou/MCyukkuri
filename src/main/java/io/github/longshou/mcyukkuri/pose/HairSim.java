package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
 * the head is not damped at all. Each segment keeps the length the authored pose gives it (a body that squashes shortens its locks
 * with it, so the simulated lock is the drawn one), exactly, by follow-the-leader projection (only the child moves), and a
 * projection only removes stretching motion, so it never turns into bounce. A soft cone per joint is the only angle limit; the skinned body (its
 * horizontal rings, each riding its slice bone) and the floor push particles out with friction.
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
    /** Real gravity in model units (16 a block) per second squared. */
    static final float GRAVITY = 9.81f * 16;
    /** Share of a soft-cone excess turned back each substep. */
    static final float CONE_RETURN = .6f;
    /** Hair slides over the cheek: static and kinetic friction against the body. */
    static final float BODY_STATIC = .3f, BODY_KINETIC = .2f;
    /** Bending damping per substep never removes more than this share of the relative velocity. */
    static final float DAMP_CAP = .95f;
    /**
     * Per-chain behaviour. Arrays run over the particles after the root (index 0 is the first particle below the root pivot); a
     * shorter array repeats its last value. hz: bending frequency of the joint above the particle; zeta: its damping ratio; cone:
     * degrees the segment may leave the authored bend before it is turned back softly; hold: first-order pull toward the authored
     * place per substep (moves the previous position too, so it stores no energy); drag: air drag per second; sideBend: how much
     * stiffer bending toward the body's sideways axis is (a flat thick lock is stiff edgewise); curl: forward and inward degrees
     * of built-in curvature on each joint from particle curlFrom down (the tuft); friction: static and kinetic floor friction.
     * <p>
     * The numbers are the heavy feel the user picked: joints damped past critical, almost no rebound. The angle of a joint
     * answers an acceleration of the body in proportion to 1 / its segment length, so a short tuft segment is stiffer than the
     * lock above it, never softer.
     */
    public record Profile(float[] hz, float[] zeta, float[] cone, float[] hold, float drag, float sideBend, float curlForward,
            float curlIn, int curlFrom, float staticFriction, float kineticFriction) {
        static float at(float[] values, int k) { return values[Math.min(k, values.length) - 1]; }
    }

    /** Reimu's thin tied sideburn: lock_1..4, the paper tube (particle 5), the black tuft below it (6, 7) with a small built-in hook. */
    public static final Profile SIDEBURN = new Profile(
            new float[]{10.2f, 6.8f, 5.1f, 3.8f, 3.4f, 6, 6}, new float[]{1.3f, 1.28f, 1.22f, 1.22f, 1.22f, 1.2f, 1.2f},
            new float[]{12, 25, 30, 35, 25, 40, 40}, new float[]{0, 0, .01f, .015f, .015f, .01f, 0},
            3, 1, 10, 8, 6, .7f, .5f);
    /** Patchouli's thick cheek lock: stiff, heavy, small swing, stiff edgewise, grips the floor and buckles forward. */
    public static final Profile CHEEK_LOCK = new Profile(
            new float[]{13.6f, 9.4f, 7.7f, 6, 5.1f, 4.3f, 7}, new float[]{1.3f, 1.3f, 1.3f, 1.3f, 1.3f, 1.28f, 1.28f},
            new float[]{8, 14, 18, 22, 26, 30, 35}, new float[]{0, .01f, .02f, .02f, .02f, .01f, 0},
            5, 3, 0, 0, 99, .85f, .7f);

    /** The profile of a form's lock chains, or null when the form has none. */
    public static Profile profile(String id) {
        return switch (id) {
            case "patchouli" -> CHEEK_LOCK;
            case "reimu", "reimu_face", "reimu_deibu" -> SIDEBURN;
            default -> null;
        };
    }

    /** One lock: bones root to tip, rest particles (pivots, then the end), particle radius and lowest height. */
    private record Chain(int[] bones, Vector3f[] rest, float[] radius, float[] floor, float[] allowance, float side) {}

    /** One horizontal ring of the rest body surface, riding the slice bone its vertices are skinned to. */
    private record Ring(int bone, float y, float cx, float cz, float[] radius) {
        static final int BINS = 36;
        float at(float angle) {
            float u = (float) ((angle + Math.PI) / (2 * Math.PI) * BINS - .5);
            int a = Math.floorMod((int) Math.floor(u), BINS);
            float s = u - (float) Math.floor(u);
            return radius[a] + (radius[(a + 1) % BINS] - radius[a]) * s;
        }
    }

    private final Profile profile;
    private final Chain[] chains;
    private final int root;
    private final Ring[] rings;
    // Per-step frame (sim space): sideways and forward axes of the root, inverse ring bone matrices.
    private final Vector3f axis = new Vector3f(), forward = new Vector3f();
    private final Matrix4f[] ringInverse;
    // Scratch.
    private final Vector3f a = new Vector3f(), b = new Vector3f(), d = new Vector3f(), u = new Vector3f(), n = new Vector3f(),
            seg = new Vector3f(), rootVelocity = new Vector3f(), start = new Vector3f();
    private final Quaternionf q = new Quaternionf();
    private final Matrix4f m = new Matrix4f();
    private final Vector3f[] authored, authoredBefore, drawn;
    /** Authored length of the segment above each particle at the current substep. */
    private final float[] span;

    private HairSim(Profile profile, Chain[] chains, int root, Ring[] rings) {
        this.profile = profile; this.chains = chains; this.root = root; this.rings = rings;
        ringInverse = new Matrix4f[rings.length];
        for (int i = 0; i < rings.length; i++) ringInverse[i] = new Matrix4f();
        int most = 0;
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
     * are hand_{side} → hand_{side}_lock_1..4 → hand_{side}_tip → hand_{side}_tip_2.. (the tuft bones, when the form has them),
     * the end being the far end of the lock on its centre line. The body is the rings of the rest body surface; a rest particle closer than its radius keeps that overlap
     * as its allowance (rest contact is not a collision).
     */
    public static HairSim of(String id, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var profile = profile(id);
        return profile == null ? null : of(id, profile, bones, rest, bindings, names, starts, counts);
    }

    static HairSim of(String id, Profile profile, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        int root = index(bones, "root");
        var rings = rings(rest, bindings, names, starts, counts);
        var chains = new ArrayList<Chain>();
        for (String side : new String[]{"left", "right"}) {
            String hand = "hand_" + side;
            if (index(bones, hand + "_lock_1") < 0) continue;
            var list = new ArrayList<Integer>();
            list.add(index(bones, hand));
            for (int k = 1; k <= 4; k++) list.add(index(bones, hand + "_lock_" + k));
            list.add(index(bones, hand + "_tip"));
            for (int k = 2; index(bones, hand + "_tip_" + k) >= 0; k++) list.add(index(bones, hand + "_tip_" + k));
            int[] chain = list.stream().mapToInt(Integer::intValue).toArray();
            int count = chain.length;
            for (int k = 0; k < count; k++) if (chain[k] < 0 || k > 0 && bones[chain[k]].parent != chain[k - 1])
                throw new IllegalArgumentException(id + ": broken hair chain " + side);
            var points = new Vector3f[count + 1];
            for (int k = 0; k < count; k++) points[k] = new Vector3f(bones[chain[k]].x, bones[chain[k]].y, bones[chain[k]].z);
            points[count] = lockEnd(points[count - 1], chain[count - 1], rest, bindings);
            var radius = new float[count + 1];
            var floor = new float[count + 1];
            var allowance = new float[count + 1];
            for (int k = 1; k <= count; k++) {
                radius[k] = radius(points[k - 1], points[k], chain[k - 1], rest, bindings);
                // Highest floor contact of the particle (see collide); never above its rest height (rest contact is not a collision).
                floor[k] = Math.min(k == count ? 0 : radius[k], points[k].y);
                allowance[k] = Math.max(0, -clearance(rings, points[k], radius[k]));
            }
            chains.add(new Chain(chain, points, radius, floor, allowance, Math.signum(points[0].x)));
        }
        return new HairSim(profile, chains.toArray(Chain[]::new), root, rings);
    }

    private static int index(Rig.Bone[] bones, String name) {
        for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i;
        return -1;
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

    /** Body rings: rest body-surface vertices grouped by height, each ring with its centre and radius by angle. */
    private static Ring[] rings(float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var byHeight = new HashMap<Integer, ArrayList<Integer>>();
        for (int p = 0; p < names.length; p++) if (LeashRing.bodySurface(names[p]))
            for (int v = starts[p]; v < starts[p] + counts[p]; v++) byHeight.computeIfAbsent(Math.round(rest[v * 8 + 1] * 100), key -> new ArrayList<>()).add(v);
        var rings = new ArrayList<Ring>();
        for (var entry : byHeight.entrySet()) {
            var ring = entry.getValue();
            if (ring.size() < 12) continue;
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            var votes = new HashMap<Integer, Integer>();
            for (int v : ring) {
                minX = Math.min(minX, rest[v * 8]); maxX = Math.max(maxX, rest[v * 8]);
                minZ = Math.min(minZ, rest[v * 8 + 2]); maxZ = Math.max(maxZ, rest[v * 8 + 2]);
                var w = bindings[v];
                votes.merge(w.weight() < .5f ? w.first() : w.second(), 1, Integer::sum);
            }
            float cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
            var radius = new float[Ring.BINS];
            Arrays.fill(radius, -1);
            for (int v : ring) {
                float dx = rest[v * 8] - cx, dz = rest[v * 8 + 2] - cz;
                int bin = Math.min(Ring.BINS - 1, (int) ((Math.atan2(dz, dx) + Math.PI) / (2 * Math.PI) * Ring.BINS));
                radius[bin] = Math.max(radius[bin], (float) Math.sqrt(dx * dx + dz * dz));
            }
            fill(radius);
            int bone = votes.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).orElseThrow().getKey();
            rings.add(new Ring(bone, entry.getKey() / 100f, cx, cz, radius));
        }
        rings.sort((x, y) -> Float.compare(x.y, y.y));
        return rings.size() < 2 ? new Ring[0] : rings.toArray(Ring[]::new);
    }

    /** Empty angle bins take the value interpolated between their nearest filled neighbours (round the ring). */
    private static void fill(float[] radius) {
        int bins = radius.length;
        var measured = radius.clone();
        for (int i = 0; i < bins; i++) if (measured[i] < 0) {
            int lo = 1, hi = 1;
            while (measured[Math.floorMod(i - lo, bins)] < 0) lo++;
            while (measured[(i + hi) % bins] < 0) hi++;
            float x = measured[Math.floorMod(i - lo, bins)], y = measured[(i + hi) % bins];
            radius[i] = x + (y - x) * lo / (lo + hi);
        }
    }

    /** Horizontal clearance of a rest particle of radius r from the rest body (negative inside). */
    private static float clearance(Ring[] rings, Vector3f p, float r) {
        for (int i = 0; i + 1 < rings.length; i++) {
            var lo = rings[i]; var hi = rings[i + 1];
            if (p.y < lo.y || p.y > hi.y) continue;
            float s = (p.y - lo.y) / (hi.y - lo.y);
            float cx = lo.cx + (hi.cx - lo.cx) * s, cz = lo.cz + (hi.cz - lo.cz) * s;
            float dx = p.x - cx, dz = p.z - cz;
            float angle = (float) Math.atan2(dz, dx);
            float body = lo.at(angle) + (hi.at(angle) - lo.at(angle)) * s;
            return (float) Math.sqrt(dx * dx + dz * dz) - body - r;
        }
        return Float.MAX_VALUE;
    }

    /** One entity's chain particles. */
    public static final class State {
        final Vector3f[][] pos, vel, x, target, last;
        boolean ready;
        float carry;
        private float size = 1;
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
            else for (int i = 0; i < chains.length; i++) for (int k = 0; k < chains[i].rest.length; k++) {
                delta.transformPosition(s.pos[i][k]); delta.transformPosition(s.last[i][k]); delta.transformDirection(s.vel[i][k]);
            }
        }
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
        for (int r = 0; r < rings.length; r++) ringInverse[r].set(world[rings[r].bone]).invert();
        for (int i = 0; i < chains.length; i++) {
            var t = s.target[i]; var l = s.last[i];
            int count = chains[i].rest.length;
            for (int step = 1; step <= steps; step++) {
                float share = step / (float) steps, previous = (step - 1) / (float) steps;
                for (int k = 0; k < count; k++) { authored[k].set(l[k]).lerp(t[k], share); authoredBefore[k].set(l[k]).lerp(t[k], previous); }
                for (int k = 1; k < count; k++) span[k] = l[k].distance(l[k - 1]) * (1 - share) + t[k].distance(t[k - 1]) * share;
                integrate(chains[i], s, i, h, world);
            }
            for (int k = 0; k < count; k++) l[k].set(t[k]);
        }
    }

    private void targets(Chain chain, Matrix4f[] world, Vector3f[] out) {
        out[0].set(chain.rest[0]); world[chain.bones[0]].transformPosition(out[0]);
        for (int k = 1; k < chain.rest.length; k++) { out[k].set(chain.rest[k]); world[chain.bones[k - 1]].transformPosition(out[k]); }
    }

    private void integrate(Chain chain, State s, int i, float h, Matrix4f[] world) {
        var p = profile; var A = authored;
        var pos = s.pos[i]; var vel = s.vel[i]; var x = s.x[i];
        int last = chain.rest.length - 1;
        float gravity = GRAVITY / s.size;
        // Radians a joint of 1 Hz turns through in one substep, at this body's tempo.
        float turn = (float) (2 * Math.PI * h / Math.sqrt(s.size));
        rootVelocity.set(A[0]).sub(authoredBefore[0]).div(h);
        x[0].set(A[0]); pos[0].set(A[0]); vel[0].set(rootVelocity);
        for (int k = 1; k <= last; k++) {
            vel[k].y -= h * gravity;
            vel[k].mul(1 - p.drag * h);
            x[k].set(pos[k]).fma(h, vel[k]);
        }
        for (int k = 1; k <= last; k++) {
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
            collide(chain, k, x[k], x[k - 1], pos[k], world);
            // Follow the leader: the authored length, exactly; only the child moves, so the root drives.
            u.set(x[k]).sub(x[k - 1]);
            float len = u.length();
            if (len > 1e-6f) x[k].set(x[k - 1]).fma(span[k] / len, u);
        }
        for (int k = 1; k <= last; k++) vel[k].set(x[k]).sub(pos[k]).div(h);
        // Bending damping: only the part of the velocity relative to the parent that bends the joint.
        for (int k = 1; k <= last; k++) {
            d.set(vel[k]).sub(vel[k - 1]);
            u.set(x[k]).sub(x[k - 1]).normalize();
            d.fma(-d.dot(u), u);
            vel[k].fma(-Math.min(DAMP_CAP, 2 * Profile.at(p.zeta, k) * Profile.at(p.hz, k) * turn), d);
        }
        for (int k = 1; k <= last; k++) pos[k].set(x[k]);
    }

    /**
     * Push a particle out of the floor and the body; the tangential move this substep meets friction. The hair around a joint
     * reaches below it by the lock's half thickness times how far its segment leans from upright (a lock hanging straight down
     * has only more hair under the joint, a lock lying down rests on its side); the end particle is the hair's end face and
     * comes down to the floor itself. So a lock that hangs a little low on a landing does not fold its tuft on air.
     */
    private void collide(Chain chain, int k, Vector3f point, Vector3f parent, Vector3f previous, Matrix4f[] world) {
        float floor = chain.floor[k];
        if (k < chain.rest.length - 1) {
            float sx = point.x - parent.x, sy = point.y - parent.y, sz = point.z - parent.z, flat = sx * sx + sz * sz;
            floor = Math.min(floor, chain.radius[k] * (float) Math.sqrt(flat / (flat + sy * sy)));
        }
        if (point.y < floor) {
            float depth = floor - point.y;
            point.y = floor;
            friction(point, previous, n.set(0, 1, 0), depth, profile.staticFriction, profile.kineticFriction);
        }
        for (int r = 0; r + 1 < rings.length; r++) {
            ringInverse[r].transformPosition(a.set(point));
            var lo = rings[r]; var hi = rings[r + 1];
            if (a.y < lo.y || a.y > hi.y) continue;
            float s = (a.y - lo.y) / (hi.y - lo.y);
            float cx = lo.cx + (hi.cx - lo.cx) * s, cz = lo.cz + (hi.cz - lo.cz) * s;
            float dx = a.x - cx, dz = a.z - cz, dist = (float) Math.sqrt(dx * dx + dz * dz);
            float angle = (float) Math.atan2(dz, dx);
            float need = lo.at(angle) + (hi.at(angle) - lo.at(angle)) * s + chain.radius[k] - chain.allowance[k];
            if (dist < need && dist > 1e-5f) {
                a.x = cx + dx / dist * need; a.z = cz + dz / dist * need;
                world[rings[r].bone].transformPosition(a);
                n.set(dx / dist, 0, dz / dist);
                world[rings[r].bone].transformDirection(n).normalize();
                float depth = a.distance(point);
                point.set(a);
                friction(point, previous, n, depth, BODY_STATIC, BODY_KINETIC);
            }
            return;
        }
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
    }
}

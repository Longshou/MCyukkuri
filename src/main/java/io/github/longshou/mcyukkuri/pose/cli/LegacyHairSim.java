package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.pose.LeashRing;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import java.util.ArrayList;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * PREVIEW ONLY (wp-hair-sim-preview): main's lock simulation before the new HairSim solver, kept verbatim so the hair-sim-preview
 * page can show the CURRENT column beside the new presets. Delete when the new solver lands.
 * <p>
 * Runtime follow-through of the hair locks that hang like hands (Reimu's tied sideburns, Patchouli's long cheek locks): a short
 * Verlet chain per lock whose points sit on the lock joints, the joints of the free tuft below the lock's tip joint (Reimu's black
 * tuft under the cuff, Patchouli's resting tuft under the tie; bones hand_{side}_tip_2..) and the lock end. The clip's posed chain is the target: the lock root
 * is pinned to it (the root drives), every point is pulled toward its posed place (strongly near the root, weakly at the tip) and
 * toward the posed bend relative to its simulated parent, gravity drapes it, the floor and the own body push it out, and segment
 * lengths stay exact. The solved points turn each chain bone about its posed pivot, so skinning, wall yield and every reader of the
 * bone matrices see the simulated lock. Shared by the game renderer and the offline preview; model units, model space (y = 0 is
 * the floor, -Z is forward).
 */
final class LegacyHairSim {
    /** Fixed integration step in seconds; a frame advances in whole steps and keeps the remainder. */
    public static final float STEP = 1/60f;
    /** Larger frame gaps (unseen, paused, teleported) restart from the posed lock instead of integrating a jump. */
    static final float RESTART_GAP = .5f, RESTART_MOVE = 24;
    private static final int ITERATIONS = 3;

    /**
     * Per-species lock behaviour. Arrays run over the lock points after the pinned root (lock_2, lock_3, lock_4, tip pivots); the
     * tuft values apply to every point below the tip joint (tuft joints and the lock end). follow: share of the gap to the posed point closed each step; bend: share of the gap to the posed bend about the simulated
     * parent; cap: most degrees a segment's direction may leave its posed direction (hair lags, it never wraps round the face);
     * damping: velocity loss per step; gravity: model units/s^2; lateral: kept share of sideways (body x) deviation from the pose;
     * curl: forward and inward degrees the tuft curls beyond the pose, shared evenly by its segments so it bends along its length; radius: hair half-thickness above the floor;
     * friction: horizontal velocity loss on the floor per step; slide: forward share of a floor push.
     */
    public record Profile(float[] follow, float[] bend, float[] cap, float tuftFollow, float tuftBend, float tuftCap,
            float damping, float gravity, float lateral, float curlForward, float curlIn, float radius, float friction, float slide) {
        float follow(int k) { return k <= 4 ? follow[k - 1] : tuftFollow; }
        float bend(int k) { return k <= 4 ? bend[k - 1] : tuftBend; }
        float cap(int k) { return k <= 4 ? cap[k - 1] : tuftCap; }
    }

    /** Reimu's thin tied sideburn: soft, wide follow-through, the black tuft below the cuff curls forward and in, under the cheek. */
    public static final Profile SIDEBURN = new Profile(
            new float[]{.25f, .10f, .05f, .035f}, new float[]{.6f, .30f, .22f, .55f}, new float[]{8, 20, 28, 32},
            .02f, .24f, 45, .12f, 150, 1, 36, 30, .3f, .55f, .45f);
    /** Patchouli's thick cheek lock: heavier and smaller swing, falls forward on the floor, never splays sideways. */
    public static final Profile CHEEK_LOCK = new Profile(
            new float[]{.20f, .09f, .05f, .035f}, new float[]{.55f, .4f, .35f, .33f}, new float[]{5, 12, 16, 20},
            .025f, .3f, 26, .14f, 150, .3f, 0, 0, .25f, .65f, .85f);

    /** The profile for a form, or null: only these forms carry the hand-like lock chains. */
    public static Profile profile(String id) {
        if (id.equals("patchouli")) return CHEEK_LOCK;
        if (id.equals("reimu") || id.equals("reimu_face") || id.equals("reimu_deibu")) return SIDEBURN;
        return null;
    }

    private record Chain(int[] bones, Vector3f[] rest, float[] floor, float side) {}

    private final Profile profile;
    private final Chain[] chains;
    private final int root;
    private final Vector3f center, radii;
    // Scratch.
    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), axis = new Vector3f(), forward = new Vector3f();
    private final Quaternionf q = new Quaternionf();
    private final Matrix4f inverse = new Matrix4f(), m = new Matrix4f();
    private final Vector3f[] lerped;

    private LegacyHairSim(Profile profile, Chain[] chains, int root, Vector3f center, Vector3f radii) {
        this.profile = profile; this.chains = chains; this.root = root; this.center = center; this.radii = radii;
        int most = 0;
        for (var chain : chains) most = Math.max(most, chain.rest.length);
        lerped = new Vector3f[most];
        for (int k = 0; k < most; k++) lerped[k] = new Vector3f();
    }

    /**
     * The lock simulation for a model, or null when the form has no simulated locks. Chains are hand_{side} → hand_{side}_lock_1..4
     * → hand_{side}_tip → hand_{side}_tip_2.. (the tuft bones, when the form has them); the lock end is the centre of the far end (along the line from the tip joint through the tip-bound vertices). The body is a rounded box
     * (superellipsoid) fitted to the rest body surface and shrunk until every rest lock point lies outside it.
     */
    public static LegacyHairSim of(String id, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        var profile = profile(id);
        if (profile == null) return null;
        int root = index(bones, "root");
        var chains = new ArrayList<Chain>();
        for (String side : new String[]{"left", "right"}) {
            int tip = index(bones, "hand_" + side + "_tip");
            if (tip < 0) continue;
            var list = new ArrayList<Integer>();
            for (int k = 1; k <= 4; k++) list.add(index(bones, "hand_" + side + "_lock_" + k));
            list.add(tip);
            for (int k = 2; index(bones, "hand_" + side + "_tip_" + k) >= 0; k++) list.add(index(bones, "hand_" + side + "_tip_" + k));
            int[] chain = list.stream().mapToInt(Integer::intValue).toArray();
            int n = chain.length;
            for (int k = 0; k < n; k++) if (chain[k] < 0 || k > 0 && bones[chain[k]].parent != chain[k - 1])
                throw new IllegalArgumentException(id + ": broken lock chain " + side);
            var points = new Vector3f[n + 1];
            for (int k = 0; k < n; k++) points[k] = new Vector3f(bones[chain[k]].x, bones[chain[k]].y, bones[chain[k]].z);
            points[n] = lockEnd(points[n - 1], chain[n - 1], rest, bindings);
            var floor = new float[n + 1];
            for (int k = 0; k <= n; k++) floor[k] = Math.min(profile.radius, points[k].y);
            chains.add(new Chain(chain, points, floor, Math.signum(points[0].x)));
        }
        if (chains.isEmpty()) return null;
        var min = new Vector3f(Float.MAX_VALUE);
        var max = new Vector3f(-Float.MAX_VALUE);
        for (int p = 0; p < names.length; p++) if (LeashRing.bodySurface(names[p]))
            for (int v = starts[p]; v < starts[p] + counts[p]; v++) {
                min.min(new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]));
                max.max(new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]));
            }
        var center = new Vector3f(min).add(max).mul(.5f);
        var radii = new Vector3f(max).sub(min).mul(.5f);
        float inside = Float.MAX_VALUE;
        for (var chain : chains) for (int k = 1; k < chain.rest.length; k++) inside = Math.min(inside, metric(chain.rest[k], center, radii));
        if (inside < 1.05f) radii.mul(inside / 1.05f);
        return new LegacyHairSim(profile, chains.toArray(Chain[]::new), root, center, radii);
    }

    private static int index(Rig.Bone[] bones, String name) {
        for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i;
        return -1;
    }

    private static Vector3f lockEnd(Vector3f joint, int tip, float[] rest, Skin.Binding[] bindings) {
        var points = new ArrayList<Vector3f>();
        var centre = new Vector3f();
        for (int v = 0; v < bindings.length; v++) {
            var w = bindings[v];
            if (!(w.first() == tip && w.weight() < .5f || w.second() == tip && w.weight() >= .5f)) continue;
            var p = new Vector3f(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]);
            points.add(p); centre.add(p);
        }
        var along = centre.div(points.size()).sub(joint).normalize();
        float reach = 0;
        for (var p : points) reach = Math.max(reach, new Vector3f(p).sub(joint).dot(along));
        // The centre of the far end of the lock (its last 0.4 units along the lock).
        var end = new Vector3f();
        int n = 0;
        for (var p : points) if (new Vector3f(p).sub(joint).dot(along) >= reach - .4f) { end.add(p); n++; }
        return end.div(n);
    }

    /** Superellipsoid (power 4) distance measure: below 1 is inside. */
    private static float metric(Vector3f p, Vector3f center, Vector3f radii) {
        float x = (p.x - center.x) / radii.x, y = (p.y - center.y) / radii.y, z = (p.z - center.z) / radii.z;
        return (float) Math.sqrt(Math.sqrt(x * x * x * x + y * y * y * y + z * z * z * z));
    }

    /** One entity's lock points. */
    public static final class State {
        final Vector3f[][] pos, prev, target, last;
        boolean ready;
        float carry;
        State(Chain[] chains) {
            pos = points(chains); prev = points(chains); target = points(chains); last = points(chains);
        }
        private static Vector3f[][] points(Chain[] chains) {
            var r = new Vector3f[chains.length][];
            for (int i = 0; i < r.length; i++) {
                r[i] = new Vector3f[chains[i].rest.length];
                for (int k = 0; k < r[i].length; k++) r[i][k] = new Vector3f();
            }
            return r;
        }
        /** Forget the motion: the next step starts at the posed lock. */
        public void reset() { ready = false; carry = 0; }
        /** Simulated lock end of a chain (0 left, 1 right when both exist), model units; for tests and checks. */
        public Vector3f end(int chain) { return new Vector3f(pos[chain][pos[chain].length - 1]); }
        public int points(int chain) { return pos[chain].length; }
        public Vector3f point(int chain, int k) { return new Vector3f(pos[chain][k]); }
    }

    public State state() { return new State(chains); }
    public int chains() { return chains.length; }

    /**
     * Advance a lock state by dt seconds toward the authored bone pose in world (model space, read only). delta maps points of the
     * previous call's model frame into this one when the body moved through the world (null: the frame did not move).
     */
    public void step(State s, Matrix4f[] world, float dt, Matrix4f delta) {
        for (int i = 0; i < chains.length; i++) targets(chains[i], world, s.target[i]);
        if (delta != null && s.ready) {
            if (Math.abs(delta.m30()) + Math.abs(delta.m31()) + Math.abs(delta.m32()) > RESTART_MOVE) s.ready = false;
            else for (int i = 0; i < chains.length; i++) for (int k = 0; k < s.pos[i].length; k++) {
                delta.transformPosition(s.pos[i][k]); delta.transformPosition(s.prev[i][k]); delta.transformPosition(s.last[i][k]);
            }
        }
        if (!s.ready || dt > RESTART_GAP || dt < 0) {
            for (int i = 0; i < chains.length; i++) for (int k = 0; k < s.pos[i].length; k++) {
                s.pos[i][k].set(s.target[i][k]); s.prev[i][k].set(s.target[i][k]); s.last[i][k].set(s.target[i][k]);
            }
            s.ready = true; s.carry = 0;
            return;
        }
        s.carry += dt;
        int steps = (int) (s.carry / STEP);
        s.carry -= steps * STEP;
        if (steps == 0) return;
        inverse.set(world[root]).invert();
        forward.set(0, 0, -1); world[root].transformDirection(forward).normalize();
        axis.set(1, 0, 0); world[root].transformDirection(axis).normalize();
        for (int i = 0; i < chains.length; i++) {
            var t = s.target[i]; var l = s.last[i];
            for (int n = 1; n <= steps; n++) {
                float share = n / (float) steps;
                for (int k = 0; k < t.length; k++) lerped[k].set(l[k]).lerp(t[k], share);
                integrate(chains[i], s.pos[i], s.prev[i], lerped);
            }
            for (int k = 0; k < t.length; k++) l[k].set(t[k]);
        }
    }

    private void targets(Chain chain, Matrix4f[] world, Vector3f[] out) {
        out[0].set(chain.rest[0]); world[chain.bones[0]].transformPosition(out[0]);
        for (int k = 1; k < chain.rest.length; k++) { out[k].set(chain.rest[k]); world[chain.bones[k - 1]].transformPosition(out[k]); }
    }

    private void integrate(Chain chain, Vector3f[] pos, Vector3f[] prev, Vector3f[] t) {
        var p = profile;
        int n = chain.rest.length;
        // The tuft segments (below the tip joint, point 4) share the curl.
        float curl = n > 5 ? 1f / (n - 5) : 0;
        pos[0].set(t[0]); prev[0].set(t[0]);
        float drop = p.gravity * STEP * STEP;
        for (int k = 1; k < n; k++) {
            a.set(pos[k]).sub(prev[k]).mul(1 - p.damping);
            prev[k].set(pos[k]);
            pos[k].add(a).sub(0, drop, 0);
            pos[k].lerp(t[k], p.follow(k));
        }
        // Posed bend about the simulated parent: the authored curvature travels down from the pinned root.
        for (int k = 1; k < n; k++) {
            b.set(t[k]).sub(t[k - 1]);
            if (k >= 2) {
                a.set(t[k - 1]).sub(t[k - 2]); c.set(pos[k - 1]).sub(pos[k - 2]);
                q.rotationTo(a, c); q.transform(b);
            }
            if (k >= 5 && (p.curlForward != 0 || p.curlIn != 0)) {
                q.identity().rotateAxis((float) Math.toRadians(p.curlForward * curl), axis.x, axis.y, axis.z)
                        .rotateAxis((float) Math.toRadians(p.curlIn * curl * chain.side), forward.x, forward.y, forward.z);
                q.transform(b);
            }
            b.add(pos[k - 1]);
            pos[k].lerp(b, p.bend(k));
        }
        if (p.lateral < 1) for (int k = 1; k < n; k++) {
            float d = a.set(pos[k]).sub(t[k]).dot(axis) * (1 - p.lateral);
            pos[k].fma(-d, axis);
        }
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            for (int k = 1; k < n; k++) {
                b.set(t[k]).sub(t[k - 1]);
                float length = b.length();
                a.set(pos[k]).sub(pos[k - 1]);
                float cap = (float) Math.toRadians(p.cap(k));
                if (a.angle(b) > cap) {
                    c.set(b).cross(a);
                    // Folded straight back on the pose: turn the capped amount forward (about the body's sideways axis).
                    if (c.lengthSquared() < 1e-6f * a.lengthSquared() * b.lengthSquared()) c.set(axis);
                    c.normalize(); q.rotationAxis(cap, c.x, c.y, c.z); a.set(b); q.transform(a);
                }
                float d = a.length();
                if (d > 1e-5f) pos[k].set(pos[k - 1]).fma(length / d, a);
            }
            for (int k = 1; k < n; k++) collide(chain, k, pos[k], prev[k]);
        }
    }

    private void collide(Chain chain, int k, Vector3f point, Vector3f previous) {
        float floor = chain.floor[k];
        if (point.y < floor) {
            float depth = floor - point.y;
            point.y = floor;
            // A lock pressed into the floor slides forward along it and loses its sideways swing.
            point.fma(depth * profile.slide, forward.x == 0 && forward.z == 0 ? forward : c.set(forward.x, 0, forward.z).normalize());
            previous.x += (point.x - previous.x) * profile.friction;
            previous.z += (point.z - previous.z) * profile.friction;
        }
        inverse.transformPosition(a.set(point));
        float inside = metric(a, center, radii);
        if (inside < 1) {
            a.sub(center).div(inside).add(center);
            m.set(inverse).invert().transformPosition(a);
            point.set(a);
        }
    }

    /** Turn each chain bone of the authored pose in world so the lock runs through the simulated points. */
    public void apply(State s, Matrix4f[] world) {
        if (!s.ready) return;
        for (int i = 0; i < chains.length; i++) {
            var chain = chains[i]; var t = s.target[i]; var pos = s.pos[i];
            targets(chain, world, t);
            // Each bone keeps its posed pivot on the simulated parent and turns its posed direction onto the simulated one.
            c.set(t[0]);
            for (int k = 0; k < chain.bones.length; k++) {
                a.set(t[k + 1]).sub(t[k]);
                b.set(pos[k + 1]).sub(k == 0 ? t[0] : pos[k]);
                q.rotationTo(a, b);
                var w = world[chain.bones[k]];
                var start = k == 0 ? t[0] : c;
                m.translation(start).rotate(q).translate(-t[k].x, -t[k].y, -t[k].z).mul(w);
                w.set(m);
                // The next bone starts at the end of this one as drawn (lengths are exact, so this is the simulated point).
                c.set(chain.rest[k + 1]); w.transformPosition(c);
            }
        }
    }
}

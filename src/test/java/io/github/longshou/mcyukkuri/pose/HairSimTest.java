package io.github.longshou.mcyukkuri.pose;

import io.github.longshou.mcyukkuri.motor.geom.Effort;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.BiFunction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The hair chain solver on small rigs shaped like the runtime models (a ringed body, Reimu's sideburn, Patchouli's cheek lock,
 * each with the real pivots, thickness and lock end): step response (overshoot, settle, root-first onset), impulse decay,
 * world motion, energy, frame-rate independence, determinism, exact lengths, rest, floor and tuft curl, and a tuft that turns
 * no more wildly than the lock above it. Targets are the light feel the user picked (near critical damping, a lock that answers quickly).
 */
class HairSimTest {
    static final int ROOT = 1, HAND = 2;
    /** Ring heights and half extents of the rounded body (x radius, z front, z back), as the runtime body surface. */
    static final float[][] RINGS = {{0, 3.8f, -3.7f, 4.1f}, {.7f, 5.3f, -4.5f, 5.1f}, {2, 6.1f, -4.83f, 5.75f}, {4, 6.4f, -4.83f, 5.9f},
            {6.4f, 6.2f, -4.83f, 5.7f}, {8, 5.5f, -4.6f, 5}, {9.2f, 3.9f, -3.4f, 3.7f}, {9.6f, 1.8f, -1.65f, 1.8f}};

    /**
     * A test character: id, chain bone names below the hand, their pivots, the hand pivot, the lock end and the lock's half
     * thickness (x, z). Four vertices ride each chain bone around the middle of its segment, four more the last bone at the
     * very end of the lock.
     */
    record Rig1(String id, String[] names, float[][] pivots, float[] hand, float[] end, float[] half) {}

    static final String[] TUFTED = {"hand_right_lock_1", "hand_right_lock_2", "hand_right_lock_3", "hand_right_lock_4", "hand_right_tip", "hand_right_tip_2"};
    static final Rig1 REIMU = new Rig1("reimu", TUFTED,
            new float[][]{{6.93f, 7.8f, -3.11f}, {6.93f, 6.55f, -3.29f}, {6.93f, 5.25f, -3.31f}, {6.93f, 4, -3.38f}, {6.93f, 1.75f, -3.52f}, {6.93f, 1.13f, -3.52f}},
            new float[]{6.93f, 9.33f, -3.15f}, new float[]{6.93f, .52f, -3.52f}, new float[]{.53f, .68f});
    static final Rig1 PATCHOULI = new Rig1("patchouli", TUFTED,
            new float[][]{{7.23f, 7.45f, -4.42f}, {7.79f, 5.5f, -4.89f}, {8.37f, 3.55f, -5.31f}, {8.69f, 1.9f, -5.62f}, {8.65f, .8f, -6.27f}, {8.75f, .39f, -7.18f}},
            new float[]{6.93f, 9.33f, -3.15f}, new float[]{8.9f, .05f, -7.6f}, new float[]{.8f, .8f});
    /** Reimu's lock on its fine joints (standards/yukkuri-library/drafts/reimu-locks/locks.py). */
    static final Rig1 FINE = new Rig1("reimu",
            new String[]{"hand_right_strand_1", "hand_right_strand_2", "hand_right_strand_3", "hand_right_strand_4", "hand_right_strand_5", "hand_right_strand_6", "hand_right_strand_7", "hand_right_strand_8", "hand_right_strand_9"},
            new float[][]{{6.90f, 7.75f, -3.36f}, {6.98f, 6.80f, -3.46f}, {6.98f, 6.15f, -3.50f}, {6.96f, 5.50f, -3.53f}, {6.94f, 4.85f, -3.55f}, {6.93f, 4.30f, -3.56f}, {6.93f, 2.18f, -3.56f}, {6.97f, 1.58f, -3.57f}, {7, .98f, -3.58f}},
            new float[]{6.93f, 9.33f, -3.15f}, new float[]{7.05f, .3f, -3.6f}, new float[]{.6f, .7f});
    static final Rig1[] RIGS = {REIMU, PATCHOULI, FINE};
    /**
     * Reimu's tuft as first rigged, with the profile it had: three joints in the 1.2 units under the cuff (segments 0.6, 0.4 and
     * 0.1 long on hair 1.1 wide) and the softest joints of the chain. The control of {@link #tuftTurnsNoFasterThanTheLock}.
     */
    static final Rig1 SHORT_TUFT = new Rig1("reimu",
            new String[]{"hand_right_lock_1", "hand_right_lock_2", "hand_right_lock_3", "hand_right_lock_4", "hand_right_tip", "hand_right_tip_2", "hand_right_tip_3"},
            new float[][]{{6.93f, 7.8f, -3.11f}, {6.93f, 6.55f, -3.29f}, {6.93f, 5.25f, -3.31f}, {6.93f, 4, -3.38f}, {6.93f, 1.75f, -3.52f}, {6.93f, 1.15f, -3.51f}, {6.93f, .75f, -3.51f}},
            new float[]{6.93f, 9.33f, -3.15f}, new float[]{6.93f, .649f, -3.51f}, new float[]{.53f, .68f});
    static final HairSim.Profile SOFT_TUFT = new HairSim.Profile(
            new float[]{10.2f, 6.8f, 5.1f, 3.8f, 3.4f, 2.55f, 2.04f, 1.785f}, new float[]{1.3f, 1.28f, 1.22f, 1.22f, 1.22f, 1.15f, 1.15f, 1.15f},
            new float[]{12, 25, 30, 35, 25, 55, 55, 60}, new float[]{0, 0, .01f, .015f, .015f, .01f, 0, 0},
            3, 1, 10, 8, 6, .7f, .5f, 0);

    static Rig.Bone[] bones(Rig1 r) {
        var b = new Rig.Bone[3 + r.names.length];
        b[0] = new Rig.Bone("world_motion", -1, 0, 0, 0);
        b[1] = new Rig.Bone("root", 0, 0, 0, 0);
        b[2] = new Rig.Bone("hand_right", 1, r.hand[0], r.hand[1], r.hand[2]);
        for (int k = 0; k < r.names.length; k++) b[3 + k] = new Rig.Bone(r.names[k], 2 + k, r.pivots[k][0], r.pivots[k][1], r.pivots[k][2]);
        return b;
    }

    static HairSim sim(Rig1 r) { return sim(r, r == FINE ? HairSim.FINE_SIDEBURN : HairSim.profile(r.id)); }

    /** The rig's rest vertices: the ringed body skinned to the root (24 vertices a ring), then the lock on its chain bones (owner = bone). */
    record Mesh(ArrayList<float[]> points, ArrayList<Integer> owner, int body) {}

    static Mesh mesh(Rig1 r) {
        var points = new ArrayList<float[]>();
        var owner = new ArrayList<Integer>();
        for (var ring : RINGS) for (int i = 0; i < 24; i++) {
            double t = 2 * Math.PI * i / 24;
            float cz = (ring[2] + ring[3]) / 2, rz = (ring[3] - ring[2]) / 2;
            points.add(new float[]{(float) (ring[1] * Math.cos(t)), ring[0], (float) (cz + rz * Math.sin(t))});
            owner.add(ROOT);
        }
        int body = points.size();
        for (int k = 0; k <= r.names.length; k++) {
            float[] from = k == 0 ? r.hand : r.pivots[k - 1], to = k == r.names.length ? r.end : r.pivots[k];
            for (int corner = 0; corner < (k == r.names.length ? 8 : 4); corner++) {
                float along = corner < 4 ? .5f : 1, sx = corner >= 4 ? 0 : (corner & 1) == 0 ? -1 : 1, sz = corner >= 4 ? 0 : (corner & 2) == 0 ? -1 : 1;
                points.add(new float[]{from[0] + (to[0] - from[0]) * along + sx * r.half[0], from[1] + (to[1] - from[1]) * along,
                        from[2] + (to[2] - from[2]) * along + sz * r.half[1]});
                owner.add(HAND + k);
            }
        }
        return new Mesh(points, owner, body);
    }

    static HairSim sim(Rig1 r, HairSim.Profile profile) {
        var mesh = mesh(r);
        var points = mesh.points;
        var rest = new float[points.size() * 8];
        var bind = new Skin.Binding[points.size()];
        for (int i = 0; i < points.size(); i++) {
            System.arraycopy(points.get(i), 0, rest, i * 8, 3);
            bind[i] = new Skin.Binding(mesh.owner.get(i), mesh.owner.get(i), 0);
        }
        return HairSim.of(r.id, profile, bones(r), rest, bind, new String[]{"rounded_body_surface", "lock"},
                new int[]{0, mesh.body}, new int[]{mesh.body, points.size() - mesh.body});
    }

    /** World matrices of the rig with the hand rolled (degrees about Z), the body lifted and the whole frame moved. */
    static Matrix4f[] pose(Rig1 r, float handRoll, float lift, Matrix4f frame) {
        var bones = bones(r);
        var pose = Rig.values(bones.length);
        pose[ROOT][1] = lift;
        pose[HAND][5] = handRoll;
        var world = Rig.matrices(bones.length);
        new Compose(bones).world(pose, world, -1, 1, null);
        if (frame != null) for (var w : world) w.set(new Matrix4f(frame).mul(w));
        return world;
    }

    static Matrix4f[] pose(Rig1 r, float handRoll, float lift) { return pose(r, handRoll, lift, null); }

    /** Two seconds of rest from the posed lock. */
    static HairSim.State settle(HairSim sim, Rig1 r) {
        var s = sim.state();
        sim.step(s, pose(r, 0, 0), 0, null);
        for (int i = 0; i < 240; i++) sim.step(s, pose(r, 0, 0), 1/60f, null);
        return s;
    }

    /** End chord angle (degrees) about Z, from the hand pivot to the lock end, in the root frame (outward positive). */
    static float chord(HairSim.State s, Vector3f pivot) {
        var e = s.end(0).sub(pivot);
        return (float) Math.toDegrees(Math.atan2(e.x, -e.y));
    }

    record Response(float overshoot, float settle10, float settle2, float onset, int reversals, float drop, float[] series) {
        @Override public String toString() {
            return String.format("overshoot %.1f%% settle10 %.2fs settle2 %.2fs onset +%.3fs reversals %d drop %.2f", overshoot * 100,
                    settle10, settle2, onset, reversals, drop);
        }
    }

    /** Root roll 0 -> 30 deg over 0.05 s, then held 2 s, at 60 frames a second (coarse: in far-lock substeps). */
    static Response step(Rig1 r, boolean coarse) {
        var sim = sim(r);
        var s = settle(sim, r);
        var pivot = new Vector3f(r.hand[0], r.hand[1], r.hand[2]);
        float start = chord(s, pivot);
        int frames = 150;
        var series = new float[frames];
        var tipFree = sim.state();
        for (int i = 0; i < frames; i++) {
            float t = (i + 1) / 60f;
            sim.step(s, pose(r, 30 * Math.min(1, t / .05f), 0), 1/60f, null, coarse);
            series[i] = chord(s, pivot) - start;
        }
        // Final drape: the same held pose after a long settle.
        for (int i = 0; i < 600; i++) sim.step(s, pose(r, 30, 0), 1/60f, null, coarse);
        float fin = chord(s, pivot) - start;
        // Static drop: the held lock's end against the authored end at 30 degrees.
        sim.step(tipFree, pose(r, 30, 0), 0, null);
        float drop = tipFree.end(0).y - s.end(0).y;
        float peak = 0;
        for (float v : series) peak = Math.max(peak, v);
        float settle10 = 0, settle2 = 0, onset = -1;
        for (int i = 0; i < frames; i++) {
            float err = Math.abs(series[i] - fin) / fin;
            if (err > .1f) settle10 = (i + 1) / 60f;
            if (err > .02f) settle2 = (i + 1) / 60f;
            if (onset < 0 && series[i] >= fin / 2) onset = (i + 1) / 60f - .025f;
        }
        // Velocity reversals above 2% of the step, after the first rise.
        int reversals = 0, sign = 0;
        float anchor = series[0];
        for (int i = 1; i < frames; i++) {
            float delta = series[i] - anchor;
            if (Math.abs(delta) < .02f * fin) continue;
            int now = (int) Math.signum(delta);
            if (sign != 0 && now != sign) reversals++;
            sign = now; anchor = series[i];
        }
        return new Response(Math.max(0, peak - fin) / fin, settle10, settle2, onset, reversals, drop, series);
    }

    static void report(String name, Response response) { System.out.println("HairSim " + name + ": " + response); }

    @Test
    void stepResponseIsLight() {
        // The light feel: hardly any overshoot, no reversal, settled within 10% and 2% in time, the end crossing half the step
        // after the root (never before it), and a static drop that reads as weight without sagging like a rope.
        record Target(Rig1 rig, float settle10, float settle2, float onsetMax, float dropMin, float dropMax) {}
        for (var t : new Target[]{new Target(REIMU, .5f, .65f, .3f, .25f, .6f), new Target(PATCHOULI, .2f, .3f, .1f, .25f, .6f), new Target(FINE, .5f, .65f, .3f, .25f, 1.2f)}) {
            var r = step(t.rig, false);
            report(t.rig.id, r);
            String at = t.rig.id + ": " + r;
            assertTrue(r.overshoot <= .03f && r.reversals == 0, at);
            assertTrue(r.settle10 <= t.settle10 && r.settle2 <= t.settle2, at);
            assertTrue(r.onset > 0 && r.onset <= t.onsetMax, at);
            assertTrue(r.drop >= t.dropMin && r.drop <= t.dropMax, at);
        }
    }

    @Test
    void farLocksKeepTheFeel() {
        // Coarse substeps (HairLod.Level.COARSE): still no rebound, settled within a quarter second of the full-detail lock.
        for (var rig : RIGS) {
            var fine = step(rig, false);
            var coarse = step(rig, true);
            report(rig.id + " coarse", coarse);
            String at = rig.id + " coarse: " + coarse + " fine: " + fine;
            assertTrue(coarse.overshoot <= .03f && coarse.reversals == 0, at);
            assertTrue(Math.abs(coarse.settle10 - fine.settle10) <= .25f && coarse.settle2 <= fine.settle2 + .25f, at);
        }
    }

    @Test
    void rootDrivesTheEndFollowsLate() {
        // While the root turns, the end lags it, and the joint below the root has covered more of its way than the end.
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = settle(sim, rig);
            var pivot = new Vector3f(rig.hand[0], rig.hand[1], rig.hand[2]);
            float start = chord(s, pivot);
            sim.step(s, pose(rig, 15, 0), 1/60f, null);
            sim.step(s, pose(rig, 30, 0), 1/60f, null);
            float moved = chord(s, pivot) - start;
            assertTrue(moved > -.05f && moved < 15, rig.id + " end lags the root: " + moved);
            var held = sim.state();
            sim.step(held, pose(rig, 30, 0), 0, null);
            var rest = sim.state();
            sim.step(rest, pose(rig, 0, 0), 0, null);
            float near = share(s.point(0, 1), rest.point(0, 1), held.point(0, 1));
            float far = share(s.end(0), rest.end(0), held.end(0));
            assertTrue(near > far, rig.id + " root first: near " + near + " far " + far);
        }
    }

    static float share(Vector3f now, Vector3f from, Vector3f to) {
        var span = new Vector3f(to).sub(from);
        return new Vector3f(now).sub(from).dot(span) / span.lengthSquared();
    }

    @Test
    void impulseDiesOut() {
        // Root snap 15 deg out and back in 0.15 s: 0.9 s later the end's peak-to-peak motion is under 10% of its peak swing (a
        // thick lock dragged on the floor may stay where friction holds it; that is not motion).
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = settle(sim, rig);
            var pivot = new Vector3f(rig.hand[0], rig.hand[1], rig.hand[2]);
            float start = chord(s, pivot), peak = 0, lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (int i = 1; i <= 120; i++) {
                float t = i / 60f;
                float roll = t < .075f ? 15 * t / .075f : t < .15f ? 15 * (.15f - t) / .075f : 0;
                sim.step(s, pose(rig, roll, 0), 1/60f, null);
                float a = chord(s, pivot) - start;
                peak = Math.max(peak, Math.abs(a));
                if (t > 1.05f) { lo = Math.min(lo, a); hi = Math.max(hi, a); }
            }
            assertTrue(hi - lo < .1f * peak, rig.id + ": late motion " + (hi - lo) + " of peak " + peak);
        }
    }

    /** The frame slides 0.5 block sideways in 0.2 s and stops: trail while moving, swing after the stop, reversals, last motion. */
    static float[] slide(Rig1 rig) {
        var sim = sim(rig);
        var s = settle(sim, rig);
        float shift = 8, trail = 0, swing = 0, anchor = 0, last = 0, still = 0;
        int sign = 0, reversals = 0;
        for (int i = 1; i <= 180; i++) {
            float t = i / 60f, along = shift * Math.min(1, t / .2f);
            var world = pose(rig, 0, 0, new Matrix4f().translation(along, 0, 0));
            sim.step(s, world, 1/60f, null);
            var held = sim.state();
            sim.step(held, world, 0, null);
            float lag = held.end(0).x - s.end(0).x;
            if (t <= .25f) { trail = Math.max(trail, lag); anchor = lag; }
            else {
                swing = Math.max(swing, -lag);
                float change = lag - anchor;
                if (Math.abs(change) > .02f * shift) { int now = (int) Math.signum(change); if (sign != 0 && now != sign) reversals++; sign = now; anchor = lag; }
            }
            if (t > 2.5f) still = Math.max(still, Math.abs(lag - last));
            last = lag;
        }
        return new float[]{trail, swing, reversals, still};
    }

    @Test
    void worldMotionTrailsSwingsOnceAndRests() {
        // The end trails the slide, swings past at most once when the body stops (within 15% of the slide), then rests.
        for (var rig : RIGS) {
            var r = slide(rig);
            String at = rig.id + " trail/swing/reversals/still " + Arrays.toString(r);
            System.out.println("HairSim slide " + at);
            assertTrue(r[0] > .2f && r[1] <= .15f * 8 && r[2] <= 1 && r[3] < .01f, at);
        }
    }

    /** The lock through a quarter turn as the game makes it (Effort#swing at 20 ticks a second, drawn between them): how far (degrees)
     *  its end trails the settled lock and how far it goes on past it. */
    static float[] quarterTurn(Rig1 rig) {
        var sim = sim(rig);
        var s = settle(sim, rig);
        var pivot = new Vector3f(rig.hand[0], rig.hand[1], rig.hand[2]);
        var still = s.end(0).sub(pivot);
        double yaw = 0, before = 0, spin = 0;
        float lag = 0, past = 0;
        var frame = new Matrix4f();
        for (int i = 0; i < 120; i++) {
            if (i % 3 == 0) { before = yaw; spin = Effort.swing(yaw, 90, 12, spin); yaw += spin; }
            var now = new Matrix4f().rotateY((float) Math.toRadians(before + (yaw - before) * (i % 3 + 1) / 3));
            sim.step(s, pose(rig, 0, 0), 1/60f, new Matrix4f(now).invert().mul(frame));
            frame = now;
            var end = s.end(0).sub(pivot);
            float off = (float) Math.toDegrees(end.angle(still));
            if (end.z > still.z) lag = Math.max(lag, off); else past = Math.max(past, off);
        }
        return new float[]{lag, past};
    }

    @Test
    void aTurnLeavesAHintOfSoftnessNotABounce() {
        // Feeling the whole turn, Reimu's lock trailed 8 degrees and flicked 5 past its line when the body stopped.
        for (var rig : new Rig1[]{REIMU, PATCHOULI}) {
            var r = quarterTurn(rig);
            System.out.println("HairSim quarter turn " + rig.id + " lag/past " + Arrays.toString(r));
            assertTrue(r[0] > 1 && r[0] < 5 && r[1] < 1.5f, rig.id + " " + Arrays.toString(r));
        }
    }

    @Test
    void theFineLockTrailsATurnFartherAndPassesItsLineLess() {
        float[] fine = quarterTurn(FINE), coarse = quarterTurn(REIMU);
        System.out.println("HairSim quarter turn fine lag/past " + Arrays.toString(fine));
        assertTrue(fine[0] > 1.5f * coarse[0] && fine[0] < 12 && fine[1] < 1.5f, Arrays.toString(fine) + " against " + Arrays.toString(coarse));
    }

    @Test
    void aSquashedBodyTurnsRoundWithoutAJolt() {
        // Read with its scale in it, the turn of the body jumped at 120 degrees and the lock flicked a third of a unit in one frame.
        for (var rig : RIGS) for (int way = -1; way <= 1; way += 2) {
            var sim = sim(rig);
            var s = sim.state();
            Vector3f last = null, step = null;
            float jolt = 0;
            for (int i = 0; i <= 120; i++) {
                var body = new Matrix4f().rotateY((float) Math.toRadians(way * 3 * i)).scale(1.02f, .97f, 1.02f);
                sim.step(s, pose(rig, 0, 0, body), i == 0 ? 0 : 1/60f, null);
                var end = new Matrix4f(body).invert().transformPosition(s.end(0));
                var moved = last == null ? null : new Vector3f(end).sub(last);
                if (i > 30) jolt = Math.max(jolt, moved.distance(step));
                last = end; step = moved;
            }
            System.out.println("HairSim jolt in a full turn " + rig.id + " " + jolt);
            assertTrue(jolt < .03f, rig.id + " turning " + way + ": " + jolt);
        }
    }

    @Test
    void freeSwingDiesDown() {
        // Released from 50 deg out with the root fixed: after the fastest moment each burst of speed is smaller than the last, and
        // it comes to rest.
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = sim.state();
            sim.step(s, pose(rig, 50, 0), 0, null);
            var speeds = new float[240];
            var before = s.end(0);
            for (int i = 0; i < speeds.length; i++) {
                sim.step(s, pose(rig, 0, 0), 1/60f, null);
                var end = s.end(0);
                speeds[i] = end.distance(before) * 60;
                before = end;
            }
            int fastest = 0;
            for (int i = 1; i < speeds.length; i++) if (speeds[i] > speeds[fastest]) fastest = i;
            float lastPeak = speeds[fastest];
            for (int i = fastest + 1; i + 1 < speeds.length; i++) if (speeds[i] > speeds[i - 1] && speeds[i] >= speeds[i + 1] && speeds[i] > .2f) {
                assertTrue(speeds[i] < lastPeak, rig.id + " speed burst " + speeds[i] + " after " + lastPeak + " at " + i);
                lastPeak = speeds[i];
            }
            assertTrue(speeds[speeds.length - 1] < .05f, rig.id + " rests: " + speeds[speeds.length - 1]);
        }
    }

    @Test
    void frameRateIndependent() {
        // The same one-second input at 20, 60 and 144 frames a second ends within 0.05 units (each from 2 s of settled rest).
        for (var rig : RIGS) {
            BiFunction<Float, HairSim, Vector3f> run = (fps, sim) -> {
                var s = settle(sim, rig);
                int frames = Math.round(fps);
                for (int i = 1; i <= frames; i++) {
                    float t = i / fps;
                    sim.step(s, pose(rig, 25 * (float) Math.sin(Math.PI * Math.min(1, t / .6f)), 0), 1 / fps, null);
                }
                for (int i = 0; i < 60; i++) sim.step(s, pose(rig, 0, 0), 1/60f, null);
                return s.end(0);
            };
            var a = run.apply(20f, sim(rig));
            var b = run.apply(60f, sim(rig));
            var c = run.apply(144f, sim(rig));
            assertTrue(a.distance(b) < .05f && b.distance(c) < .05f, rig.id + " " + a + " " + b + " " + c);
        }
    }

    @Test
    void deterministic() {
        for (var rig : RIGS) {
            var runs = new Vector3f[2];
            for (int n = 0; n < 2; n++) {
                var sim = sim(rig);
                var s = sim.state();
                sim.step(s, pose(rig, 0, 0), 0, null);
                for (int i = 1; i <= 200; i++) sim.step(s, pose(rig, 35 * (float) Math.sin(i * .07), -.8f * (float) Math.abs(Math.sin(i * .03))), i % 3 == 0 ? 1/50f : 1/70f, null);
                runs[n] = s.end(0);
            }
            assertEquals(runs[0], runs[1], rig.id);
        }
    }

    @Test
    void onlyLockFormsSimulate() {
        for (String id : new String[]{"reimu", "reimu_face", "reimu_deibu"}) assertSame(HairSim.SIDEBURN, HairSim.profile(id));
        assertSame(HairSim.CHEEK_LOCK, HairSim.profile("patchouli"));
        // Marisa's braid plays its clips; side hair without a lock chain is not simulated.
        for (String id : new String[]{"marisa", "reimu_sparse", "house_reimu", "alice"}) assertNull(HairSim.profile(id));
    }

    /** Largest turn (degrees a frame at 60 frames a second) of each chain segment while the body hops and darts sideways. */
    static float[] turns(Rig1 rig, HairSim.Profile profile) {
        var sim = sim(rig, profile);
        var s = settle(sim, rig);
        int points = s.points(0);
        var before = new Vector3f[points];
        var most = new float[points];
        for (int i = 0; i <= 150; i++) {
            float t = i / 60f;
            // Three hops of 3 units with a hard landing every 0.8 s, while the body darts 4 units side to side and back.
            float lift = 3 * (float) Math.abs(Math.sin(Math.PI * t / .8f));
            float side = 4 * (float) Math.abs(2 * (t / .4f - Math.floor(t / .4f + .5f)));
            sim.step(s, pose(rig, 0, lift, new Matrix4f().translation(side, 0, 0)), i == 0 ? 0 : 1/60f, null);
            for (int k = 1; k < points; k++) {
                var direction = s.point(0, k).sub(s.point(0, k - 1)).normalize();
                if (i > 0) most[k] = Math.max(most[k], (float) Math.toDegrees(direction.angle(before[k])));
                before[k] = direction;
            }
        }
        return most;
    }

    @Test
    void tuftTurnsNoFasterThanTheLock() {
        // Through hops and snaps the tuft under Reimu's cuff (segments 6 and 7) turns about as fast as the lock above it. The
        // tuft as first rigged (three short soft segments) twitched several times faster: that was the flicker at her lock end.
        var now = turns(REIMU, HairSim.SIDEBURN);
        var short3 = turns(SHORT_TUFT, SOFT_TUFT);
        System.out.println("HairSim turns reimu " + Arrays.toString(now) + " short soft tuft " + Arrays.toString(short3));
        float lock = 0;
        for (int k = 1; k <= 5; k++) lock = Math.max(lock, now[k]);
        float tuft = Math.max(now[6], now[7]), shortTuft = Math.max(short3[6], Math.max(short3[7], short3[8]));
        assertTrue(tuft <= 2 * lock, "tuft " + tuft + " deg/frame, lock " + lock);
        assertTrue(shortTuft > 3 * tuft, "the short soft tuft twitches: " + shortTuft + " against " + tuft);
    }

    @Test
    void restingLockKeepsItsShape() {
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = settle(sim, rig);
            var posed = sim.state();
            sim.step(posed, pose(rig, 0, 0), 0, null);
            // Reimu's tuft carries its small built-in hook; above it, and everywhere on Patchouli's lock, the rest holds.
            int upTo = rig == REIMU ? 5 : rig == FINE ? 7 : s.points(0) - 1;
            for (int k = 1; k <= upTo; k++) assertTrue(s.point(0, k).distance(posed.point(0, k)) < .15f, rig.id + " point " + k);
        }
    }

    @Test
    void lengthsStayExactWhenDrawn() {
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = settle(sim, rig);
            for (int i = 0; i < 15; i++) sim.step(s, pose(rig, 40, 0), 1/60f, null);
            var world = pose(rig, 40, 0);
            sim.apply(s, world);
            var bones = bones(rig);
            for (int k = 0; k + 1 < rig.names.length; k++) {
                var from = bones[3 + k]; var to = bones[4 + k];
                float drawn = world[3 + k].transformPosition(new Vector3f(from.x, from.y, from.z))
                        .distance(world[3 + k].transformPosition(new Vector3f(to.x, to.y, to.z)));
                assertEquals(new Vector3f(from.x, from.y, from.z).distance(to.x, to.y, to.z), drawn, 1e-3f);
                // Each drawn bone starts where its parent ends.
                var start = world[3 + k].transformPosition(new Vector3f(from.x, from.y, from.z));
                var parentEnd = world[2 + k].transformPosition(new Vector3f(from.x, from.y, from.z));
                assertTrue(start.distance(parentEnd) < 1e-3f);
            }
        }
    }

    /** A body squashed on a landing shortens its authored lock; the simulated lock has those lengths, so it is the drawn one. */
    @Test
    void squashedBodyShortensTheLock() {
        for (var rig : RIGS) {
            var sim = sim(rig);
            var s = settle(sim, rig);
            var bones = bones(rig);
            var pose = Rig.values(bones.length);
            pose[ROOT][7] = .85f;
            var world = Rig.matrices(bones.length);
            new Compose(bones).world(pose, world, -1, 1, null);
            for (int i = 0; i < 30; i++) sim.step(s, world, 1/60f, null);
            var posed = sim.state();
            sim.step(posed, world, 0, null);
            for (int k = 1; k < s.points(0); k++) {
                float authored = posed.point(0, k).distance(posed.point(0, k - 1));
                assertEquals(authored, s.point(0, k).distance(s.point(0, k - 1)), 1e-3f, rig.id + " segment " + k);
            }
            assertTrue(posed.point(0, 3).distance(posed.point(0, 2)) < .95f * settle(sim, rig).point(0, 3).distance(settle(sim, rig).point(0, 2)), rig.id + " lock shortened");
        }
    }

    @Test
    void floorHoldsTheLockAndTheReimuTuftCurls() {
        var sim = sim(REIMU);
        var s = settle(sim, REIMU);
        for (int i = 0; i < 180; i++) sim.step(s, pose(REIMU, 0, -.7f), 1/60f, null);
        // Every particle rests on or above the floor, and the tuft end, lowered 0.7 from 0.52 above it, has met it.
        for (int k = 1; k < s.points(0); k++) assertTrue(s.point(0, k).y > -.01f, "above floor " + k + ": " + s.point(0, k).y);
        assertTrue(s.end(0).y < .52f, "the tuft end rests on the floor: " + s.end(0).y);
        // The tuft lays into a curl over both of its joints (not a single hinge at the tube).
        float total = 0;
        for (int k = 6; k <= 7; k++) {
            var above = s.point(0, k - 1).sub(s.point(0, k - 2));
            var segment = s.point(0, k).sub(s.point(0, k - 1));
            float turn = (float) Math.toDegrees(above.angle(segment));
            System.out.println("HairSim floor curl segment " + k + ": " + turn);
            assertTrue(turn > 4 && turn < 70, "segment " + k + " turns " + turn);
            total += turn;
        }
        assertTrue(total > 25, "curl of " + total + " degrees");
    }

    @Test
    void lowLockBucklesForwardNotSideways() {
        // Patchouli lowered onto the floor: her lock end goes forward (-Z) and moves sideways by less than 0.3 units.
        var sim = sim(PATCHOULI);
        var s = settle(sim, PATCHOULI);
        var before = s.end(0);
        for (int i = 0; i < 180; i++) sim.step(s, pose(PATCHOULI, 0, -1.5f), 1/60f, null);
        var after = s.end(0);
        assertTrue(after.z < before.z - .1f, "forward " + before + " -> " + after);
        assertTrue(Math.abs(after.x - before.x) < .3f, "sideways " + before + " -> " + after);
        for (int k = 1; k < s.points(0); k++) assertTrue(s.point(0, k).y > -.01f, "above floor " + k);
    }

    @Test
    void theBellyCarriesTheLockClearOfTheFloor() {
        // The same crouch as above under a full belly: the head rides up on it, so the long lock goes down with the head, unbent
        // by a floor it does not reach.
        var sim = sim(PATCHOULI);
        var s = settle(sim, PATCHOULI);
        var before = s.end(0);
        sim.belly(s, Belly.of(PATCHOULI.id()), 1, 0);
        for (int i = 0; i < 180; i++) sim.step(s, pose(PATCHOULI, 0, -1.5f), 1/60f, null);
        var after = s.end(0);
        assertTrue(after.y < before.y - 1.4f, "hangs " + before + " -> " + after);
        assertTrue(Belly.of(PATCHOULI.id()).crown(1, 0, new Matrix4f()).transformPosition(new Vector3f(after)).y > .3f, "drawn clear of the floor " + after);
    }

    /** Deepest lock vertex of the drawn lock (its bones turned onto the simulated particles) inside the ringed body; 0 when none is. */
    static float sink(HairSim sim, HairSim.State s, Rig1 r, Matrix4f[] posed) {
        sim.apply(s, posed);
        var mesh = mesh(r);
        float deepest = 0;
        var p = new Vector3f();
        for (int i = mesh.body; i < mesh.points.size(); i++) {
            var v = mesh.points.get(i);
            posed[mesh.owner.get(i)].transformPosition(p.set(v[0], v[1], v[2]));
            deepest = Math.min(deepest, bodyClearance(p));
        }
        return -deepest;
    }

    @Test
    void bodyKeepsTheLockOutOfTheCheek() {
        // The lock rolled hard inward (toward the face): no vertex of the hair (its thickness, not the joints) goes into the body rings.
        var sim = sim(REIMU);
        var s = settle(sim, REIMU);
        float most = 0;
        for (int i = 0; i < 90; i++) {
            var posed = pose(REIMU, -40, 0);
            sim.step(s, posed, 1/60f, null);
            most = Math.max(most, sink(sim, s, REIMU, posed));
        }
        assertTrue(most < .05f, "hair vertex " + most + " inside the body");
    }

    /** Horizontal clearance of a point from the ringed body (the ellipses of RINGS, interpolated by height); negative inside. */
    static float bodyClearance(Vector3f p) {
        for (int i = 0; i + 1 < RINGS.length; i++) {
            var lo = RINGS[i]; var hi = RINGS[i + 1];
            if (p.y < lo[0] || p.y > hi[0]) continue;
            float s = (p.y - lo[0]) / (hi[0] - lo[0]);
            float rx = lo[1] + (hi[1] - lo[1]) * s, front = lo[2] + (hi[2] - lo[2]) * s, back = lo[3] + (hi[3] - lo[3]) * s;
            float cz = (front + back) / 2, rz = (back - front) / 2;
            double angle = Math.atan2(p.z - cz, p.x), r = 1 / Math.sqrt(Math.pow(Math.cos(angle) / rx, 2) + Math.pow(Math.sin(angle) / rz, 2));
            return (float) (Math.hypot(p.x, p.z - cz) - r);
        }
        return Float.MAX_VALUE;
    }

    @Test
    void smallBodiesSwingFaster() {
        // Half size: the same step settles sooner (frequencies scale by 1/sqrt(size)).
        var sim = sim(REIMU);
        float[] settle = new float[2];
        for (int n = 0; n < 2; n++) {
            var s = sim.state();
            s.size(n == 0 ? 1 : .5f);
            sim.step(s, pose(REIMU, 0, 0), 0, null);
            for (int i = 0; i < 240; i++) sim.step(s, pose(REIMU, 0, 0), 1/60f, null);
            var pivot = new Vector3f(REIMU.hand[0], REIMU.hand[1], REIMU.hand[2]);
            float start = chord(s, pivot);
            var series = new float[90];
            for (int i = 0; i < 90; i++) { sim.step(s, pose(REIMU, 30, 0), 1/60f, null); series[i] = chord(s, pivot) - start; }
            for (int i = 0; i < 600; i++) sim.step(s, pose(REIMU, 30, 0), 1/60f, null);
            float fin = chord(s, pivot) - start;
            for (int i = 0; i < 90; i++) if (Math.abs(series[i] - fin) > .1f * fin) settle[n] = (i + 1) / 60f;
        }
        assertTrue(settle[1] < settle[0], "adult " + settle[0] + " s, half size " + settle[1] + " s");
    }
}

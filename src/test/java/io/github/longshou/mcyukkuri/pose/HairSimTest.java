package io.github.longshou.mcyukkuri.pose;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The lock simulation on a small Reimu-like rig: root-driven follow-through, exact lengths, floor and swing limits. */
class HairSimTest {
    static final float[] JOINTS = {7.8f, 6.55f, 5.25f, 4.0f, 1.75f, 1.15f, .75f};
    static final String[] CHAIN = {"hand_right_lock_1", "hand_right_lock_2", "hand_right_lock_3", "hand_right_lock_4", "hand_right_tip", "hand_right_tip_2", "hand_right_tip_3"};
    static final int ROOT = 1, HAND = 2, TIP = 9;

    static Rig.Bone[] bones() {
        var b = new Rig.Bone[10];
        b[0] = new Rig.Bone("world_motion", -1, 0, 0, 0);
        b[1] = new Rig.Bone("root", 0, 0, 0, 0);
        b[2] = new Rig.Bone("hand_right", 1, 6.93f, 9.33f, -3.15f);
        for (int k = 0; k < 7; k++) b[3 + k] = new Rig.Bone(CHAIN[k], 2 + k, 6.93f, JOINTS[k], -3.3f);
        return b;
    }

    /** A body box (eight corners) and one lock end vertex on the tip bone. */
    static HairSim sim(String id) {
        float[][] points = new float[9][];
        int n = 0;
        for (float x : new float[]{-6.4f, 6.4f}) for (float y : new float[]{0, 9.6f}) for (float z : new float[]{-4.8f, 5.9f})
            points[n++] = new float[]{x, y, z};
        points[8] = new float[]{6.93f, .52f, -3.4f};
        var rest = new float[9 * 8];
        var bind = new Skin.Binding[9];
        for (int i = 0; i < 9; i++) {
            System.arraycopy(points[i], 0, rest, i * 8, 3);
            bind[i] = i < 8 ? new Skin.Binding(ROOT, ROOT, 0) : new Skin.Binding(TIP, TIP, 0);
        }
        return HairSim.of(id, bones(), rest, bind, new String[]{"rounded_body_surface", "lock_tip_1"}, new int[]{0, 8}, new int[]{8, 1});
    }

    static Matrix4f[] pose(float handRoll, float lift) {
        var bones = bones();
        var pose = Rig.values(bones.length);
        pose[ROOT][1] = lift;
        pose[HAND][5] = handRoll;
        var world = Rig.matrices(bones.length);
        new Compose(bones).world(pose, world, -1, 1, null, null);
        return world;
    }

    static Vector3f pivot(Matrix4f[] world, int bone) {
        var b = bones()[bone];
        return world[bone].transformPosition(new Vector3f(b.x, b.y, b.z));
    }

    static void run(HairSim sim, HairSim.State s, float seconds, float roll, float lift) {
        for (int i = 0; i < Math.round(seconds / HairSim.STEP); i++) sim.step(s, pose(roll, lift), HairSim.STEP, null);
    }

    @Test
    void onlyLockFormsSimulate() {
        assertNotNull(sim("reimu"));
        assertNotNull(sim("patchouli"));
        assertNull(sim("marisa"));
        assertNull(sim("myon"));
    }

    @Test
    void restingLockKeepsItsPoseAboveTheCuff() {
        var sim = sim("reimu");
        var s = sim.state();
        sim.step(s, pose(0, 0), 0, null);
        run(sim, s, 3, 0, 0);
        var world = pose(0, 0);
        for (int k = 1; k <= 4; k++) assertTrue(s.point(0, k).distance(pivot(world, 3 + k)) < .15f, "point " + k);
    }

    @Test
    void lengthsStayExactWhenDrawn() {
        var sim = sim("reimu");
        var s = sim.state();
        sim.step(s, pose(0, 0), 0, null);
        run(sim, s, .25f, 40, 0);
        var world = pose(40, 0);
        sim.apply(s, world);
        for (int k = 0; k < 6; k++) {
            var end = bones()[4 + k];
            float drawn = pivot(world, 3 + k).distance(world[3 + k].transformPosition(new Vector3f(end.x, end.y, end.z)));
            assertEquals(JOINTS[k] - JOINTS[k + 1], drawn, 1e-3f);
            // Each drawn bone starts where its parent ends.
            if (k > 0) assertTrue(pivot(world, 3 + k).distance(world[2 + k].transformPosition(new Vector3f(bones()[3 + k].x, bones()[3 + k].y, bones()[3 + k].z))) < 1e-3f);
        }
    }

    @Test
    void swingLagsAtTheTipAndSettles() {
        var sim = sim("reimu");
        var s = sim.state();
        sim.step(s, pose(0, 0), 0, null);
        run(sim, s, .1f, 35, 0);
        var target = sim.state();
        sim.step(target, pose(35, 0), 0, null);
        float tipLag = s.end(0).distance(target.end(0)), rootLag = s.point(0, 1).distance(target.point(0, 1));
        assertTrue(tipLag > .4f, "tip follows late: " + tipLag);
        assertTrue(rootLag < tipLag * .5f, "root drives: " + rootLag + " vs " + tipLag);
        run(sim, s, 3, 35, 0);
        var held = s.end(0);
        run(sim, s, .1f, 35, 0);
        assertTrue(s.end(0).distance(held) < .02f, "comes to rest");
        // At rest the swung-out lock drapes under gravity: lower than the pose, but close to it.
        for (int k = 1; k <= 4; k++) {
            assertTrue(s.point(0, k).distance(target.point(0, k)) < 1f, "near the pose " + k);
            assertTrue(s.point(0, k).y <= target.point(0, k).y + 1e-3f, "drapes " + k);
        }
    }

    @Test
    void floorHoldsTheLockAndPushesItForward() {
        var sim = sim("reimu");
        var s = sim.state();
        sim.step(s, pose(0, 0), 0, null);
        run(sim, s, 2, 0, -2.5f);
        for (int k = 1; k <= 7; k++) assertTrue(s.point(0, k).y > .29f, "above floor " + k + ": " + s.point(0, k).y);
        assertTrue(s.end(0).z < -3.6f, "lock end slid forward: " + s.end(0).z);
    }

    @Test
    void tuftBendsAlongItsLengthOnTheFloor() {
        var sim = sim("reimu");
        var s = sim.state();
        assertEquals(8, s.points(0), "lock joints, two tuft joints and the end");
        sim.step(s, pose(0, 0), 0, null);
        run(sim, s, 2, 0, -1f);
        // The tuft bends over several of its joints (one curl laid along the floor, not a single hinge at the cuff).
        int bending = 0;
        float total = 0;
        for (int k = 5; k <= 7; k++) {
            var above = s.point(0, k - 1).sub(s.point(0, k - 2));
            var segment = s.point(0, k).sub(s.point(0, k - 1));
            float turn = (float) Math.toDegrees(above.angle(segment));
            assertTrue(turn < 60, "segment " + k + " turns " + turn);
            if (turn > 4) bending++;
            total += turn;
        }
        assertTrue(bending >= 2 && total > 25, "curl over " + bending + " joints, " + total + " degrees");
        for (int k = 5; k <= 7; k++) assertTrue(s.point(0, k).y > .29f, "tuft above floor " + k);
    }

    @Test
    void fastSwingNeverWrapsPastTheCap() {
        var sim = sim("reimu");
        var s = sim.state();
        sim.step(s, pose(0, 0), 0, null);
        for (int i = 0; i < 120; i++) {
            float roll = (i / 6 % 2 == 0) ? 50 : -50;
            var world = pose(roll, 0);
            sim.step(s, world, HairSim.STEP, null);
            var target = sim.state();
            sim.step(target, world, 0, null);
            for (int k = 1; k <= 7; k++) {
                var simulated = s.point(0, k).sub(s.point(0, k - 1));
                var posed = target.point(0, k).sub(target.point(0, k - 1));
                assertTrue(Math.toDegrees(simulated.angle(posed)) <= HairSim.SIDEBURN.cap(k) + 25, "segment " + k);
            }
        }
    }
}

package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The fine joints of a lock bend where the bones that clips turn bend it, only rounder ({@link LockJoints}). */
class LockJointsTest {
    private static final float[] HANDLES = {9.33f, 7.8f, 6.55f, 5.25f, 4, 1.75f, 1.13f}, JOINTS = {7.75f, 6.8f, 6.15f, 5.5f, 4.85f, 4.3f, 2.18f, 1.58f, .98f};
    private static final int LAST = HANDLES.length + JOINTS.length - 1;

    private static Rig.Bone[] bones() {
        var bones = new Rig.Bone[LAST + 1];
        String[] names = {"hand_left", "hand_left_lock_1", "hand_left_lock_2", "hand_left_lock_3", "hand_left_lock_4", "hand_left_tip", "hand_left_tip_2"};
        for (int k = 0; k < names.length; k++) bones[k] = new Rig.Bone(names[k], k - 1, 0, HANDLES[k], 0);
        for (int k = 0; k < JOINTS.length; k++) bones[names.length + k] = new Rig.Bone("hand_left_strand_" + (k + 1), k == 0 ? 0 : names.length + k - 1, 0, JOINTS[k], 0);
        return bones;
    }

    @Test
    void aBendIsSharedOutAndEndsWhereItDid() {
        var bones = bones();
        float[][] bends = {{0, 0, 0, 0, 0, 0, 0}, {2, 8, 17, 22, 19, 9, 6}, {6, 0, 40, 0, 0, 0, 0}, {0, 20, -30, 20, 0, -25, 10}};
        for (var bend : bends) for (int axis = 3; axis <= 5; axis += 2) {
            var pose = Rig.values(bones.length);
            for (int k = 0; k < bend.length; k++) pose[k][axis] = bend[k];
            var world = Rig.matrices(bones.length);
            new Compose(bones).world(pose, world, -1, 1, null);
            var was = world[HANDLES.length - 1].transformPosition(new Vector3f(0, .3f, 0));
            var now = world[LAST].transformPosition(new Vector3f(0, .3f, 0));
            assertTrue(was.distance(now) < .35f, "the end moved " + was.distance(now));
            var turn = new Quaternionf().setFromNormalized(world[HANDLES.length - 1]).conjugate().mul(new Quaternionf().setFromNormalized(world[LAST]));
            assertEquals(1, Math.abs(turn.w), 1e-4f, "the end is turned as it was");
            float most = 0;
            for (float b : bend) most = Math.max(most, Math.abs(b));
            for (int k = HANDLES.length; k <= LAST; k++) assertTrue(Math.abs(pose[k][axis]) <= .8f * most + 1e-3f, "joint " + k + " alone bends " + pose[k][axis]);
        }
    }

    @Test
    void aLockWithoutFineJointsStaysAsItIs() {
        assertNull(LockJoints.of(java.util.Arrays.copyOf(bones(), HANDLES.length)));
        assertEquals(4, LockJoints.turnedBy(bones())[HANDLES.length + 5], "the tube's joint is turned by the tube's bone");
    }
}

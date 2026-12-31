package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The fine joints of a lock, {@code hand_{side}_strand_1..n}: they carry its hair and hang one under another below the hand bone. Clips, the
 * belly and the struggle go on turning the seven bones they know ({@code lock_1..4}, {@code tip}, {@code tip_2}), which carry nothing any
 * more; this is the one place that divides their curve over the fine joints. Each of the seven holds its whole turn in the middle of its piece
 * and passes evenly into the next one's from there to that one's middle, so a corner between two pieces becomes a bend over several joints
 * and the lock ends where it did.
 */
final class LockJoints {
    /** One lock: the bones that clips turn, the hand first; the fine joints; the handle above the middle of each joint's piece and the share of the next one there. */
    private record Lock(int[] handles, int[] joints, int[] above, float[] share) {}
    private final List<Lock> locks = new ArrayList<>();
    private final Quaternionf[] turned = new Quaternionf[16];
    private final Quaternionf before = new Quaternionf(), now = new Quaternionf(), step = new Quaternionf();
    private final Vector3f angles = new Vector3f();

    private LockJoints() { Arrays.setAll(turned, i -> new Quaternionf()); }

    /** The fine joints of this skeleton, or null without any. */
    static LockJoints of(Rig.Bone[] bones) {
        var found = new LockJoints();
        for (String hand : new String[]{"hand_left", "hand_right"}) {
            int[] joints = joints(bones, hand);
            if (joints.length == 0) continue;
            int[] handles = StruggleLimbs.chain(bones, hand);
            float[] at = middles(bones, handles), fine = middles(bones, joints);
            var above = new int[joints.length];
            var share = new float[joints.length];
            for (int j = 0; j < joints.length; j++) {
                int k = 0;
                while (k + 2 < at.length && at[k + 1] > fine[j]) k++;
                above[j] = k;
                share[j] = Math.clamp((at[k] - fine[j]) / (at[k] - at[k + 1]), 0, 1);
            }
            found.locks.add(new Lock(handles, joints, above, share));
        }
        return found.locks.isEmpty() ? null : found;
    }

    /** The fine joints under a hand bone from the head down, none for a lock without them. */
    static int[] joints(Rig.Bone[] bones, String hand) {
        var found = new ArrayList<Integer>();
        for (int k = 1, bone; (bone = Rig.index(bones, hand + "_strand_" + k)) >= 0; k++) found.add(bone);
        return found.stream().mapToInt(i -> i).toArray();
    }

    /** For every bone itself, for a fine joint the bone of the clips whose piece the middle of its own lies in. */
    static int[] turnedBy(Rig.Bone[] bones) {
        var by = new int[bones.length];
        Arrays.setAll(by, i -> i);
        var fine = of(bones);
        if (fine != null) for (var lock : fine.locks) for (int j = 0; j < lock.joints.length; j++)
            by[lock.joints[j]] = lock.handles[lock.above[j] + Math.round(lock.share[j])];
        return by;
    }

    /** The height of the middle of the piece below each bone at rest (a lock hangs down); the last piece is as long as the one above it. */
    private static float[] middles(Rig.Bone[] bones, int[] chain) {
        var middle = new float[chain.length];
        for (int k = 0; k < chain.length; k++) {
            float top = bones[chain[k]].y;
            middle[k] = k + 1 < chain.length ? (top + bones[chain[k + 1]].y) / 2 : top - (bones[chain[k - 1]].y - top) / 2;
        }
        return middle;
    }

    /** Writes the turns of the fine joints of a pose from those of the bones that clips turn. */
    void divide(float[][] pose) {
        for (var lock : locks) {
            for (int k = 0; k < lock.handles.length; k++) {
                var v = pose[lock.handles[k]];
                turned[k].rotationZYX(v[5] * Compose.DEGREES, v[4] * Compose.DEGREES, v[3] * Compose.DEGREES);
                if (k > 0) turned[k].premul(turned[k - 1]);
            }
            before.set(turned[0]);
            for (int j = 0; j < lock.joints.length; j++) {
                turned[lock.above[j]].slerp(turned[lock.above[j] + 1], lock.share[j], now);
                before.conjugate(step).mul(now).getEulerAnglesZYX(angles);
                var v = pose[lock.joints[j]];
                v[3] = angles.x / Compose.DEGREES; v[4] = angles.y / Compose.DEGREES; v[5] = angles.z / Compose.DEGREES;
                before.set(now);
            }
        }
    }
}

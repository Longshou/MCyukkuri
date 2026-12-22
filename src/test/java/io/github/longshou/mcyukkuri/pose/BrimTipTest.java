package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BrimTipTest {
    private static final float BRIM = 10, UNDER = 10.4f;
    private final float[] hat = plate(-BRIM, UNDER, -BRIM, BRIM, BRIM);
    private final BrimTip brim = BrimTip.of(hat, new int[]{0, 6});

    /** Two triangles: a level plate, x0,z0 to x1,z1 at height y. */
    private static float[] plate(float x0, float y, float z0, float x1, float z1) {
        float[][] corners = {{x0, z0}, {x1, z0}, {x1, z1}, {x0, z0}, {x1, z1}, {x0, z1}};
        var out = new float[6 * 8];
        for (int i = 0; i < 6; i++) { out[i * 8] = corners[i][0]; out[i * 8 + 1] = y; out[i * 8 + 2] = corners[i][1]; }
        return out;
    }
    private static float[] head(float top) { return BrimTip.crown(plate(-6, top, -6, 6, 6), new int[]{0, 6}); }
    private Vector2f tip(float[] head, float x, float z) { var tip = new Vector2f(); brim.meet(head, x, 0, z, 0, 1, tip); return tip; }

    /** The brim's underside at x,z after the tip, by the pose the game composes. */
    private float under(Vector2f tip, float x, float z) {
        var pose = new float[]{0, 0, 0, 0, 0, 0, 1, 1, 1};
        brim.apply(pose, pose.clone(), 1, tip);
        var turn = Compose.local(new Matrix4f(), new Rig.Bone("hat_follow", -1, 0, UNDER, 0), pose);
        return turn.transformPosition(new Vector3f(x, UNDER, z)).y;
    }

    @Test void theBrimComesToLieOnTheNeighboursHead() {
        for (float[] at : new float[][]{{13, 0}, {-13, 0}, {0, 13}, {0, -13}}) {
            var tip = tip(head(11.8f), at[0], at[1]);
            assertTrue(tip.x * at[0] + tip.y * at[1] > 0, "tips up on the neighbour's side");
            // The nearest edge of the head and the part of it deepest under the brim.
            for (float along : new float[]{7.5f, 9.5f}) {
                float x = Math.signum(at[0]) * along, z = Math.signum(at[1]) * along;
                assertTrue(under(tip, x, z) > 11.8f, "above the head at " + along + ": " + under(tip, x, z));
            }
        }
    }

    @Test void theTipGrowsSmoothlyAndLeavesOutWhatItCannotClear() {
        assertEquals(0, tip(head(9.5f), 13, 0).length(), "a lower head is under the brim already");
        assertEquals(0, tip(head(20), 13, 0).length(), "a hat cannot tip over somebody much taller");
        float last = tip(head(11.8f), 17, 0).length();
        assertEquals(0, last, 1e-6);
        for (float distance = 17; distance > 12; distance -= .05f) {
            float now = tip(head(11.8f), distance, 0).length();
            assertTrue(Math.abs(now - last) < 1.5f, "one step of a slow approach moved the hat " + (now - last) + " degrees");
            last = now;
        }
    }

    @Test void aClipThatMovesTheHatKeepsItsOwnPose() {
        var pose = new float[]{0, 6, 0, 0, 0, 20, 1, 1, 1};
        var kept = pose.clone();
        brim.apply(pose, new float[9], 1, new Vector2f(14, 0));
        assertArrayEquals(kept, pose);
    }
}

package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.client.capture.CaptureCameraMath;
import io.github.longshou.mcyukkuri.client.capture.CaptureCameraMath.Vec3d;
import org.junit.jupiter.api.Test;

class CaptureCameraMathTest {
    @Test
    void tripodPoseMatchesMinecraftYawPitchConvention() {
        double[] south = CaptureCameraMath.tripodPose(new Vec3d(0, 1, 0), new Vec3d(0, 1, 3));
        assertEquals(0.0, south[3], 1e-6);
        assertEquals(0.0, south[4], 1e-6);
        double[] northDown = CaptureCameraMath.tripodPose(new Vec3d(0, 2, 3), new Vec3d(0, 1, 0));
        assertEquals(180.0, Math.abs(northDown[3]), 1e-6);
        assertTrue(northDown[4] > 15.0 && northDown[4] < 25.0, "looking down yields positive pitch: " + northDown[4]);
        double[] east = CaptureCameraMath.tripodPose(new Vec3d(0, 1, 0), new Vec3d(3, 1, 0));
        assertEquals(-90.0, east[3], 1e-6);
    }

    @Test
    void tripodRankPrefersClearOverFoliageOrBodyOverSolid() {
        int clear = CaptureCameraMath.tripodRank(false, false, 0, 0, false);
        int grass1 = CaptureCameraMath.tripodRank(false, false, 1, 0, false);
        int grass4 = CaptureCameraMath.tripodRank(false, false, 4, 0, false);
        int bodyHit = CaptureCameraMath.tripodRank(false, false, 0, 1, false);
        int solid = CaptureCameraMath.tripodRank(false, true, 0, 0, false);
        int embedded = CaptureCameraMath.tripodRank(true, false, 0, 0, false);
        assertTrue(clear > grass1);
        assertTrue(grass1 > grass4);
        assertTrue(grass1 > bodyHit);
        assertTrue(bodyHit > solid);
        assertTrue(bodyHit > embedded);
    }

    @Test
    void bystanderPenaltyIgnoresEntitiesBehindCameraAndFlagsFrontPassersBy() {
        Vec3d from = new Vec3d(0, 1.0, 3.0);
        Vec3d to = new Vec3d(0, 0.4, 0.0);
        assertFalse(CaptureCameraMath.crowdsSightline(from, to, new Vec3d(0, 0.5, 5.0), 0.4),
                "passer-by behind camera must not trigger switch");
        assertFalse(CaptureCameraMath.crowdsSightline(from, to, new Vec3d(3.5, 0.5, 1.5), 0.4),
                "far bystander outside sightline must not trigger switch");
        assertTrue(CaptureCameraMath.crowdsSightline(from, to, new Vec3d(0.2, 0.5, 1.5), 0.4),
                "passer-by crossing sightline must be penalized");
        assertTrue(CaptureCameraMath.crowdsSightline(from, to, new Vec3d(0.9, 0.8, 2.2), 0.4),
                "passer-by close beside the lens cone must be penalized");
    }
}

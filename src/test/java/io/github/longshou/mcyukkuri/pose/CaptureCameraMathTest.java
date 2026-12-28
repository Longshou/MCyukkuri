package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.client.capture.CaptureCameraMath;
import io.github.longshou.mcyukkuri.client.capture.CaptureCameraMath.Vec3d;
import org.junit.jupiter.api.Test;

class CaptureCameraMathTest {
    @Test
    void choosesBroadsideWhereBothFacesLook() {
        // Actor at (0,0,0) and partner at (2,0,0) both angled slightly toward +Z (south).
        // yaw -70 faces (+0.94, +0.34), yaw +70 faces (-0.94, +0.34).
        var plan = CaptureCameraMath.pairCandidates(
                new Vec3d(0, 0, 0), 0.7, -70,
                new Vec3d(2, 0, 0), 0.7, 70,
                false);
        assertTrue(plan.candidates()[0].z() > 1.5, "primary candidate must stand on the +Z side both faces turn toward");
        assertTrue(plan.aim().x() > 0.7 && plan.aim().x() < 1.3, "aim stays centered between actor and counterpart");
        assertTrue(plan.candidates()[0].y() > plan.aim().y() + 0.4, "camera looks gently down past ground obstacles");
    }

    @Test
    void playerCounterpartWeightsYukkuriFace() {
        // Yukkuri at (0,0,0) faces +Z (yaw 0); player stands directly in front at (0, 0, 2.5) (Chen comforting player).
        var plan = CaptureCameraMath.pairCandidates(
                new Vec3d(0, 0, 0), 0.65, 0,
                new Vec3d(0, 0, 2.5), 1.8, 180,
                true);
        assertEquals(0.65 * 0.58, plan.aim().y(), 1e-6);
        Vec3d c = plan.candidates()[0];
        double dx = c.x(), dz = c.z();
        double norm = Math.hypot(dx, dz);
        double dotFront = dz / norm;
        assertTrue(dotFront > 0.6, "primary lens must stand in the front 3/4 face arc, not broadside/behind: dot=" + dotFront);
        assertTrue(c.horizDist(new Vec3d(0, 0, 0)) < 3.6, "camera stays close enough to read yukkuri face");
    }

    @Test
    void separatedCounterpartStaysCloseToActor() {
        var plan = CaptureCameraMath.pairCandidates(
                new Vec3d(0, 0, 0), 0.7, 0,
                new Vec3d(6, 0, 0), 0.7, 180,
                false);
        double dToActor = plan.candidates()[0].horizDist(new Vec3d(0, 0, 0));
        assertTrue(dToActor < 4.5, "separated counterpart must not pull camera far back into tiny specks: " + dToActor);
    }

    @Test
    void longRangeShoutKeepsActorClose() {
        var plan = CaptureCameraMath.pairCandidates(
                new Vec3d(0, 0, 0), 0.7, 0,
                new Vec3d(0, 0, 10), 0.7, 180,
                false);
        double dToActor = plan.candidates()[0].horizDist(new Vec3d(0, 0, 0));
        assertTrue(dToActor < 6.0, "long-range call keeps camera close enough to read actor face: " + dToActor);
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

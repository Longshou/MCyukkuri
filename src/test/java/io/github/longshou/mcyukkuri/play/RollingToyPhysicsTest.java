package io.github.longshou.mcyukkuri.play;

import io.github.longshou.mcyukkuri.play.RollingToyPhysics.SurfaceKind;
import io.github.longshou.mcyukkuri.play.RollingToyPhysics.ToyKind;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RollingToyPhysicsTest {
    private static double simulateRoll(double startSpeed, float friction, float speedFactor,
                                       SurfaceKind surface, ToyKind kind) {
        double v = startSpeed;
        double dist = 0;
        for (int t = 0; t < 400 && v > 0; t++) {
            dist += v;
            v = RollingToyPhysics.stepGroundSpeed(v, friction, speedFactor, surface, kind);
        }
        return dist;
    }

    @Test void iceRollsMuchFartherThanHardGrassAndSoftSurfaces() {
        double v0 = 0.25;
        double blueIce = simulateRoll(v0, 0.989f, 1.0f, SurfaceKind.ICE, ToyKind.YARN_BALL);
        double packedIce = simulateRoll(v0, 0.98f, 1.0f, SurfaceKind.ICE, ToyKind.YARN_BALL);
        double hard = simulateRoll(v0, 0.6f, 1.0f, SurfaceKind.HARD, ToyKind.YARN_BALL);
        double grass = simulateRoll(v0, 0.6f, 1.0f, SurfaceKind.GRASS, ToyKind.YARN_BALL);
        double sand = simulateRoll(v0, 0.6f, 1.0f, SurfaceKind.SOFT, ToyKind.YARN_BALL);
        double soulSand = simulateRoll(v0, 0.6f, 0.4f, SurfaceKind.SOFT, ToyKind.YARN_BALL);

        assertTrue(blueIce > packedIce, "blue ice should outroll packed ice");
        assertTrue(packedIce > hard * 2.0, "ice should roll more than twice as far as hard stone");
        assertTrue(hard > grass * 1.4, "hard stone should roll noticeably farther than grass");
        assertTrue(grass > sand * 1.5, "grass should roll farther than soft sand");
        assertTrue(sand > soulSand, "vanilla speedFactor slows soul sand further");
        assertTrue(packedIce >= 7.0 && sand >= 0.7 && sand <= 1.5);
    }

    @Test void marbleRollsSlightlyFurtherOnSmoothSurfacesThanYarnBall() {
        double yarnHard = simulateRoll(0.25, 0.6f, 1.0f, SurfaceKind.HARD, ToyKind.YARN_BALL);
        double marbleHard = simulateRoll(0.25, 0.6f, 1.0f, SurfaceKind.HARD, ToyKind.GLASS_MARBLE);
        assertTrue(marbleHard > yarnHard);
    }

    @Test void wallHitStopsBlockedAxisCleanlyWithoutBouncingBack() {
        var headOn = RollingToyPhysics.resolveWallHit(0.28, 0.0, true, false);
        assertEquals(0.0, headOn.x(), 1e-9);
        assertEquals(0.0, headOn.z(), 1e-9);

        var oblique = RollingToyPhysics.resolveWallHit(0.20, 0.20, true, false);
        assertEquals(0.0, oblique.x(), 1e-9);
        assertTrue(oblique.z() > 0 && oblique.z() < 0.20);
    }

    @Test void bodyContactSeparatesAndBlocksPassThrough() {
        // Ball approaching a body box [0..1, 0..1] from the left at x=-0.10 (radius 0.20 -> overlap 0.10).
        var hit = RollingToyPhysics.bodyContact(-0.10, 0.5, 0.20, 0.25, 0.0, 0.0, 1.0, 0.0, 1.0);
        assertNotNull(hit);
        assertTrue(hit.impacted());
        assertEquals(-1.0, hit.nx(), 1e-9);
        assertEquals(0.0, hit.nz(), 1e-9);
        assertEquals(0.10, hit.penetration(), 1e-9);
        assertEquals(0.0, hit.vx(), 1e-9);

        // Ball cleanly outside the box has no contact.
        assertNull(RollingToyPhysics.bodyContact(-0.30, 0.5, 0.20, 0.25, 0.0, 0.0, 1.0, 0.0, 1.0));
    }

    @Test void ballCollisionSeparatesAndTransfersMomentum() {
        var hit = RollingToyPhysics.collideBalls(0.0, 0.0, 0.20, 0.25, 0.0, 0.30, 0.0, 0.20, 0.0, 0.0);
        assertNotNull(hit);
        assertTrue(hit.sepX() > 0.05);
        assertTrue(hit.bx() > 0.15, "stationary ball receives forward velocity");
        assertTrue(hit.ax() < 0.10, "incoming ball slows down");
    }

    @Test void pushSpeedsAndSubstepsScaleSensibly() {
        double child = RollingToyPhysics.yukkuriPushSpeed(0.09, 0.9, 0.65, ToyKind.YARN_BALL);
        double adult = RollingToyPhysics.yukkuriPushSpeed(0.12, 1.0, 1.0, ToyKind.YARN_BALL);
        assertTrue(adult > child && child >= 0.13 && adult <= 0.34);
        assertTrue(RollingToyPhysics.substeps(0.35, 0.0, ToyKind.GLASS_MARBLE.radius()) >= 4);
        assertEquals(1, RollingToyPhysics.substeps(0.0, 0.0, ToyKind.YARN_BALL.radius()));
    }
}

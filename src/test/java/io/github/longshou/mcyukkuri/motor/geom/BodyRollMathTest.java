package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class BodyRollMathTest {

    @Test
    void headingYawMatchesMinecraftAxes() {
        assertEquals(0f, BodyRollMath.headingYaw(0, 1), 1e-4f);       // +Z = south (0)
        assertEquals(90f, BodyRollMath.headingYaw(-1, 0), 1e-4f);     // -X = west (+90)
        assertEquals(-90f, BodyRollMath.headingYaw(1, 0), 1e-4f);     // +X = east (-90)
        assertEquals(180f, Math.abs(BodyRollMath.headingYaw(0, -1)), 1e-4f); // -Z = north (180)
        assertEquals(0f, BodyRollMath.headingYaw(0, 0), 1e-4f);
    }

    @Test
    void rollAxisSignPitchesTopTowardTravelDirection() {
        // Model local frame: face = (0, 0, -6), back = (0, 0, +6), right = (+6, 0, 0), left = (-6, 0, 0), top = (0, +10, 0).
        // 1) Rolling FORWARD (relYaw = 0, heading == bodyYaw): nose dips down toward floor, back lifts up.
        assertEquals(-6f, BodyRollMath.rotatedY(0, 0, -6, 90f, 0f), 1e-4f);
        assertEquals(6f, BodyRollMath.rotatedY(0, 0, 6, 90f, 0f), 1e-4f);

        // 2) Rolling RIGHT (relYaw = +90): right cheek (+6, 0, 0) touches floor (-6), left cheek (-6, 0, 0) points up (+6).
        assertEquals(-6f, BodyRollMath.rotatedY(6, 0, 0, 90f, 90f), 1e-4f);
        assertEquals(6f, BodyRollMath.rotatedY(-6, 0, 0, 90f, 90f), 1e-4f);

        // 3) Rolling LEFT (relYaw = -90): left cheek (-6, 0, 0) touches floor (-6), right cheek points up (+6).
        assertEquals(-6f, BodyRollMath.rotatedY(-6, 0, 0, 90f, -90f), 1e-4f);
        assertEquals(6f, BodyRollMath.rotatedY(6, 0, 0, 90f, -90f), 1e-4f);

        // 4) Rolling BACKWARD (relYaw = 180): back (0, 0, +6) touches floor (-6), face (0, 0, -6) points up (+6).
        assertEquals(-6f, BodyRollMath.rotatedY(0, 0, 6, 90f, 180f), 1e-4f);
        assertEquals(6f, BodyRollMath.rotatedY(0, 0, -6, 90f, 180f), 1e-4f);

        // 5) Upside-down (180 deg) puts top (0, +10, 0) at -10 regardless of relYaw.
        for (float relYaw : new float[]{-135f, -90f, 0f, 45f, 90f, 180f}) {
            assertEquals(-10f, BodyRollMath.rotatedY(0, 10, 0, 180f, relYaw), 1e-4f);
        }
    }

    @Test
    void rollLiftKeepsLowestVertexAboveFloorAcrossAllAnglesAndHeadings() {
        // Representative bun box: x in [-5, 5], y in [0, 9], z in [-5, 5] model units (16 units/block).
        float[][] corners = {
                {-5, 0, -5}, {5, 0, -5}, {-5, 0, 5}, {5, 0, 5},
                {-5, 9, -5}, {5, 9, -5}, {-5, 9, 5}, {5, 9, 5}
        };
        for (float relYaw : new float[]{-150f, -90f, -35f, 0f, 35f, 90f, 180f}) {
            // Upright multiples of 360 produce zero pop lift.
            assertEquals(0f, BodyRollMath.rollLift(0f, 0f), 1e-6f);
            assertEquals(0f, BodyRollMath.rollLift(0f, 360f), 1e-6f);
            assertEquals(0f, BodyRollMath.rollLift(0f, 720f), 1e-6f);
            for (int deg = 10; deg < 360; deg += 15) {
                float minY = Float.MAX_VALUE;
                for (float[] c : corners) {
                    minY = Math.min(minY, BodyRollMath.rotatedY(c[0], c[1], c[2], deg, relYaw));
                }
                float lift = BodyRollMath.rollLift(minY, deg);
                float grounded = lift + minY / 16f;
                assertTrue(grounded >= 0f, "sank into floor at deg=" + deg + " relYaw=" + relYaw + " grounded=" + grounded);
                assertTrue(grounded <= 0.007f, "floated too high at deg=" + deg + " relYaw=" + relYaw + " grounded=" + grounded);
            }
        }
    }

    @Test
    void angularIntegrationAndNearestUprightTarget() {
        // One full circumference rolls exactly 360 degrees.
        double diameter = 0.62;
        assertEquals(360f, BodyRollMath.groundRollDelta(Math.PI * diameter, diameter), 1e-3f);
        assertEquals(0f, BodyRollMath.groundRollDelta(0, diameter), 1e-6f);
        // Knock-tumble spin stays readable (no buzzsaw over-spin even on strong swats of small juveniles).
        assertTrue(BodyRollMath.airSpinRate(1.2, 0.35) <= 26f);
        assertTrue(BodyRollMath.tumbleGroundRollDelta(1.0, 0.35) <= 34f);

        // Stopped/slow angles pick shortest upright multiple.
        assertEquals(0f, BodyRollMath.nearestUprightTarget(140f, 0f), 1e-4f);
        assertEquals(360f, BodyRollMath.nearestUprightTarget(210f, 0f), 1e-4f);
        assertEquals(720f, BodyRollMath.nearestUprightTarget(710f, 0f), 1e-4f);

        // Carrying forward momentum past 120 deg completes the turn forward rather than reversing.
        assertEquals(360f, BodyRollMath.nearestUprightTarget(150f, 15f), 1e-4f);
        assertEquals(0f, BodyRollMath.nearestUprightTarget(90f, 15f), 1e-4f);
    }

    @Test
    void settleCurveIsContinuousWithZeroEndpointSnap() {
        float start = 140f, target = 360f;
        int ticks = BodyRollMath.settleDuration(start, target);
        assertTrue(ticks >= 8 && ticks <= 14);
        assertEquals(start, BodyRollMath.settleAngle(start, target, 0f), 1e-5f);
        assertEquals(target, BodyRollMath.settleAngle(start, target, 1f), 1e-5f);

        float prev = start;
        for (int i = 1; i <= ticks; i++) {
            float cur = BodyRollMath.settleAngle(start, target, (float) i / ticks);
            assertTrue(Math.abs(cur - prev) < 75f, "discontinuity at step " + i + ": " + prev + " -> " + cur);
            prev = cur;
        }
        assertEquals(target, prev, 1e-5f);
    }

    @Test
    void impactSquashBounceAndSpringConvergeToNeutral() {
        float sq = BodyRollMath.impactSquash(0.32);
        assertTrue(sq >= 0.76f && sq <= 0.90f);
        assertTrue(BodyRollMath.volumePreservingWidth(sq) > 1.0f);

        assertTrue(BodyRollMath.bounceUpSpeed(0.30, 0) > 0.08f);
        assertEquals(0f, BodyRollMath.bounceUpSpeed(0.30, 1), 1e-6f);
        assertEquals(0f, BodyRollMath.bounceUpSpeed(0.08, 0), 1e-6f);

        var step = new BodyRollMath.SquashStep(sq, -0.03f);
        for (int i = 0; i < 20; i++) {
            step = BodyRollMath.stepSquashSpring(step.squash(), step.velocity());
            assertTrue(step.squash() >= 0.74f && step.squash() <= 1.14f);
        }
        assertEquals(1.0f, step.squash(), 0.01f);
        assertEquals(0.0f, step.velocity(), 0.01f);
    }
}

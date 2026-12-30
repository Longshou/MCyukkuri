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
            // Flat poses (90° multiples) also drop the anti-z-fight clearance for a zero-pop hand-off to a grounded clip.
            assertEquals(0f, BodyRollMath.rollLift(0f, 90f), 1e-6f);
            assertEquals(0f, BodyRollMath.rollLift(0f, 270f), 1e-6f);
            assertEquals(0f, BodyRollMath.rollLift(0f, 450f), 1e-6f);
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

        // Effective diameter blends width and height; slope arc distance respects sign and ignores sudden teleports.
        assertEquals(0.64f, BodyRollMath.effectiveDiameter(0.75, 0.53), 1e-4f);
        assertEquals(0.5f, BodyRollMath.slopeArcDistance(0.3, -0.4), 1e-4f);
        assertEquals(-0.5f, BodyRollMath.slopeArcDistance(-0.3, -0.4), 1e-4f);
        assertEquals(0.2f, BodyRollMath.slopeArcDistance(0.2, -1.0), 1e-4f);
        assertEquals(-90f, BodyRollMath.signedGroundRollDelta(-Math.PI * 0.64 * 0.25, 0.64), 1e-3f);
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

    @Test
    void supineTargetIsTheQuartersTurnOntoTheBack() {
        assertEquals(90f, BodyRollMath.supineTarget(0f), 1e-4f);
        assertEquals(90f, BodyRollMath.supineTarget(90f), 1e-4f);
        assertEquals(450f, BodyRollMath.supineTarget(450f), 1e-4f);
        assertEquals(90f, BodyRollMath.supineTarget(89.99f), 1e-4f);
        assertEquals(450f, BodyRollMath.supineTarget(91f), 1e-4f);
    }

    @Test
    void knockSpinArrivesAtTheSupineAngleWithinTheAirTime() {
        for (int ticks = 4; ticks <= 12; ticks++) {
            float rate = BodyRollMath.knockSpinRate(90f, ticks);
            assertTrue(rate > 0f && rate <= 26f, "rate " + rate + " for " + ticks + " ticks");
            float angle = 0f, v = rate;
            for (int i = 0; i < ticks; i++) {
                angle += v;
                v = BodyRollMath.decayAirSpin(v);
            }
            assertEquals(90f, angle, 0.05f, "ticks " + ticks);
        }
        // A very short air time is capped at the readable spin ceiling instead of whipping round faster.
        assertEquals(26f, BodyRollMath.knockSpinRate(90f, 2), 1e-4f);
        assertEquals(0f, BodyRollMath.knockSpinRate(0f, 7), 1e-6f);
    }

    @Test
    void knockdownAttemptsSpanStatsAndStayBounded() {
        for (int i = 0; i <= 100; i++) {
            float roll = i / 100f;
            // Strong, healthy and rested: at most 2 attempts (one failed try at most).
            int strong = BodyRollMath.knockdownAttempts(roll, 1.5, 1.0, 1.0, 0.0, 0.0);
            assertTrue(strong >= 1 && strong <= 2, "strong roll " + roll + " -> " + strong);
            // Weak, hurt and tired: 3 to 5 attempts, never more than the hard bound.
            int weak = BodyRollMath.knockdownAttempts(roll, 1.0, 0.30, 0.20, 0.0, 0.0);
            assertTrue(weak >= 3 && weak <= BodyRollMath.KNOCKDOWN_MAX_ATTEMPTS, "weak roll " + roll + " -> " + weak);
            // Very low health still ends at the hard bound.
            int low = BodyRollMath.knockdownAttempts(roll, 1.0, 0.05, 0.0, 1.0, 1.0);
            assertTrue(low >= 1 && low <= BodyRollMath.KNOCKDOWN_MAX_ATTEMPTS, "low roll " + roll + " -> " + low);
        }
        // Timid / whiny temperament never lowers the count and can add one attempt.
        assertTrue(BodyRollMath.knockdownAttempts(0.75f, 1.0, 1.0, 1.0, 1.0, 1.0)
                >= BodyRollMath.knockdownAttempts(0.75f, 1.0, 1.0, 1.0, 0.0, 0.0));
        assertTrue(BodyRollMath.knockdownAttempts(0.9f, 1.0, 1.0, 1.0, 1.0, 1.0)
                > BodyRollMath.knockdownAttempts(0.9f, 1.0, 1.0, 1.0, 0.0, 0.0));
    }

    @Test
    void swatKnockdownRequiresClearSizeGap() {
        double adult = 0.72 * 0.72 * 0.74;
        double smallAdult = adult * Math.pow(0.80, 3);  // ratio ~1.95
        double teen = adult * Math.pow(0.72, 3);        // ratio ~2.68
        double child = adult * Math.pow(0.40, 3);       // ratio ~15.6
        double baby = adult * Math.pow(0.18, 3);        // ratio ~171.5
        double deibu = adult * Math.pow(1.50, 3);

        // Same-sized or close adults and larger targets are never knocked supine, even when badly hurt.
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(adult, adult, 1.0, 1.0, 1.0), 1e-9);
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(adult, adult, 1.0, 1.0, 0.05), 1e-9);
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(adult, smallAdult, 1.0, 1.0, 0.1), 1e-9);
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(adult, deibu, 1.0, 1.0, 0.1), 1e-9);

        // Much smaller prey (child, baby) are always knocked down.
        assertEquals(1.0, BodyRollMath.swatKnockdownChance(adult, child, 1.0, 1.0, 1.0), 1e-9);
        assertEquals(1.0, BodyRollMath.swatKnockdownChance(adult, baby, 1.0, 1.0, 1.0), 1e-9);

        // Intermediate size gap (e.g. adult vs older juvenile) falls smoothly inside (0, 1) and rises when wounded.
        double healthyTeen = BodyRollMath.swatKnockdownChance(adult, teen, 1.0, 1.0, 1.0);
        double hurtTeen = BodyRollMath.swatKnockdownChance(adult, teen, 1.0, 1.0, 0.2);
        assertTrue(healthyTeen > 0.0 && healthyTeen < 1.0, "teen chance " + healthyTeen);
        assertTrue(hurtTeen > healthyTeen && hurtTeen <= 1.0, "hurt " + hurtTeen + " <= healthy " + healthyTeen);

        // Invalid non-positive inputs safely return 0.
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(0.0, child, 1.0, 1.0, 1.0), 1e-9);
        assertEquals(0.0, BodyRollMath.swatKnockdownChance(adult, 0.0, 1.0, 1.0, 1.0), 1e-9);
    }

    @Test
    void centeredRollPivotKeepsBodyOverShadowWithoutAlteringGroundContact() {
        float cy = 4.8f / 16f; // standard rounded body vertical midpoint in blocks
        // Upright (0/360) cancels -cy identically; supine (90) yields 0 vertical shift so R*(0,cy,0) removes the +cy Z drift.
        assertEquals(cy, BodyRollMath.rollCenterY(cy, 0f), 1e-6f);
        assertEquals(cy, BodyRollMath.rollCenterY(cy, 360f), 1e-6f);
        assertEquals(0f, BodyRollMath.rollCenterY(cy, 90f), 1e-6f);
        assertEquals(-cy, BodyRollMath.rollCenterY(cy, 180f), 1e-6f);
        assertEquals(0f, BodyRollMath.rollCenterY(cy, 270f), 1e-6f);
        // For every angle and heading, rotatedY(0, cy, 0) equals rollCenterY(cy, deg), so Y ground clearance is unchanged.
        for (float relYaw : new float[]{-90f, 0f, 45f, 180f}) {
            for (int deg = 0; deg <= 360; deg += 30) {
                assertEquals(BodyRollMath.rollCenterY(cy, deg),
                        BodyRollMath.rotatedY(0f, cy, 0f, deg, relYaw), 1e-5f);
            }
        }
    }
}

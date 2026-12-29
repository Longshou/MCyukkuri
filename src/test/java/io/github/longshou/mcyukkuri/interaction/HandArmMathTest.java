package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class HandArmMathTest {
    private static double dist(HandArmMath.Vec a, HandArmMath.Vec b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Test void handCountFollowsBodyScaleAndPointIsAlwaysOneHand() {
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.HOLD, 0.145));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.SQUEEZE, 0.38));
        assertTrue(HandArmMath.twoHands(HandArmMath.Mode.HOLD, 0.42));
        assertTrue(HandArmMath.twoHands(HandArmMath.Mode.SQUEEZE, 1.0));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.POINT, 1.2));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.NONE, 1.0));
    }

    @Test void thirdPersonHandsTouchHeldBodyAcrossSizesPitchesAndCrouch() {
        double[][] sizes = {
                {0.10, 0.08, 0.07},
                {0.15, 0.12, 0.10},
                {0.27, 0.20, 0.18},
                {0.41, 0.31, 0.27},
                {0.42, 0.32, 0.28},
                {0.80, 0.27, 0.27}, // house adult
                {0.80, 0.60, 0.52}, // small wild adult
                {1.00, 0.75, 0.65}, // wild adult
                {1.20, 0.90, 0.78}, // large wild adult
                {1.50, 1.12, 0.95}, // deibu
        };
        float[] pitches = {-1.2f, -0.6f, 0f, 0.6f, 1.2f};
        for (var s : sizes) {
            double ws = s[0];
            float hw = (float) s[1] * 0.5f, hh = (float) s[2] * 0.5f;
            for (float pitch : pitches) {
                for (boolean leftMain : new boolean[]{false, true}) {
                    for (boolean crouching : new boolean[]{false, true}) {
                        var off = HandArmMath.heldBodyOffset(hw, hh, pitch, ws, leftMain, crouching);
                        assertTrue(off.forward() - hw >= HandArmMath.CHEST_FRONT + 0.039f,
                                "body must clear player chest for scale=" + ws + " pitch=" + pitch);
                        for (var mode : new HandArmMath.Mode[]{HandArmMath.Mode.HOLD, HandArmMath.Mode.SQUEEZE}) {
                            var tp = HandArmMath.thirdPerson(mode, ws, hw, hh, leftMain, crouching, 0f, pitch, 0f);
                            if (off.twoHands()) {
                                assertTrue(tp.right().active() && tp.left().active());
                                var cR = HandArmMath.heldContact(mode, hw, hh, pitch, ws, leftMain, crouching, true, 0f);
                                var cL = HandArmMath.heldContact(mode, hw, hh, pitch, ws, leftMain, crouching, false, 0f);
                                assertTrue(dist(HandArmMath.armTipThirdPerson(tp.right(), true, crouching), cR) <= 0.06,
                                        "right gap too large for scale=" + ws + " pitch=" + pitch);
                                assertTrue(dist(HandArmMath.armTipThirdPerson(tp.left(), false, crouching), cL) <= 0.06,
                                        "left gap too large for scale=" + ws + " pitch=" + pitch);
                            } else {
                                assertEquals(!leftMain, tp.right().active());
                                assertEquals(leftMain, tp.left().active());
                                boolean right = !leftMain;
                                var angles = right ? tp.right() : tp.left();
                                var c = HandArmMath.heldContact(mode, hw, hh, pitch, ws, leftMain, crouching, right, 0f);
                                assertTrue(dist(HandArmMath.armTipThirdPerson(angles, right, crouching), c) <= 0.06,
                                        "single-hand gap too large for scale=" + ws + " pitch=" + pitch);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test void thirdPersonPosesFollowMainArmYawAndPressInwardWhenSqueezed() {
        var none = HandArmMath.thirdPerson(HandArmMath.Mode.NONE, 1.0, 0.375f, 0.325f, false, false, 0f, 0f, 0f);
        assertFalse(none.right().active());
        assertFalse(none.left().active());

        var bigHold = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 1.0, 0.375f, 0.325f, false, false, 0f, 0f, 0f);
        var bigSqueeze = HandArmMath.thirdPerson(HandArmMath.Mode.SQUEEZE, 1.0, 0.375f, 0.325f, false, false, 0f, 0f, 0f);
        assertTrue(bigSqueeze.right().yRot() < bigHold.right().yRot(), "right arm presses further inward (-yRot)");
        assertTrue(bigSqueeze.left().yRot() > bigHold.left().yRot(), "left arm presses further inward (+yRot)");

        var turnedRight = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 0.2, 0.06f, 0.05f, false, false, 0.45f, 0f, 0f);
        var forward = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 0.2, 0.06f, 0.05f, false, false, 0f, 0f, 0f);
        assertTrue(turnedRight.right().yRot() > forward.right().yRot(), "arm tracks head yaw into torso space");

        var pointRight = HandArmMath.thirdPerson(HandArmMath.Mode.POINT, 1.0, 0f, 0f, false, false, 0.25f, 0.3f, 0f);
        assertTrue(pointRight.right().active());
        assertFalse(pointRight.left().active());
        assertEquals((float) (-Math.PI / 2) + 0.3f, pointRight.right().xRot(), 1e-5f);
        assertEquals(0.25f, pointRight.right().yRot(), 1e-5f);
    }

    @Test void firstPersonFovProjectionAndAimTipsMatch() {
        var cam = new HandArmMath.Vec(0.2f, -0.3f, -0.6f);
        var same = HandArmMath.projectToHandFov(cam, 70f, 70f);
        assertEquals(cam.x(), same.x(), 1e-5f);
        assertEquals(cam.y(), same.y(), 1e-5f);
        var wide = HandArmMath.projectToHandFov(cam, 110f, 70f);
        assertTrue(Math.abs(wide.x()) < Math.abs(cam.x()), "wider world FOV projects inward into 70deg hand view");
        var narrow = HandArmMath.projectToHandFov(cam, 30f, 70f);
        assertTrue(Math.abs(narrow.x()) > Math.abs(cam.x()), "narrower world FOV projects outward into 70deg hand view");

        var held = new HandArmMath.Vec(0f, -0.45f, -0.65f);
        var one = HandArmMath.firstPerson(HandArmMath.Mode.HOLD, 0.2, false, held, 0.12f, 0.12f, 0f);
        assertEquals(1, one.size());
        assertTrue(one.get(0).right());

        var twoHold = HandArmMath.firstPerson(HandArmMath.Mode.HOLD, 1.0, false, held, 0.3f, 0.3f, 0f);
        var twoSqueeze = HandArmMath.firstPerson(HandArmMath.Mode.SQUEEZE, 1.0, false, held, 0.3f, 0.3f, 0f);
        assertEquals(2, twoHold.size());
        for (var arm : twoHold) {
            double len = Math.sqrt(arm.dirX() * arm.dirX() + arm.dirY() * arm.dirY() + arm.dirZ() * arm.dirZ());
            assertEquals(1.0, len, 1e-5);
        }
        float holdTipX = twoHold.get(0).pivotX() + twoHold.get(0).dirX() * HandArmMath.ARM_TIP_BLOCKS;
        float squeezeTipX = twoSqueeze.get(0).pivotX() + twoSqueeze.get(0).dirX() * HandArmMath.ARM_TIP_BLOCKS;
        assertTrue(squeezeTipX < holdTipX, "squeeze pulls the right-hand tip closer inward");
        float half = 2f / 16f;
        assertTrue(holdTipX - half >= 0.3f * 0.85f, "the hand lies outside the face it carries");
        float underY = one.get(0).pivotY() + one.get(0).dirY() * HandArmMath.ARM_TIP_BLOCKS;
        assertTrue(underY + half <= held.y() - 0.12f * 0.9f, "a small one sits on the hand, not behind it");

        var place = new HandArmMath.Vec(0f, 0f, -6f);
        var point = HandArmMath.firstPerson(HandArmMath.Mode.POINT, 1.0, true, place, 0.3f, 0.3f, 0f);
        assertEquals(1, point.size());
        assertFalse(point.get(0).right(), "left-handed player points with left arm");
        float tipX = point.get(0).pivotX() + point.get(0).dirX() * HandArmMath.ARM_TIP_BLOCKS;
        float tipY = point.get(0).pivotY() + point.get(0).dirY() * HandArmMath.ARM_TIP_BLOCKS;
        float tipZ = point.get(0).pivotZ() + point.get(0).dirZ() * HandArmMath.ARM_TIP_BLOCKS;
        // The hand lies on the line from the shoulder to the place and clear of the crosshair.
        assertEquals((place.x() - tipX) / (place.z() - tipZ), point.get(0).dirX() / point.get(0).dirZ(), 1e-4f);
        assertEquals((place.y() - tipY) / (place.z() - tipZ), point.get(0).dirY() / point.get(0).dirZ(), 1e-4f);
        assertTrue(tipX < -0.15f && tipY < -0.15f, "the hand does not cover what it points at");
        var aside = HandArmMath.firstPerson(HandArmMath.Mode.POINT, 1.0, false, new HandArmMath.Vec(3f, 0f, -4f), 0f, 0f, 0f).get(0);
        assertTrue(aside.dirX() > 0.3f, "the arm follows the place");
    }

    @Test void aWavingHandComesUpInFrontAndKeepsMoving() {
        var a = HandArmMath.firstPerson(HandArmMath.Mode.BECKON, 1.0, false, new HandArmMath.Vec(0f, 0f, -1f), 0f, 0f, 0f).get(0);
        var b = HandArmMath.firstPerson(HandArmMath.Mode.BECKON, 1.0, false, new HandArmMath.Vec(0f, 0f, -1f), 0f, 0f, 3f).get(0);
        assertTrue(a.right() && a.dirY() > 0.5f, "raised from the shoulder");
        assertTrue(Math.abs(a.pivotY() - b.pivotY()) > 0.01f, "waves");
        assertTrue(HandArmMath.thirdPerson(HandArmMath.Mode.BECKON, 1.0, 0f, 0f, false, false, 0f, 0f, 0f).right().xRot() < -1.8f);
    }

    @Test void firstPersonArmsClearDeformedSkinAcrossAllPressures() {
        var held = new HandArmMath.Vec(0f, -0.45f, -0.65f);
        float half = 2f / 16f;
        for (float p : new float[]{-0.3f, 0f, 0.35f, 0.7f, 1f, 1.08f}) {
            // Baby (grip): arm top stays under deformed belly bottom.
            var one = HandArmMath.firstPerson(HandArmMath.Mode.SQUEEZE, 0.26, false, held, 0.10f, 0.085f, 0f, p).get(0);
            float armTop = one.pivotY() + one.dirY() * HandArmMath.ARM_TIP_BLOCKS + half;
            float skinBottom = held.y() + io.github.longshou.mcyukkuri.pose.SqueezeDeform.gripBottomOffsetY(p, 0.085f);
            assertTrue(armTop <= skinBottom, "baby belly pierced arm at p=" + p);

            // Grown (clamp): arm inner face stays outside deformed flank across the arm thickness.
            var two = HandArmMath.firstPerson(HandArmMath.Mode.SQUEEZE, 1.0, false, held, 0.375f, 0.325f, 0f, p);
            float rightInner = two.get(0).pivotX() + two.get(0).dirX() * HandArmMath.ARM_TIP_BLOCKS - half;
            float skinOuter = io.github.longshou.mcyukkuri.pose.SqueezeDeform.clampContactHalfWidth(p, 0.375f, 0.325f, half);
            assertTrue(rightInner >= skinOuter, "grown cheek pierced arm at p=" + p);
        }
    }

    @Test void squeezeContactRaysFollowHandModeHandednessAndPitch() {
        var gripR = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, false, 0f);
        var gripL = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, true, 0f);
        assertEquals(2, gripR.size());
        assertEquals("thumb", gripR.get(0).label());
        assertEquals("finger", gripR.get(1).label());
        assertEquals(-gripR.get(0).origin().x(), gripL.get(0).origin().x(), 1e-5f, "GRIP thumb mirrors with leftMain");
        assertTrue(gripR.get(0).origin().y() > gripR.get(1).origin().y(), "thumb presses above opposing finger");

        var gripLow = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, false, 0.6f);
        assertTrue(gripLow.get(0).origin().y() > gripR.get(0).origin().y(), "pitch shifts hand contact height");

        var clamp = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.CLAMP, 6.4f, 4.8f, 4.8f, false, 0f);
        assertEquals(2, clamp.size());
        assertEquals("right_palm", clamp.get(0).label());
        assertEquals("left_palm", clamp.get(1).label());
        assertTrue(clamp.get(0).origin().x() > 0f && clamp.get(1).origin().x() < 0f, "CLAMP presses opposing flanks");
    }
}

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
        float holdExtX = HandArmMath.flatArmSupportAlong(twoHold.get(0).basis(), new HandArmMath.Vec(1f, 0f, 0f), HandArmMath.ARM_HALF, HandArmMath.ARM_HALF);
        assertEquals(0.3f, holdTipX - holdExtX, 0.01f, "the hand inner face kisses the carried flank");
        float underY = one.get(0).pivotY() + one.get(0).dirY() * HandArmMath.ARM_TIP_BLOCKS;
        float oneExtY = HandArmMath.flatArmSupportAlong(one.get(0).basis(), new HandArmMath.Vec(0f, 1f, 0f), HandArmMath.ARM_HALF, HandArmMath.ARM_HALF);
        assertEquals(held.y() - 0.12f, underY + oneExtY, 0.01f, "a small one sits right on the hand");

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
        double[][] sizes = {
                {0.10, 0.08, 0.07}, {0.15, 0.12, 0.10}, {0.22, 0.17, 0.15}, {0.26, 0.20, 0.17},
                {0.35, 0.27, 0.23}, {0.41, 0.31, 0.27}, {0.42, 0.32, 0.28}, {0.58, 0.44, 0.38},
                {0.80, 0.60, 0.52}, {1.00, 0.75, 0.65}, {1.20, 0.90, 0.78}, {1.50, 1.12, 0.95},
        };
        float[] pitchesDeg = {-60f, -30f, 0f, 30f, 60f};
        float[] pressures = {-0.3f, 0f, 0.25f, 0.5f, 0.75f, 1f, 1.08f};
        float[] armHalfXs = {HandArmMath.ARM_HALF, HandArmMath.ARM_HALF_SLIM};
        float[] leanDegs = {0f, 35f, 55f};
        for (var s : sizes) {
            double ws = s[0];
            float hw = (float) s[1] * 0.5f, hh = (float) s[2] * 0.5f, hd = hw * 0.8f;
            for (float pitchDeg : pitchesDeg) {
                float pitchRad = (float) Math.toRadians(pitchDeg);
                for (float leanDeg : leanDegs) {
                    float lr = (float) Math.toRadians(leanDeg);
                    var rightVec = new HandArmMath.Vec(1f, 0f, 0f);
                    var upVec = new HandArmMath.Vec(0f, (float) Math.cos(lr), (float) Math.sin(lr));
                    var backVec = new HandArmMath.Vec(0f, (float) Math.sin(lr), (float) -Math.cos(lr));
                    for (boolean leftMain : new boolean[]{false, true}) {
                        var off = HandArmMath.heldBodyOffset(hw, hh, pitchRad, ws, leftMain, false);
                        // Convert head-frame offset into camera space (+X right, +Y up, -Z forward).
                        var center = new HandArmMath.Vec(off.x(), off.y(), -off.forward());
                        for (float armHalfX : armHalfXs) {
                            for (float p : pressures) {
                                for (var mode : new HandArmMath.Mode[]{HandArmMath.Mode.HOLD, HandArmMath.Mode.SQUEEZE}) {
                                    var arms = HandArmMath.firstPersonInFrame(mode, ws, leftMain, center,
                                            rightVec, upVec, backVec, hw, hh, hd, p, armHalfX, HandArmMath.ARM_HALF);
                                    if (!off.twoHands()) {
                                        assertEquals(1, arms.size());
                                        var arm = arms.get(0);
                                        var b = arm.basis();
                                        assertTrue(b != null, "GRIP arm must provide flat-face basis");
                                        // Verify JOML Matrix3f quaternion matches basis columns identically.
                                        var q = new org.joml.Quaternionf().setFromNormalized(new org.joml.Matrix3f(
                                                b.x().x(), b.x().y(), b.x().z(),
                                                b.y().x(), b.y().y(), b.y().z(),
                                                b.z().x(), b.z().y(), b.z().z()));
                                        assertEquals(0f, Math.abs(b.x().x() * upVec.x() + b.x().y() * upVec.y() + b.x().z() * upVec.z()), 1e-4f,
                                                "GRIP flat face must align local X perpendicular to bodyUp");
                                        var grip = HandArmMath.singleGripPoint(center, upVec, backVec, hh, hd, p);
                                        float maxTipUp = -Float.MAX_VALUE;
                                        for (float sx : new float[]{-armHalfX, armHalfX}) {
                                            for (float sz : new float[]{-HandArmMath.ARM_HALF, HandArmMath.ARM_HALF}) {
                                                var c = q.transform(new org.joml.Vector3f(sx, HandArmMath.ARM_TIP_BLOCKS, sz));
                                                float proj = (arm.pivotX() + c.x - grip.x()) * upVec.x()
                                                        + (arm.pivotY() + c.y - grip.y()) * upVec.y()
                                                        + (arm.pivotZ() + c.z - grip.z()) * upVec.z();
                                                if (proj > maxTipUp) maxTipUp = proj;
                                            }
                                        }
                                        assertEquals(0f, maxTipUp, 0.005f,
                                                "single-hand gap >= 0.005 at ws=" + ws + " pitch=" + pitchDeg + " lean=" + leanDeg + " p=" + p);
                                    } else {
                                        assertEquals(2, arms.size());
                                        for (var arm : arms) {
                                            float side = arm.right() ? 1f : -1f;
                                            var b = arm.basis();
                                            assertTrue(b != null, "CLAMP arm must provide flat-face basis");
                                            assertTrue(side * (arm.pivotX() + arm.dirX() * HandArmMath.ARM_TIP_BLOCKS - center.x()) > 0f,
                                                    "CLAMP arm must stay on its matching side (no X-crossing)");
                                            var q = new org.joml.Quaternionf().setFromNormalized(new org.joml.Matrix3f(
                                                    b.x().x(), b.x().y(), b.x().z(),
                                                    b.y().x(), b.y().y(), b.y().z(),
                                                    b.z().x(), b.z().y(), b.z().z()));
                                            assertEquals(0f, Math.abs(b.z().x() * rightVec.x() + b.z().y() * rightVec.y() + b.z().z() * rightVec.z()), 1e-4f,
                                                    "CLAMP flat face must align local Z perpendicular to bodyRight");
                                            var grip = HandArmMath.clampGripPoint(center, rightVec, upVec, backVec, hw, hh, hd, arm.right(), p, HandArmMath.ARM_HALF);
                                            float minTipOut = Float.MAX_VALUE;
                                            for (float sx : new float[]{-armHalfX, armHalfX}) {
                                                for (float sz : new float[]{-HandArmMath.ARM_HALF, HandArmMath.ARM_HALF}) {
                                                    var c = q.transform(new org.joml.Vector3f(sx, HandArmMath.ARM_TIP_BLOCKS, sz));
                                                    float proj = side * ((arm.pivotX() + c.x - grip.x()) * rightVec.x()
                                                            + (arm.pivotY() + c.y - grip.y()) * rightVec.y()
                                                            + (arm.pivotZ() + c.z - grip.z()) * rightVec.z());
                                                    if (proj < minTipOut) minTipOut = proj;
                                                }
                                            }
                                            assertEquals(0f, minTipOut, 0.005f,
                                                    "two-hand gap >= 0.005 at ws=" + ws + " pitch=" + pitchDeg + " lean=" + leanDeg + " p=" + p);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test void squeezeContactRaysFollowHandModeHandednessAndPitch() {
        var gripR = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, false, 0f);
        var gripL = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, true, 0f);
        assertEquals(2, gripR.size());
        assertEquals("thumb", gripR.get(0).slot());
        assertEquals("finger", gripR.get(1).slot());
        assertEquals(-gripR.get(0).origin().x(), gripL.get(0).origin().x(), 1e-5f, "GRIP thumb mirrors with leftMain");
        assertTrue(gripR.get(0).origin().y() > gripR.get(1).origin().y(), "thumb presses above opposing finger");

        var gripLow = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 6.4f, 4.8f, 4.8f, false, 0.6f);
        assertTrue(gripLow.get(0).origin().y() > gripR.get(0).origin().y(), "pitch shifts hand contact height");

        var clamp = HandArmMath.squeezeContactRays(io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.CLAMP, 6.4f, 4.8f, 4.8f, false, 0f);
        assertEquals(2, clamp.size());
        assertEquals("right_palm", clamp.get(0).slot());
        assertEquals("left_palm", clamp.get(1).slot());
        assertTrue(clamp.get(0).origin().x() > 0f && clamp.get(1).origin().x() < 0f, "CLAMP presses opposing flanks");
    }

    @Test void browMouthChinFitInsideFov60To110AcrossPitchesAndBabyMouthStaysClear() {
        double[][] cases = {
                {0.25, 0.10, 0.075},  // baby Reimu (1-hand)
                {0.62, 0.25, 0.19},   // half-grown Reimu (2-hand)
                {1.00, 0.40, 0.30},   // grown Marisa (2-hand)
        };
        float[] fovs = {60f, 70f, 90f, 110f};
        float[] pitchesDeg = {-30f, -15f, 0f, 20f, 40f};
        float[] pressures = {0f, 0.5f, 1.0f};
        for (var c : cases) {
            double ws = c[0];
            float hw = (float) c[1], hh = (float) c[2];
            for (float fov : fovs) {
                double tanHalf = Math.tan(Math.toRadians(fov * 0.5));
                for (float pitchDeg : pitchesDeg) {
                    float pitchRad = (float) Math.toRadians(pitchDeg);
                    double cp = Math.cos(pitchRad), sp = Math.sin(pitchRad);
                    var off = HandArmMath.heldBodyOffset(hw, hh, pitchRad, ws, false, false);
                    double dotF = off.y() * (-sp) + off.z() * cp;
                    double dotU = off.y() * cp + off.z() * sp;
                    for (float p : pressures) {
                        double stretchY = off.twoHands() ? (1.0 + 0.62 * p) : Math.max(0.45, 1.0 - 0.52 * p);
                        double brow = (dotU + 0.80 * hh * stretchY * cp) / (Math.max(0.05, dotF - 0.80 * hh * stretchY * sp) * tanHalf);
                        double mouth = (dotU - 0.48 * hh * stretchY * cp) / (Math.max(0.05, dotF + 0.48 * hh * stretchY * sp) * tanHalf);
                        double chin = (dotU - 1.00 * hh * stretchY * cp) / (Math.max(0.05, dotF + 1.00 * hh * stretchY * sp) * tanHalf);
                        assertTrue(brow <= 0.90 && chin >= -0.82 && mouth > chin && brow > mouth,
                                "face clipped at ws=" + ws + " fov=" + fov + " pitch=" + pitchDeg + " p=" + p
                                        + " brow=" + brow + " mouth=" + mouth + " chin=" + chin);
                    }
                    if (!off.twoHands()) {
                        // Single-hand arm sits strictly beneath the pinched underside so front mouth stays unobstructed.
                        var center = new HandArmMath.Vec(off.x(), off.y(), -off.forward());
                        var up = new HandArmMath.Vec(0f, 1f, 0f);
                        var back = new HandArmMath.Vec(0f, 0f, -1f);
                        var arm = HandArmMath.firstPersonInFrame(HandArmMath.Mode.SQUEEZE, ws, false, center,
                                new HandArmMath.Vec(1f, 0f, 0f), up, back, hw, hh, hw * 0.8f, 1f,
                                HandArmMath.ARM_HALF, HandArmMath.ARM_HALF).get(0);
                        float tipY = arm.pivotY() + arm.dirY() * HandArmMath.ARM_TIP_BLOCKS;
                        float topExt = HandArmMath.flatArmSupportAlong(arm.basis(), up, HandArmMath.ARM_HALF, HandArmMath.ARM_HALF);
                        float gripY = HandArmMath.singleGripPoint(center, up, back, hh, hw * 0.8f, 1f).y();
                        assertTrue(tipY + topExt <= gripY + 0.01f,
                                "single-hand wrist rises above underside grip at ws=" + ws + " pitch=" + pitchDeg);
                        if (pitchDeg == 0f) {
                            // At level FOV 70 gaze, no front-side corner of the single-hand wrist may rise above the baby's chin line.
                            float chinZ = center.z() + hw * 0.8f * 1.08f;
                            double chinAng = gripY / (-chinZ);
                            var b = arm.basis();
                            for (float sx : new float[]{-HandArmMath.ARM_HALF, 0f, HandArmMath.ARM_HALF}) {
                                for (float sz : new float[]{-HandArmMath.ARM_HALF, 0f, HandArmMath.ARM_HALF}) {
                                    for (int k = 0; k <= 10; k++) {
                                        float sy = HandArmMath.ARM_TIP_BLOCKS * k / 10f;
                                        float vx = arm.pivotX() + sx * b.x().x() + sy * b.y().x() + sz * b.z().x();
                                        float vy = arm.pivotY() + sx * b.x().y() + sy * b.y().y() + sz * b.z().y();
                                        float vz = arm.pivotZ() + sx * b.x().z() + sy * b.y().z() + sz * b.z().z();
                                        if (vz < -0.05f && Math.abs(vx - center.x()) <= 0.10f && vz >= center.z() - hw * 0.16f) {
                                            double occ = vy / (-vz);
                                            assertTrue(occ <= chinAng + 0.005,
                                                    "wrist blocks baby chin at p=1 occ=" + occ + " chin=" + chinAng);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test void aStandingPlayerBendsToABodyOnTheGroundAndTheHandGetsThere() {
        for (float ahead : new float[]{.5f, 1f, 1.5f, 2.2f, 3f}) for (float up : new float[]{.1f, .4f, .8f}) for (boolean right : new boolean[]{false, true}) {
            float bend = HandArmMath.bendTo(ahead, up);
            assertTrue(bend > 0 && bend <= .9f, "bend " + bend);
            var shoulder = HandArmMath.bentShoulder(bend, right);
            var to = new HandArmMath.Vec(-shoulder.x(), up - shoulder.y(), ahead - shoulder.z());
            var turn = HandArmMath.reaching(to);
            float reach = HandArmMath.ARM_REACH * HandArmMath.stretch(to);
            // The vanilla arm hangs down and is turned about X, then about Y.
            double x = Math.sin(turn.yRot()) * -Math.sin(turn.xRot()) * reach, y = -Math.cos(turn.xRot()) * reach, z = Math.cos(turn.yRot()) * -Math.sin(turn.xRot()) * reach;
            if (HandArmMath.stretch(to) > 1) assertTrue(Math.hypot(Math.hypot(x - to.x(), y - to.y()), z - to.z()) < .01, "misses at " + ahead + " " + up);
            assertTrue(shoulder.z() >= 0 && shoulder.y() > .9f, "still on its feet");
        }
    }
}

package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class HandArmMathTest {
    @Test void handCountFollowsBodyScaleAndPointIsAlwaysOneHand() {
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.HOLD, 0.145));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.SQUEEZE, 0.38));
        assertTrue(HandArmMath.twoHands(HandArmMath.Mode.HOLD, 0.42));
        assertTrue(HandArmMath.twoHands(HandArmMath.Mode.SQUEEZE, 1.0));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.POINT, 1.2));
        assertFalse(HandArmMath.twoHands(HandArmMath.Mode.NONE, 1.0));
    }

    @Test void thirdPersonPosesFollowMainArmAndClampSqueezeInward() {
        var none = HandArmMath.thirdPerson(HandArmMath.Mode.NONE, 1.0, false, 0f, 0f, 0f);
        assertFalse(none.right().active());
        assertFalse(none.left().active());

        var smallHold = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 0.2, false, 0.1f, 0.2f, 0f);
        assertTrue(smallHold.right().active());
        assertFalse(smallHold.left().active());

        var smallLeft = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 0.2, true, 0.1f, 0.2f, 0f);
        assertFalse(smallLeft.right().active());
        assertTrue(smallLeft.left().active());

        var bigHold = HandArmMath.thirdPerson(HandArmMath.Mode.HOLD, 1.0, false, 0f, 0f, 0f);
        var bigSqueeze = HandArmMath.thirdPerson(HandArmMath.Mode.SQUEEZE, 1.0, false, 0f, 0f, 0f);
        assertTrue(bigHold.right().active() && bigHold.left().active());
        assertTrue(bigSqueeze.right().yRot() < bigHold.right().yRot(), "right arm presses further inward (-yRot)");
        assertTrue(bigSqueeze.left().yRot() > bigHold.left().yRot(), "left arm presses further inward (+yRot)");

        var pointRight = HandArmMath.thirdPerson(HandArmMath.Mode.POINT, 1.0, false, 0.25f, 0.3f, 0f);
        assertTrue(pointRight.right().active());
        assertFalse(pointRight.left().active());
        assertEquals((float) (-Math.PI / 2) + 0.3f, pointRight.right().xRot(), 1e-5f);
        assertEquals(0.25f, pointRight.right().yRot(), 1e-5f);
    }

    @Test void firstPersonArmsAimTipsAtTargetWithUnitDirection() {
        var held = new HandArmMath.Vec(0f, -0.5f, -1.1f);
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

        var point = HandArmMath.firstPerson(HandArmMath.Mode.POINT, 1.0, true, held, 0.3f, 0.3f, 0f);
        assertEquals(1, point.size());
        assertFalse(point.get(0).right(), "left-handed player points with left arm");
        float tipX = point.get(0).pivotX() + point.get(0).dirX() * HandArmMath.ARM_TIP_BLOCKS;
        float tipY = point.get(0).pivotY() + point.get(0).dirY() * HandArmMath.ARM_TIP_BLOCKS;
        float tipZ = point.get(0).pivotZ() + point.get(0).dirZ() * HandArmMath.ARM_TIP_BLOCKS;
        assertEquals(0f, tipX, 1e-4f);
        assertEquals(-0.02f, tipY, 1e-4f);
        assertEquals(-1.0f, tipZ, 1e-4f);
    }
}

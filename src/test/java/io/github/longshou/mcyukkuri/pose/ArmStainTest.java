package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ArmStainTest {
    private static final ArmStain.Box WIDE = new ArmStain.Box(HandArmMath.ARM_HALF, HandArmMath.ARM_HALF, HandArmMath.ARM_TIP_BLOCKS);
    private static final ArmStain.Box SLIM = new ArmStain.Box(HandArmMath.ARM_HALF_SLIM, HandArmMath.ARM_HALF, HandArmMath.ARM_TIP_BLOCKS);

    private static double area(ArmStain stain, ArmStain.Box box) {
        var sum = new double[1];
        stain.lay(box, 0, 1, 0, 1, 0, (corner, u, v, normal) -> {
            for (var p : corner) {
                // Never off the skin of the arm.
                float x = box.halfX() - Math.abs(p.x), z = box.halfZ() - Math.abs(p.z), y = box.end() - p.y;
                assertTrue(x > -1e-5 && z > -1e-5 && y > -1e-5, "" + p);
                assertEquals(0, Math.min(x, Math.min(y, z)), 1e-5);
            }
            var a = new Vector3f(corner[1]).sub(corner[0]);
            var b = new Vector3f(corner[3]).sub(corner[0]);
            assertTrue(Math.abs(a.dot(normal)) < 1e-5 && Math.abs(b.dot(normal)) < 1e-5);
            sum[0] += a.cross(b).length();
        });
        return sum[0];
    }

    @Test void aStainLiesOnTheArmAndBendsOverItsEdges() {
        for (var box : List.of(WIDE, SLIM)) {
            for (var touch : new Vector3f[]{new Vector3f(0, .4f, -.13f), new Vector3f(.12f, .4f, .12f), new Vector3f(-.12f, .3f, -.12f), new Vector3f(.2f, .35f, 0)}) {
                var stain = ArmStain.at(box, touch, .04f);
                assertEquals(4 * stain.radius() * stain.radius(), area(stain, box), 1e-5, "nothing is lost where it bends");
            }
            assertTrue(area(ArmStain.at(box, new Vector3f(0, .63f, -.1f), .04f), box) > .01, "over the end of the arm");
        }
    }

    @Test void moreFillingMakesAWiderStain() {
        var one = ArmStain.at(WIDE, new Vector3f(0, .5f, -.13f), .03f);
        var beside = ArmStain.at(WIDE, new Vector3f(.03f, .5f, -.13f), .03f);
        var far = ArmStain.at(WIDE, new Vector3f(0, .1f, -.13f), .03f);
        assertTrue(one.meets(WIDE, beside) && !one.meets(WIDE, far));
        assertTrue(one.with(beside).radius() > one.radius());
        assertTrue(ArmStain.at(WIDE, new Vector3f(0, .5f, -.13f), .05f).radius() > one.radius());
    }

    /** The arms round a body of this scale and half size, as the game places them, and the middle of the body. */
    private static List<ArmStain.Placed> arms(float scale, float half, Vector3f middle) {
        var at = HandArmMath.heldBodyOffset(half, half * .75f, 0, scale, false, false);
        middle.set(at.x(), at.y(), -at.z());
        var out = new ArrayList<ArmStain.Placed>();
        for (var arm : HandArmMath.firstPersonInFrame(HandArmMath.Mode.SQUEEZE, scale, false, new HandArmMath.Vec(middle.x, middle.y, middle.z),
                new HandArmMath.Vec(1, 0, 0), new HandArmMath.Vec(0, 1, 0), new HandArmMath.Vec(0, 0, -1), half, half * .75f, half * .8f, 1, WIDE.halfX(), WIDE.halfZ()))
            out.add(new ArmStain.Placed(arm.right(), new Vector3f(arm.pivotX(), arm.pivotY(), arm.pivotZ()), vector(arm.basis().x()), vector(arm.basis().y()), vector(arm.basis().z())));
        return out;
    }
    private static Vector3f vector(HandArmMath.Vec v) { return new Vector3f(v.x(), v.y(), v.z()); }

    @Test void fillingStainsTheHandItReallyFallsOn() {
        var middle = new Vector3f();
        // A baby over one hand: what comes out of its mouth falls on that hand.
        var one = arms(.25f, .1f, middle);
        assertEquals(1, one.size());
        var touch = ArmStain.fall(WIDE, one, new Vector3f(middle).add(0, -.035f, .085f), new Vector3f(0, 0, .008f), .016f);
        assertNotNull(touch);
        assertTrue(touch.right() && touch.at().y > .3f, "on the hand: " + touch);
        // Between two hands it falls past them, but a split at the flank wets the hand beside it.
        var two = arms(.7f, .28f, middle);
        assertEquals(2, two.size());
        assertNull(ArmStain.fall(WIDE, two, new Vector3f(middle).add(0, -.08f, .23f), new Vector3f(0, 0, .02f), .04f));
        for (int side : new int[]{-1, 1}) {
            var flank = ArmStain.fall(WIDE, two, new Vector3f(middle).add(side * .17f, -.03f, .19f), new Vector3f(side * .006f, 0, .01f), .03f);
            assertNotNull(flank);
            assertEquals(side > 0, flank.right());
        }
    }
}

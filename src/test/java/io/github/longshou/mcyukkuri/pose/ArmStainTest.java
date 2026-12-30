package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    private static int stained(ArmStain skin, long now) {
        int n = 0;
        for (int v = 0; v < ArmStain.HIGH; v++) for (int u = 0; u < ArmStain.WIDE; u++) if (skin.tone(u, v, now) > 0) n++;
        return n;
    }

    @Test void theSheetCoversTheWholeArmOnce() {
        for (var box : List.of(WIDE, SLIM)) {
            var seen = new boolean[ArmStain.WIDE * ArmStain.HIGH];
            ArmStain.faces(box, (corners, u0, v0, u1, v1, normal) -> {
                assertTrue(u1 <= ArmStain.WIDE && v1 <= ArmStain.HIGH);
                assertEquals(corners[0].distance(corners[1]) * ArmStain.FINE, u1 - u0, 1e-3);
                assertEquals(corners[0].distance(corners[3]) * ArmStain.FINE, v1 - v0, 1e-3);
                for (int v = v0; v < v1; v++) for (int u = u0; u < u1; u++) {
                    assertFalse(seen[v * ArmStain.WIDE + u]);
                    seen[v * ArmStain.WIDE + u] = true;
                }
                for (var p : corners) assertEquals(normal.y != 0 ? box.end() : normal.x != 0 ? box.halfX() : box.halfZ(), p.dot(normal), 1e-6);
            });
        }
    }

    private record Arm(boolean right, Vector3f shoulder, Vector3f x, Vector3f y, Vector3f z) {
        Vector3f way(Vector3f v) { return new Vector3f(v.dot(x), v.dot(y), v.dot(z)); }
        Vector3f local(Vector3f p) { return way(new Vector3f(p).sub(shoulder)); }
    }
    private static Vector3f vector(HandArmMath.Vec v) { return new Vector3f(v.x(), v.y(), v.z()); }

    /** The arms round a body of this scale and half size as the game places them, seen from the holder ({@code +z} toward the eyes). */
    private static List<Arm> arms(float scale, float half, Vector3f middle) {
        var at = HandArmMath.heldBodyOffset(half, half * .75f, 0, scale, false, false);
        middle.set(at.x(), at.y(), -at.z());
        return HandArmMath.firstPersonInFrame(HandArmMath.Mode.SQUEEZE, scale, false, at(middle), new HandArmMath.Vec(1, 0, 0), new HandArmMath.Vec(0, 1, 0),
                new HandArmMath.Vec(0, 0, -1), half, half * .75f, half * .8f, 1, WIDE.halfX(), WIDE.halfZ()).stream()
                .map(arm -> new Arm(arm.right(), new Vector3f(arm.pivotX(), arm.pivotY(), arm.pivotZ()), vector(arm.basis().x()), vector(arm.basis().y()), vector(arm.basis().z()))).toList();
    }
    private static HandArmMath.Vec at(Vector3f v) { return new HandArmMath.Vec(v.x, v.y, v.z); }

    /** Lets it creep until it drops: at every tick the texel under it must be stained, and every texel must be one it was over. */
    private static ArmStain creep(Arm arm, ArmStain.Crawl lump) {
        var skin = new ArmStain(WIDE);
        Vector3f down = arm.way(new Vector3f(0, -1, 0)), ahead = arm.way(new Vector3f(0, 0, 1));
        float before = lump.left(), first = Float.NaN, last = 0;
        int ticks = 0;
        var path = new ArrayList<Vector3f>();
        for (; !lump.lets(); ticks++) {
            var was = new Vector3f(lump.at);
            path.add(was);
            lump.creep(WIDE, down, ahead);
            skin.smear(lump.at, lump.left() * 1.4f, ticks);
            assertTrue(skin.tone(lump.at, ticks) > 0, "stained where it lies, tick " + ticks);
            assertTrue(WIDE.end() - lump.at.y < 1e-5 || WIDE.halfX() - Math.abs(lump.at.x) < 1e-5 || WIDE.halfZ() - Math.abs(lump.at.z) < 1e-5, "it lies on the skin");
            assertTrue(lump.left() < before, "it leaves some of itself");
            before = lump.left();
            last = was.distance(lump.at);
            if (Float.isNaN(first)) first = last;
        }
        assertTrue(ticks > 10, "it holds on for a while: " + ticks);
        assertTrue(last < first, "slower and slower");
        assertTrue(skin.tone(lump.at, ticks) > 0, "stained where it drops off");
        // One smear with no gap from where it fell to where it left.
        for (int i = 1; i < path.size(); i++) for (float share = 0; share < 1; share += .25f)
            assertTrue(skin.tone(new Vector3f(path.get(i - 1)).lerp(path.get(i), share), ticks) > 0, "gap at tick " + i);
        return skin;
    }

    @Test void aLumpStainsTheEndAndTheFrontOfTheHandItCreepsOver() {
        var middle = new Vector3f();
        var arm = arms(.22f, .088f, middle).getFirst();
        var over = new Vector3f(middle).add(0, -.02f, .04f);
        var lump = ArmStain.Crawl.meet(WIDE, arm.local(over), arm.local(new Vector3f(over).add(0, -.06f, 0)), .016f);
        assertNotNull(lump);
        var start = new Vector3f(lump.at);
        assertEquals(1, lump.normal.y, "it falls on the end of the arm");
        var skin = creep(arm, lump);
        // It has gone over the edge toward the holder and down the front.
        assertEquals(0, lump.normal.y);
        assertTrue(arm.way(new Vector3f(0, 0, 1)).dot(lump.normal) > .9f);
        assertTrue(skin.tone(start, 0) > 0 && lump.at.y < WIDE.end() - .02f);

    }

    @Test void aSplitAtTheFlankWetsTheHandBesideIt() {
        var middle = new Vector3f();
        for (var arm : arms(.7f, .28f, middle)) {
            float side = arm.right() ? 1 : -1;
            var lump = ArmStain.Crawl.nearest(WIDE, arm.local(new Vector3f(middle).add(side * .17f, 0, .12f)), .03f).drifting(side * .5f);
            assertTrue(arm.way(new Vector3f(-side, 0, 0)).dot(lump.normal) > .7f, "on the side toward the body");
            assertTrue(stained(creep(arm, lump), 38) > 20);
        }
        assertNull(ArmStain.Crawl.meet(WIDE, new Vector3f(0, .3f, .4f), new Vector3f(0, .3f, .3f), .03f));
    }

    @Test void aSmearFlakesOffInWaterAndWithTheTime() {
        var skin = new ArmStain(WIDE);
        skin.smear(new Vector3f(0, .5f, .125f), .08f, 0);
        int all = stained(skin, 0);
        assertTrue(all > 40);
        assertEquals(all, stained(skin, 2000));
        int less = stained(skin, 3600);
        assertTrue(less > 0 && less < all);
        assertTrue(skin.clean(4800));
        skin.wash(.5f);
        int washed = stained(skin, 0);
        assertTrue(washed > 0 && washed < all);
        skin.smear(new Vector3f(0, .5f, .125f), .08f, 1);
        assertEquals(all, stained(skin, 1), "new filling stays");
        skin.wash(1);
        assertTrue(skin.clean(1));
    }
}

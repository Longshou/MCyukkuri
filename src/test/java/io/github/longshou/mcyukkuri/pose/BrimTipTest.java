package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BrimTipTest {
    private static final float BRIM = 10, UNDER = 10.4f, THICK = .9f;
    private static final float[] PLATE = join(plate(-BRIM, UNDER, BRIM), plate(-BRIM, UNDER + THICK, BRIM));
    /** A hat: the brim with a crown standing on it. */
    private static final float[] HAT = crown(join(PLATE, plate(-5, 16, 5)));
    private final BrimTip brim = BrimTip.of(PLATE, new int[]{0, 12});

    /** Two triangles: a level square plate at height y. */
    private static float[] plate(float low, float y, float high) {
        float[][] corners = {{low, low}, {high, low}, {high, high}, {low, low}, {high, high}, {low, high}};
        var out = new float[6 * 8];
        for (int i = 0; i < 6; i++) { out[i * 8] = corners[i][0]; out[i * 8 + 1] = y; out[i * 8 + 2] = corners[i][1]; }
        return out;
    }
    private static float[] join(float[] a, float[] b) {
        var out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
    private static float[] crown(float[] vertices) { return BrimTip.crown(vertices, new int[]{0, vertices.length / 8}); }
    private static float[] head(float top) { return crown(plate(-6, top, 6)); }

    /** What the hat posed by {@code hat} is asked by neighbours of one shape, standing at {@code frames}. */
    private BrimTip.Push push(Matrix4f hat, float[] crown, Matrix4f... frames) {
        var push = new BrimTip.Push();
        push.begin(true);
        for (var frame : frames) {
            var toHat = new Matrix4f(hat).invert().mul(frame);
            brim.meet(new float[][]{crown}, new Matrix4f[]{toHat}, null, push);
        }
        push.follow(0);
        return push;
    }
    private Matrix4f pushed(Matrix4f hat, BrimTip.Push push) {
        var world = new Matrix4f[]{new Matrix4f(hat)};
        brim.apply(world, 0, new int[]{0}, 1, push);
        return world[0];
    }

    /** The deepest any point of a square column of the neighbour, as high as {@code top}, lies inside the brim. */
    private static float cut(Matrix4f hat, Matrix4f neighbour, float half, float bottom, float top) {
        var toHat = new Matrix4f(hat).invert().mul(neighbour);
        var point = new Vector3f();
        float cut = 0;
        for (float x = -half; x <= half; x += half / 12) for (float z = -half; z <= half; z += half / 12) for (float y = bottom; y <= top + .01f; y += .1f) {
            toHat.transformPosition(point.set(x, y, z));
            float side = BRIM - Math.max(Math.abs(point.x), Math.abs(point.z));
            cut = Math.max(cut, Math.min(side, Math.min(point.y - UNDER, UNDER + THICK - point.y)));
        }
        return cut;
    }

    private static Matrix4f at(float distance, float bearing, float yaw, float scale) {
        double a = Math.toRadians(bearing);
        return new Matrix4f().translation(distance * (float)Math.sin(a), 0, distance * (float)Math.cos(a)).rotateY((float)Math.toRadians(yaw)).scale(scale);
    }

    @Test void aHatGivesWayToAHeadOfAnyHeightBesideIt() {
        var hat = new Matrix4f();
        for (float top : new float[]{11.8f, 13, 16, 20}) for (int bearing = 0; bearing < 360; bearing += 90) {
            var neighbour = at(13.5f, bearing, 0, 1);
            var push = push(hat, head(top), neighbour);
            assertTrue(cut(pushed(hat, push), neighbour, 6, 0, top) < .1f, "a head " + top + " high at " + bearing);
        }
        assertTrue(push(hat, head(9.5f), at(13, 90, 0, 1)).settled(), "a lower head is under the brim already");
        assertTrue(push(hat, head(20), at(17, 90, 0, 1)).settled(), "a head beyond the brim asks nothing");
    }

    @Test void aSmallHatIsPushedBackFromAnAdult() {
        // An adult twice and two and a half times as large, as near as bodies stand, in the small one's own units.
        for (float scale : new float[]{2, 2.5f}) {
            var adult = at(12.8f * (1 + scale) / 2 + .25f, 90, 0, scale);
            var push = push(new Matrix4f(), head(10.6f), adult);
            assertTrue(push.amount() < 1, "within what the hat can give");
            assertTrue(cut(pushed(new Matrix4f(), push), adult, 6, 0, 10.6f) < .1f, "scale " + scale);
        }
    }

    @Test void ofTwoBrimsOneLiesOverTheOtherAndTheOtherStaysLevel() {
        var hat = new Matrix4f();
        for (int bearing : new int[]{0, 90, 180, 270}) {
            var other = at(13.05f, bearing, 0, 1);
            var over = pushed(hat, push(hat, HAT, other));
            assertTrue(cut(over, other, BRIM, UNDER, UNDER + THICK) < .1f, "brims at " + bearing);
            assertTrue(cut(over, other, 5, UNDER, 16) < .1f, "the brim against the other crown at " + bearing);
        }
        assertTrue(BrimTip.over(1, 1, .6, 9) && !BrimTip.over(.6, 9, 1, 1), "the larger hat lies over the smaller one");
        for (double size : new double[]{.92, 1, 1.08})
            assertTrue(BrimTip.over(size, 9, 1, 1) && !BrimTip.over(1, 1, size, 9), "alike hats keep their order whoever has grown a little");
    }

    @Test void aBowBesideACompanionStaysClear() {
        var companion = at(13.05f, 90, 0, 1);
        for (int pitch = -8; pitch <= 8; pitch += 2) for (int roll = -8; roll <= 8; roll += 2) for (float hop = 0; hop < 3; hop += .5f) {
            var hat = new Matrix4f().translation(0, hop, 0).rotateX((float)Math.toRadians(pitch)).rotateZ((float)Math.toRadians(roll));
            var push = push(hat, head(10.6f), companion);
            assertTrue(cut(pushed(hat, push), companion, 6, 0, 10.6f) < .1f, "bowing " + pitch + "," + roll + " at " + hop);
        }
    }

    @Test void thePushGrowsSmoothlyAsANeighbourComesNearOrWalksRound() {
        for (float top : new float[]{11.8f, 16}) {
            float last = 0;
            for (float distance = 17; distance > 12.8f; distance -= .05f) {
                float now = push(new Matrix4f(), head(top), at(distance, 90, 0, 1)).amount();
                assertTrue(now >= last - 1e-4f && now - last < .05f, "one step of a slow approach pushed the hat from " + last + " to " + now);
                last = now;
            }
            assertTrue(last > .2f);
        }
        float last = push(new Matrix4f(), HAT, at(14, 0, 0, 1)).amount();
        for (int bearing = 1; bearing <= 360; bearing++) {
            float now = push(new Matrix4f(), HAT, at(14, bearing, 0, 1)).amount();
            assertEquals(last, now, .1f, "one step round the hat, at " + bearing);
            last = now;
        }
    }

    @Test void neighboursOnBothSidesHoldTheHatLevelAndOnOneSideAskOnce() {
        var one = push(new Matrix4f(), head(11.8f), at(13, 90, 0, 1));
        assertTrue(push(new Matrix4f(), head(11.8f), at(13, 90, 0, 1), at(13, 270, 0, 1)).settled());
        assertEquals(one.amount(), push(new Matrix4f(), head(11.8f), at(13, 90, 0, 1), at(13, 90, 0, 1)).amount(), 1e-5f);
    }

    @Test void aNeighbourThatAppearsIsMetOverAFewTicksAndLeftSlowly() {
        var push = push(new Matrix4f(), head(16), at(17, 90, 0, 1));
        assertTrue(push.settled());
        var near = at(12.8f, 90, 0, 1);
        float asked = push(new Matrix4f(), head(16), near).amount(), last = 0;
        assertTrue(asked > .7f, "a push nearly as far as the hat goes, not " + asked);
        brim.meet(new float[][]{head(16)}, new Matrix4f[]{near}, null, push);
        for (int frame = 1; frame <= 40; frame++) {
            push.follow(frame * .1);
            assertTrue(push.amount() - last < .05f, "no jump at frame " + frame);
            assertTrue(frame > 20 || push.amount() < asked, "it takes more than two ticks");
            last = push.amount();
        }
        assertEquals(asked, last, 1e-5f, "it is there in four ticks");
        push.rest(true, 6);
        assertTrue(push.amount() > asked * .4f, "settling takes longer");
        push.rest(true, 60);
        assertTrue(push.settled(), "a hat not drawn for a while is where it belongs");
    }

    @Test void aNeighbourWalkingUpIsFollowedWithoutLag() {
        // A brisk walk, two blocks a second, straight at a companion's hat until the bodies touch.
        var push = push(new Matrix4f(), HAT, at(20, 90, 0, 1));
        for (double tick = .1; 20 - 1.6 * tick > 12.8; tick += .1) {
            var near = at((float)(20 - 1.6 * tick), 90, 0, 1);
            push.begin(true);
            brim.meet(new float[][]{HAT}, new Matrix4f[]{near}, null, push);
            push.follow(tick);
            assertEquals(push(new Matrix4f(), HAT, near).amount(), push.amount(), .1f, "after " + tick);
        }
        assertTrue(push.amount() > .2f);
    }

    @Test void aClipThatMovesTheHatKeepsItsOwnPose() {
        var head = new Matrix4f();
        var bowed = new Matrix4f().rotateAround(new Quaternionf().rotateZ((float)Math.toRadians(5.5)), 0, UNDER, 0);
        assertEquals(1, brim.free(head, bowed, 1), 1e-5f);
        assertEquals(0, brim.free(head, new Matrix4f().rotateZ((float)Math.toRadians(35)), 1), "a hat tilted far");
        assertEquals(0, brim.free(head, new Matrix4f().translation(0, 8, 0), 1), "a hat lifted off");
        assertEquals(0, brim.free(head, head, .3f), "a body lying down");
    }

    @Test void aQuiltOrABareHeadHasNoBrim() {
        assertNull(BrimTip.of(new float[0], new int[0]));
        var quilt = join(plate(-9, 2, 9), plate(-9, 12, 9));
        assertNull(BrimTip.of(quilt, new int[]{0, 12}));
    }
}

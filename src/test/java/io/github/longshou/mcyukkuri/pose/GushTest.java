package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class GushTest {
    private static double volume(java.util.List<Gush.Lump> lumps) {
        return lumps.stream().mapToDouble(lump -> Math.pow(lump.radius(), 3)).sum();
    }

    @Test void lumpsFollowWhatTheBodyLostAndHowBigItIs() {
        var usual = Gush.lumps(1, .09f, .55f);
        assertEquals(6, usual.size());
        assertTrue(Gush.lumps(1, .03f, .55f).size() < usual.size() && Gush.lumps(1, .14f, .55f).size() > usual.size());
        assertTrue(volume(Gush.lumps(1, .14f, .55f)) > volume(usual) && volume(usual) > volume(Gush.lumps(1, .03f, .55f)));
        assertTrue(volume(Gush.lumps(1, .09f, 1)) > 4 * volume(usual) && volume(usual) > 4 * volume(Gush.lumps(1, .09f, .2f)));
        // Every lump fits the lips it comes through, a baby's too.
        for (float scale : new float[]{.15f, .55f, 1.2f}) for (var lump : Gush.lumps(3, .2f, scale)) assertTrue(lump.radius() < .1f * scale);
        assertEquals(usual, Gush.lumps(1, .09f, .55f));
        for (var lump : usual) assertTrue(lump.born() + Gush.LIP_TICKS < Gush.OPEN_TICKS + .5f, "all are out before the mouth goes slack");
    }

    @Test void cheeksEmptyInStepsAndTheMouthIsClearAgain() {
        assertEquals(1, Gush.cheeks(0), 1e-6f);
        assertEquals(2 / 3f, Gush.cheeks(5), 1e-3f);
        assertEquals(1 / 3f, Gush.cheeks(11), 1e-3f);
        assertEquals(0, Gush.cheeks(Gush.OPEN_TICKS), 1e-3f);
        assertEquals(1, Gush.pool(8), 1e-3f);
        assertEquals(0, Gush.pool(Gush.OPEN_TICKS), 1e-3f);
        assertEquals(0, Gush.heave(Gush.OPEN_TICKS + Gush.SLACK_TICKS), 0);
        assertTrue(Gush.heave(1.4f) > .9f && Gush.heave(4.5f) < .2f);
    }

    @Test void lumpsHangTogetherByAThickNeckThatPartsLate() {
        float touching = Gush.neck(.04f, .03f, .06f), drawn = Gush.neck(.04f, .03f, .13f);
        assertTrue(touching > .024f && touching < .03f, "short and thick at first: " + touching);
        assertTrue(drawn > .004f && drawn < touching);
        assertEquals(0, Gush.neck(.04f, .03f, .07f * Gush.PARTS_AT), 1e-6f);
        assertEquals(0, Gush.pull(.04f, .03f, .05f));
        assertTrue(Gush.pull(.04f, .03f, .1f) > 0);
        assertEquals(2, Math.pow(Gush.together(1, 1), 3), 1e-4);
    }

    @Test void aLumpIsAClosedBallThatSinksToNothing() {
        var points = Gush.shape(5);
        var facets = Gush.facets();
        double enclosed = 0, mean = 0;
        for (int f = 0; f < facets.length; f += 3)
            enclosed += points[facets[f]].dot(new Vector3f(points[facets[f + 1]]).cross(points[facets[f + 2]])) / 6;
        for (var p : points) mean += p.length() / points.length;
        assertTrue(enclosed > 3 && enclosed < 7, "outward facets around a unit-sized body: " + enclosed);
        assertEquals(1, mean, .2);
        assertTrue(Gush.heap(60, new Vector3f()).y < Gush.heap(8, new Vector3f()).y);
        assertEquals(0, Gush.heap(Gush.HEAP_TICKS, new Vector3f()).y, 1e-5f);
    }

    @Test void aLurchLeavesTheSkinUnderTheHandsWhereItIs() {
        var frame = SqueezeDeform.Frame.STANDARD;
        var clamp = new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1, 0, 0);
        for (float y : new float[]{3, 4.8f, 6.5f}) for (float side : new float[]{-6.4f, 6.4f})
            assertEquals(0, clamp.warp(frame, new Vector3f(side, y, 0)).distance(clamp.heaving(1).warp(frame, new Vector3f(side, y, 0))), .75f);
        var grip = new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1, 0, 0);
        for (float y : new float[]{0, 9.6f})
            assertEquals(0, grip.warp(frame, new Vector3f(0, y, 0)).distance(grip.heaving(1).warp(frame, new Vector3f(0, y, 0))), .2f);
        var crown = new Vector3f(0, 9.6f, 0);
        assertTrue(clamp.heaving(1).warp(frame, new Vector3f(crown)).z < clamp.warp(frame, new Vector3f(crown)).z - .8f, "the head nods forward");
        assertTrue(new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 0, 0, 0).heaving(.5f).active());
    }

    @Test void aBodyWringsItsFreeEndAndTheHandsKeepTheirPlace() {
        var frame = SqueezeDeform.Frame.STANDARD;
        float half = SqueezeDeform.REF_W, middle = SqueezeDeform.REF_CY;
        for (int way = -1; way <= 1; way += 2) {
            var by = new SqueezeDeform.Wring(13 * way, -9 * way, 1);
            var clamp = new SqueezeDeform.State(SqueezeDeform.Mode.CLAMP, 1, 0, 0);
            var grip = new SqueezeDeform.State(SqueezeDeform.Mode.GRIP, 1, 0, 0);
            for (float side : new float[]{-half, half}) for (float up = -1; up <= 1; up += .5f) {
                var flank = new Vector3f(side, middle + up, 0);
                assertEquals(0, clamp.warp(frame, new Vector3f(flank)).distance(clamp.wrung(by).warp(frame, new Vector3f(flank))), .05f, "the flank between two hands");
                assertTrue(grip.wrung(by).warp(frame, new Vector3f(flank)).y > grip.warp(frame, new Vector3f(flank)).y - .25f, "a flank is not pushed down onto the arm");
            }
            for (float y : new float[]{0, middle * 2})
                assertEquals(0, grip.warp(frame, new Vector3f(0, y, 0)).distance(grip.wrung(by).warp(frame, new Vector3f(0, y, 0))), .05f, "under the one hand");
            assertTrue(clamp.wrung(by).warp(frame, new Vector3f(0, 0, 0)).x * way > .8f, "the bottom swings");
            // No fold: what lies lower stays lower, down the whole front.
            float above = Float.MAX_VALUE;
            for (float y = middle * 2; y >= 0; y -= .2f) {
                float now = clamp.wrung(by).warp(frame, new Vector3f(half * .5f, y, -half * .7f)).y;
                assertTrue(now < above, "folds at " + y);
                above = now;
            }
        }
        assertTrue(SqueezeDeform.State.NONE.wrung(new SqueezeDeform.Wring(0, 0, .2f)).active());
        assertFalse(SqueezeDeform.State.NONE.wrung(SqueezeDeform.Wring.NONE).active());
    }

    @Test void splatsStayInPlaceAndOnlyRunTogetherWellInsideOneAnother() {
        var at = new io.github.longshou.mcyukkuri.motor.geom.Vec(0, 0, 0);
        var near = new io.github.longshou.mcyukkuri.motor.geom.Vec(.05, 0, 0);
        var beside = new io.github.longshou.mcyukkuri.motor.geom.Vec(.2, 0, 0);
        assertTrue(BodyEffectLook.absorbs(at, .4f, near, .2f));
        assertTrue(!BodyEffectLook.absorbs(at, .4f, beside, .2f) && !BodyEffectLook.absorbs(at, .2f, near, .4f));
        assertEquals(.5f, BodyEffectLook.absorbedSize(.4f, .3f), 1e-6f);
        assertEquals(1, BodyEffectLook.dried(0), 0);
        assertEquals(0, BodyEffectLook.dried(600), 0);
    }
}

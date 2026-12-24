package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import io.github.longshou.mcyukkuri.pose.TrunkBow.Held;
import io.github.longshou.mcyukkuri.pose.TrunkBow.Toward;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class TrunkBowTest {
    private static final Vector3f MOUTH = mouth("subspecies.json", "reimu_bean.mouth");
    private static final BodyShape BEAN = BodyShape.of("reimu_bean");

    private static Vector3f mouth(String file, String path) {
        var at = GeometryJson.read("yukkuri_presentation/" + file).field(path).getAsJsonArray();
        return new Vector3f(at.get(0).getAsFloat(), at.get(1).getAsFloat(), at.get(2).getAsFloat());
    }
    private static TrunkBow bean() { return TrunkBow.of(BEAN, MOUTH.y); }

    @Test void aRoundBodyHasNothingToBow() {
        for (var id : new String[]{"reimu", "marisa", "remilia"})
            assertNull(TrunkBow.of(BodyShape.of(id), mouth("living.json", "variants." + id + ".mouth").y), id);
        for (var id : new String[]{"reimu_sparse", "marisa_sparse"})
            assertNull(TrunkBow.of(BodyShape.of(id), mouth("subspecies.json", id + ".mouth").y), id);
    }

    @Test void theMouthGoesAsFarDownAsItIsWantedAndNoFurther() {
        var bow = bean();
        for (var toward : new Toward[]{Toward.PARTNER, Toward.GROUND}) {
            assertEquals(0, bow.reach(MOUTH, MOUTH.y, toward));
            for (float y = 8.5f; y >= 3.5f; y -= .5f) assertEquals(y, bow.place(bow.reach(MOUTH, y, toward), toward, MOUTH).y, .02f, toward + " " + y);
            // Food on the ground (.06 blocks) lies in reach of its bite, as wide as any grown body's (ItemContact: .12 blocks).
            assertTrue(bow.place(1, toward, MOUTH).y - .96f < .18f * 16 * .8f, toward.name());
        }
    }

    @Test void besideAPartnerItOnlySettles() {
        var bow = bean();
        var low = bow.place(1, Toward.SIDE, MOUTH);
        assertEquals(MOUTH.y - (float) BEAN.height() / 7, low.y, 1e-3f);
        assertEquals(MOUTH.z, low.z, 1e-3f);
    }

    /** A body of loose points, each on a bone of its own below the root, bowed {@code way} down. */
    private static Vector3f[] bowed(TrunkBow bow, Held held, Vector3f... rest) {
        var bones = new Rig.Bone[rest.length + 1];
        bones[0] = new Rig.Bone("root", -1, 0, 0, 0);
        for (int i = 0; i < rest.length; i++) bones[i + 1] = new Rig.Bone("b" + i, 0, rest[i].x, rest[i].y, rest[i].z);
        var world = Rig.matrices(bones.length);
        bow.apply(bones, world, 0, held);
        var out = new Vector3f[rest.length];
        for (int i = 0; i < rest.length; i++) out[i] = world[i + 1].transformPosition(new Vector3f(rest[i]));
        return out;
    }

    @Test void itStandsOnTheFrontEdgeOfItsFootAndTheFaceGoesAlong() {
        // The front edge of the foot, its back, and the mouth.
        var edge = new Vector3f(0, 0, -2.94f);
        var heel = new Vector3f(0, 0, 2.54f);
        float raised = 0;
        for (float way = .1f; way <= 1.01f; way += .1f) {
            var bow = bean();
            var at = bowed(bow, Held.at(Toward.GROUND, way), edge, heel, MOUTH);
            assertEquals(0, at[0].y, .02f, "front edge at " + way);
            assertTrue(at[1].y >= raised - 1e-4f, "heel at " + way);
            raised = at[1].y;
            // The small one's partner and a dish are met with the whole foot on the ground, or nearly.
            if (way < .45f) assertEquals(0, raised, .02f, "flat at " + way);
            assertEquals(0, at[2].distance(bow.face(new Matrix4f(), MOUTH.y).transformPosition(new Vector3f(MOUTH))), .02f, "held things at " + way);
            assertEquals(0, at[2].distance(bean().place(way, Toward.GROUND, MOUTH)), .02f, "mouth at " + way);
        }
        assertTrue(raised > 2, "it rocks: " + raised);
    }

    @Test void itsSkinKeepsTheLightItHasUpright() {
        var bow = bean();
        bowed(bow, Held.at(Toward.GROUND, 0), MOUTH);
        assertNull(bow.upright());
        bowed(bow, Held.at(Toward.GROUND, 1), MOUTH);
        assertEquals(new Matrix4f(), bow.upright()[1]);
        var facing = new Vector3f(0, 0, -1);
        bow.light(facing, MOUTH.y);
        assertEquals(0, facing.distance(bow.face(new Matrix4f(), MOUTH.y).transformDirection(new Vector3f(0, 0, -1))), 1e-3f);
        var foot = new Vector3f(0, -1, 0);
        bow.light(foot, 0);
        assertTrue(foot.z > .4f, "the sole shows behind: " + foot);
    }

    @Test void aDeeperBowTakesLonger() {
        assertEquals(0, TrunkBow.Ease.ticks(Held.at(Toward.GROUND, 0)));
        int before = 0;
        for (float way = .1f; way <= 1.01f; way += .1f) {
            int ticks = TrunkBow.Ease.ticks(Held.at(Toward.GROUND, way));
            assertTrue(ticks >= before, way + ": " + ticks + " after " + before);
            before = ticks;
        }
        int small = TrunkBow.Ease.ticks(Held.at(Toward.GROUND, .25f));
        assertTrue(small >= 5 && small <= 7, "a small bow: " + small);
        assertTrue(before >= 10 && before <= 12, "the deepest: " + before);
    }

    @Test void itStartsAndStopsSoftlyAndTheTrunkFollowsTheBody() {
        var deep = Held.at(Toward.GROUND, 1);
        var ease = new TrunkBow.Ease();
        ease.next(Held.at(Toward.GROUND, 0), 0);
        var half = halfway(ease, deep, 0);
        assertEquals(deep, ease.held());
        assertTrue(half[1] - half[0] >= 1, "down: " + half[0] + " " + half[1]);
        half = halfway(ease, Held.at(Toward.GROUND, 0), 40);
        assertTrue(ease.held().upright());
        assertTrue(half[1] - half[0] >= 1, "up: " + half[0] + " " + half[1]);
    }
    /** Eases to {@code wanted} over 40 ticks from {@code start}; the ticks after which the body and the trunk have gone half their way. */
    private static double[] halfway(TrunkBow.Ease ease, Held wanted, double start) {
        double[] half = {Double.NaN, Double.NaN};
        var from = ease.held();
        float low = 0, lean = 0, faster = 0;
        for (double t = .25; t <= 40; t += .25) {
            var held = ease.next(wanted, start + t);
            float settled = Math.abs(held.low() - from.low()), leant = Math.abs(held.lean() - from.lean());
            assertTrue(settled >= low && leant >= lean, "it never turns back at " + t);
            assertTrue(Math.abs(leant - lean - faster) <= .01f, "no jerk at " + t);
            if (t == 1) assertTrue(settled < .05f && leant < .02f, "a soft start: " + held);
            if (Double.isNaN(half[0]) && settled >= .5f) half[0] = t;
            if (Double.isNaN(half[1]) && leant >= .5f) half[1] = t;
            faster = leant - lean;
            low = settled;
            lean = leant;
        }
        return half;
    }

    @Test void itGoesAsFastHoweverOftenItIsDrawn() {
        var often = new TrunkBow.Ease();
        var seldom = new TrunkBow.Ease();
        var upright = Held.at(Toward.PARTNER, 0);
        var deep = Held.at(Toward.PARTNER, 1);
        often.next(upright, 0);
        seldom.next(upright, 0);
        for (int tick = 1; tick <= 14; tick++) {
            for (int i = 1; i <= 10; i++) often.next(deep, tick - 1 + i / 10.0);
            seldom.next(deep, tick);
            assertEquals(often.held().low(), seldom.held().low(), .03f, "body at " + tick);
            assertEquals(often.held().lean(), seldom.held().lean(), .03f, "trunk at " + tick);
        }
        // Drawn again after a while it is there at once.
        assertEquals(upright, often.next(upright, 400));
    }

    @Test void itComesUpBeforeItTurnsToSomethingElse() {
        var ease = new TrunkBow.Ease();
        var food = Held.at(Toward.GROUND, 1);
        ease.next(Held.at(Toward.PARTNER, 1), 0);
        double now = 0;
        while (ease.held().toward() == Toward.PARTNER && now < 30) ease.next(food, now += .5);
        assertEquals(Toward.GROUND, ease.held().toward());
        assertTrue(ease.held().lean() <= .1f, "up to " + ease.held());
        for (int i = 0; i < 60; i++) ease.next(food, now += .5);
        assertEquals(food, ease.held());
    }
}

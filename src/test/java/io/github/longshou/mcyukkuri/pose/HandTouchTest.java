package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.HandTouch.Kind;
import io.github.longshou.mcyukkuri.pose.HandTouch.Place;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class HandTouchTest {
    private static final float HALF = HandArmMath.ARM_HALF, PAD = .002f;
    private static final HandTouch.From RIGHT = HandTouch.From.of(1, 0, 0, 1);

    /** A bun of this half width with its feet at y = 0 and its face to -Z, with a hat that comes to a point when asked for. */
    private static HandTouch.Surface bun(float half, boolean pointed) {
        var points = new ArrayList<Float>();
        int rings = 48, turns = 96;
        for (int i = 0; i <= rings; i++) for (int k = 0; k < turns; k++) {
            double lat = Math.PI * i / rings, lon = 2 * Math.PI * k / turns;
            // Flat-sided like the drawn body: a superellipsoid.
            points.add(half * root(Math.sin(lat)) * root(Math.cos(lon)));
            points.add(.8f * half + .8f * half * root(Math.cos(lat)));
            points.add(.9f * half * root(Math.sin(lat)) * root(Math.sin(lon)));
        }
        if (pointed) for (int i = 0; i <= 40; i++) for (int k = 0; k < turns; k++) {
            float r = half * 1.3f * (1 - i / 40f), y = 1.5f * half + 2.2f * half * i / 40f;
            points.add(r * (float) Math.cos(2 * Math.PI * k / turns));
            points.add(y);
            points.add(r * (float) Math.sin(2 * Math.PI * k / turns));
        }
        var out = new float[points.size()];
        for (int i = 0; i < out.length; i++) out[i] = points.get(i);
        return new HandTouch.Surface(out, out.length / 3);
    }
    private static float root(double v) { return (float) (Math.signum(v) * Math.sqrt(Math.abs(v))); }
    private static HandTouch.Frame frame(float half) {
        return new HandTouch.Frame(new Vector3f(0, .8f * half, 0), new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1), half, .8f * half, .9f * half);
    }

    /** How deep the deepest point of the surface is in the arm, and how near the nearest comes to it (block lengths). */
    private static float[] depthAndGap(HandTouch.Surface drawn, HandTouch.Rest rest, float length) {
        float deep = 0, gap = Float.POSITIVE_INFINITY;
        for (int i = 0; i < drawn.count(); i++) {
            var q = rest.turn().transformTranspose(new Vector3f(drawn.points()[i * 3], drawn.points()[i * 3 + 1], drawn.points()[i * 3 + 2]).sub(rest.tip()));
            float dx = Math.abs(q.x) - HALF, dz = Math.abs(q.z) - HALF, dy = Math.max(q.y, -length - q.y);
            if (dx < 0 && dy < 0 && dz < 0) deep = Math.max(deep, Math.min(-dx, Math.min(-dy, -dz)));
            else gap = Math.min(gap, new Vector3f(Math.max(0, dx), Math.max(0, dy), Math.max(0, dz)).length());
        }
        return new float[]{deep, gap};
    }

    @Test void theHandNeitherFloatsNorGoesIntoTheBodyAtAnySizePlaceOrMoment() {
        for (float half : new float[]{.07f, .12f, .2f, .32f, .45f, .62f}) for (boolean pointed : new boolean[]{false, true}) {
            var drawn = bun(half, pointed);
            var body = frame(half);
            for (var kind : List.of(Kind.STROKE, Kind.WIPE, Kind.KNEAD)) for (float side : new float[]{-1, 1}) for (int turned = 0; turned < 360; turned += 45) {
                var place = kind != Kind.WIPE ? HandTouch.strokePlace(drawn, body, HALF) : Place.CHEEK;
                var course = WipeCourse.over(List.of(new WipeCourse.Area(turned - 180, 20)), pointed, Math.cos(Math.toRadians(turned)) > .5);
                // The player stands this much round it from its face.
                float sin = (float) Math.sin(Math.toRadians(turned)), cos = (float) Math.cos(Math.toRadians(turned));
                var from = HandTouch.From.of(side * cos, -side * sin, sin, cos);
                var shoulder = new Vector3f(side * .55f * cos + 1.3f * sin, place == Place.CROWN ? 1.1f : .75f, side * .55f * sin - 1.3f * cos);
                for (float t = kind.reach; t <= kind.reach + kind.stay; t += .5f) {
                    var spot = kind == Kind.WIPE ? HandTouch.spot(course, from, t, body) : HandTouch.spot(kind, place, from, t, body, new Vector3f());
                    var rest = HandTouch.rest(drawn, spot, shoulder, HALF, HALF, PAD);
                    var met = depthAndGap(drawn, rest, rest.tip().distance(shoulder) * .6f);
                    String where = kind + " " + place + " half=" + half + " pointed=" + pointed + " side=" + side + " turned=" + turned + " t=" + t;
                    assertTrue(met[0] <= .004f, where + " goes in " + met[0]);
                    assertTrue(met[1] <= .02f, where + " floats " + met[1]);
                }
            }
        }
    }

    @Test void anEvenCrownIsStrokedOnTopAndOneUnderAPointedHatOrSmallerThanTheHandOnTheCheek() {
        assertEquals(Place.CHEEK, HandTouch.strokePlace(bun(.09f, false), frame(.09f), HALF));
        assertEquals(Place.CROWN, HandTouch.strokePlace(bun(.4f, false), frame(.4f), HALF));
        assertEquals(Place.CHEEK, HandTouch.strokePlace(bun(.4f, true), frame(.4f), HALF));
    }

    @Test void theHandAndTheBodyNeverJump() {
        for (var kind : Kind.values()) for (var place : Place.values()) for (float welcome : new float[]{-1, -.4f, .4f, 1}) {
            var last = HandTouch.lean(kind, place, RIGHT, welcome, 0);
            float share = 0;
            for (float t = .25f; t <= HandTouch.lasts(kind) + 1; t += .25f) {
                var lean = HandTouch.lean(kind, place, RIGHT, welcome, t);
                String where = kind + " " + place + " welcome=" + welcome + " t=" + t;
                assertTrue(Math.abs(lean.side() - last.side()) < .02f && Math.abs(lean.front() - last.front()) < .02f && Math.abs(lean.rise() - last.rise()) < .012f,
                        where + " " + last + " -> " + lean);
                assertTrue(Math.hypot(lean.side(), lean.front()) < Math.tan(Math.toRadians(12)), where + " leans too far " + lean);
                float next = HandTouch.share(kind, t);
                assertTrue(Math.abs(next - share) < .08f, where + " arm " + share + " -> " + next);
                share = next;
                last = lean;
            }
            assertTrue(last.still() || Math.abs(last.side()) + Math.abs(last.front()) + last.rise() < .001f, kind + " is over: " + last);
        }
    }

    @Test void oneThatLikesTheHandComesToItAndOneThatFearsItIsOffBeforeItLands() {
        float landing = Kind.STROKE.reach, middle = landing + 7;
        assertTrue(HandTouch.lean(Kind.STROKE, Place.CHEEK, RIGHT, .8f, middle).side() > .03f);
        assertTrue(HandTouch.lean(Kind.STROKE, Place.CHEEK, RIGHT, -.8f, landing - 1).side() < -.06f);
        assertTrue(HandTouch.lean(Kind.STROKE, Place.CROWN, RIGHT, 1, middle).rise() > .02f, "it reaches up to the hand");
        float gone = landing + Kind.STROKE.stay + 4;
        assertTrue(HandTouch.lean(Kind.STROKE, Place.CROWN, RIGHT, 1, gone).front() > .02f, "it goes after the hand that leaves");
    }

    @Test void aWipeRubsWhereTheDirtIsAndNeverJumps() {
        var dirt = List.of(new WipeCourse.Area(-40, 10), new WipeCourse.Area(170, 0));
        for (boolean brim : new boolean[]{false, true}) {
            var course = WipeCourse.over(dirt, brim, true);
            assertEquals(3, course.areas.size());
            assertTrue(Math.abs(course.areas.get(0).turn() + 40) < 5, "the first place is the dirt: " + course.areas);
            float strokes = 0, last = 0, wrung = 0;
            var before = course.at(0);
            for (float s = .25f; s <= WipeCourse.TICKS; s += .25f) {
                var at = course.at(s);
                assertTrue(Math.hypot(at.turn() - before.turn(), at.up() - before.up()) < 9, "the cloth jumps at " + s + " " + before + " -> " + at);
                assertTrue(at.turn() >= -WipeCourse.REAR - .1f && at.turn() <= WipeCourse.FACING + .1f && at.up() >= WipeCourse.LOWEST - .1f, "out of reach " + at);
                if (brim) assertTrue(at.up() <= 9, "into the hat " + at);
                if (last * at.turning() < 0) strokes++;
                if (at.turning() != 0) last = at.turning();
                wrung = Math.max(wrung, at.wrung());
                before = at;
            }
            assertTrue(strokes >= 9, "only " + strokes + " turns of the cloth");
            assertTrue(wrung > .95f, "it is never wrung");
            float gone = course.passes(dirt.get(0));
            assertTrue(gone > 4 && gone < 20, "the dirt goes under the first rubbing, at " + gone);
        }
    }

    @Test void theClothLiesOnTheSkinAndNotInIt() {
        for (float half : new float[]{.2f, .32f, .45f}) {
            var drawn = bun(half, false);
            var body = frame(half);
            var course = WipeCourse.over(List.of(), false, true);
            var cloth = new ClothDrape();
            for (float t = Kind.WIPE.reach; t < Kind.WIPE.reach + WipeCourse.TICKS; t += 2) {
                if (course.at(t - Kind.WIPE.reach).wrung() > 0) continue;
                var spot = HandTouch.spot(course, RIGHT, t, body);
                var rest = HandTouch.rest(drawn, spot, new Vector3f(.6f, .8f, -1.2f), HALF, HALF, PAD);
                var middle = new Vector3f(rest.tip()).fma(-HALF, spot.out());
                cloth.lay(drawn, middle, spot.out(), rest.turn().getColumn(1, new Vector3f()), new Vector3f(), 0);
                float deepest = 0;
                for (var at : cloth.points) {
                    float x = Math.abs(at.x) / half, y = Math.abs(at.y - .8f * half) / (.8f * half), z = Math.abs(at.z) / (.9f * half);
                    // Inside the bun: how far in, of its half width.
                    deepest = Math.max(deepest, (1 - (float) Math.pow(Math.pow(x, 4) + Math.pow(y, 4) + Math.pow(z, 4), .25)) * half);
                }
                assertTrue(deepest < .02f, "half=" + half + " t=" + t + " the cloth is " + deepest + " in the skin");
            }
        }
    }

    @Test void theSkinGivesUnderTheHandAndNowhereElse() {
        var press = new SqueezeDeform.Press(new Vector3f(6.4f, 4.8f, 0), new Vector3f(1, 0, 0), .6f, new Vector3f(0, 0, .5f), 3);
        var state = SqueezeDeform.State.NONE.under(press);
        var frame = SqueezeDeform.Frame.STANDARD;
        var under = state.warp(frame, new Vector3f(6.4f, 4.8f, 0));
        assertTrue(under.x < 6 && under.z > .4f, "in and along under the hand: " + under);
        assertTrue(state.warp(frame, new Vector3f(6.4f, 4.8f, 3.2f)).x > 6.5f, "it stands up round the hand");
        assertEquals(0, state.warp(frame, new Vector3f(-6.4f, 4.8f, 0)).distance(-6.4f, 4.8f, 0), 1e-4f);
        assertEquals(0, state.warp(frame, new Vector3f(0, 4.8f, -5)).distance(0, 4.8f, -5), .12f);
    }

    @Test void aKneadingHandPressesSeveralTimesAndLetsGoBetween() {
        int presses = 0;
        boolean down = false;
        for (float t = 0; t <= Kind.KNEAD.total(); t += .25f) {
            float p = HandTouch.pressed(t);
            if (!down && p > .7f) { presses++; down = true; }
            if (p < .1f) down = false;
        }
        assertTrue(presses >= 4, presses + " presses");
        assertEquals(0, HandTouch.pressed(Kind.KNEAD.total()));
    }
}

package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.function.Predicate;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A child comes out where the navel is and only ever goes on, whichever way the birth was drawn; the server's place of its birth is where it is drawn last. */
class BirthOpeningTest {
    private static final float SIZE = .185f;

    private record CachedModel(float[] vertices, int[] bodyParts, int[] seenBody, int[] seenOther, float height, float top) {}
    private static final java.util.Map<String, CachedModel> MODELS = new java.util.HashMap<>();
    private static final java.util.Map<String, BellySkin> SKINS = new java.util.HashMap<>();
    private static final java.util.Map<String, BirthOpening.Unborn> UNBORN = new java.util.HashMap<>();

    private static CachedModel model(String id) throws IOException {
        var cached = MODELS.get(id);
        if (cached != null) return cached;
        JsonObject data;
        try (var in = BirthOpeningTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
            data = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        var verts = Rig.floats(data.getAsJsonArray("vertices"));
        Predicate<String> seen = name -> !name.startsWith("mamu") && !name.startsWith("peni") && !name.contains("puff");
        float top = 0;
        for (int i = 1; i < verts.length; i += 8) top = Math.max(top, verts[i]);
        cached = new CachedModel(verts, parts(data, LeashRing::bodySurface),
                parts(data, name -> seen.test(name) && LeashRing.bodySurface(name)),
                parts(data, name -> seen.test(name) && !LeashRing.bodySurface(name)),
                (float) BodyShape.of(id).height(), top);
        MODELS.put(id, cached);
        return cached;
    }

    private static int[] parts(JsonObject model, Predicate<String> chosen) {
        var out = new ArrayList<Integer>();
        for (var raw : model.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            if (chosen.test(part.get("name").getAsString())) { out.add(part.get("start").getAsInt()); out.add(part.get("count").getAsInt()); }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The bounds of the child drawn at this frame: how low, how high, how far ahead. */
    private static final class Seen {
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE, front = Float.MAX_VALUE, back = -Float.MAX_VALUE;
        void add(Vector3f p) { low = Math.min(low, p.y); high = Math.max(high, p.y); front = Math.min(front, p.z); back = Math.max(back, p.z); }
    }

    private static Seen draw(BirthWay way, String mother, String born, float frame, BirthCourse course, float end) throws IOException {
        var data = model(mother);
        var shape = Belly.of(mother);
        var root = way == BirthWay.SQUEEZED ? BirthWay.root(mother, way.clip("labor"), frame) : new Matrix4f();
        float belly = BirthClock.belly(0, 1, frame), contraction = BirthClock.contraction(frame);
        var press = course == null ? null : course.press(frame);
        var skin = SKINS.computeIfAbsent(mother, key -> new BellySkin(data.vertices, data.bodyParts, shape));
        var back = new Matrix4f(root).invert();
        var verts = data.vertices;
        skin.pose(belly, (i, p) -> root.transformPosition(p.set(verts[i * 8], verts[i * 8 + 1], verts[i * 8 + 2])),
                (p, rest, first) -> shape.swell(p, rest, root, back, belly, contraction, Belly.Layer.SKIN, null),
                (p, rest, first) -> shape.swell(back.transformPosition(p), rest, belly, contraction, Belly.Layer.SKIN), (i, p) -> p.set(0, 0, -1));
        skin.press(press == null ? null : new SoftSkin(shape, press).on(root));
        var surface = new BellySurface().begin(root);
        skin.lie(first -> false, surface);
        var peer = model(born);
        var mesh = UNBORN.computeIfAbsent(way.id + "\0" + born, key -> BirthOpening.unborn(way, peer.vertices, peer.seenBody, peer.seenOther, peer.height));
        var opening = new BirthOpening(way, shape, surface, root, belly, contraction, frame, press, new BirthOpening.Child(mesh, peer.height, SIZE, end, -12, .25f, course), 1);
        var out = new Seen();
        opening.child((points, light, uv) -> { for (var p : points) out.add(p); });
        return out;
    }

    @Test void whereTheMarkPartsTheChildComesOutUnderItsEdgeAndGoesDown() throws IOException {
        for (var id : new String[]{"reimu", "remilia", "reimu_deibu"}) for (var born : new String[]{"reimu", "marisa"}) {
            var shape = Belly.of(id);
            float edge = shape.edge(1, 0), top = model(born).top, feet = Float.MAX_VALUE;
            float end = Math.max(.25f, edge - top * SIZE);
            for (int frame = 32; frame < 92; frame += 4) {
                var seen = draw(BirthWay.PARTED, id, born, frame, null, end);
                var name = id + " " + born + " " + frame;
                assertTrue(seen.high <= edge + .4f, "over the opening " + name + " " + seen.high + " " + edge);
                // It rides up a little with the belly when she stops pressing.
                assertTrue(seen.low <= feet + .2f, "upwards " + name);
                feet = Math.min(feet, seen.low);
            }
        }
    }

    @Test void squeezedOutItOnlyEverComesFurtherAndIsBornWhereItIsDrawn() throws IOException {
        for (var id : new String[]{"reimu", "remilia", "marisa"}) for (var born : new String[]{"reimu", "marisa"}) {
            var shape = BodyShape.of(born);
            var course = BirthCourse.of(BirthWay.SQUEEZED, id, "labor_squeezed", SIZE, (float) shape.height(), 0, 1);
            float ahead = Float.MAX_VALUE;
            for (float frame = 28; frame < 92; frame += .25f) {
                float middle = course.middle(frame);
                assertTrue(middle <= ahead + 1e-3f, id + " " + born + " goes back at " + frame);
                ahead = middle;
            }
            var at = course.release((float) shape.front());
            var last = draw(BirthWay.SQUEEZED, id, born, 91.99f, course, 0);
            assertEquals(last.low, at.y, .3f, id + " " + born + " height");
            assertEquals((last.front + last.back) / 2, at.z, .6f, id + " " + born + " distance");
            assertTrue(at.y > 0, id + " " + born + " under the floor " + at.y);
        }
    }

    /** A point of her drawn skin: on her crown, on her cheek and beside the opening. */
    private static Vector3f[] felt(String id, BirthCourse course, float frame) {
        var shape = Belly.of(id);
        var root = BirthWay.root(id, "labor_squeezed", frame);
        var skin = new SoftSkin(shape, course.press(frame)).on(root);
        float belly = BirthClock.belly(frame > BirthWay.BORN ? 1 : 0, 1, frame), contraction = BirthClock.contraction(frame);
        var out = new Vector3f[3];
        float[][] rest = {{0, 12, 0}, {3, 7, 0}, {2, 3.5f, 0}};
        for (int i = 0; i < 3; i++) {
            float y = rest[i][1] * shape.tall();
            out[i] = new Vector3f(rest[i][0], y, i == 0 ? 0 : shape.profile(y, belly, contraction));
            root.transformPosition(out[i]);
            skin.posed(out[i]);
        }
        return out;
    }

    /** The user saw a jump there 12-27: from the last press to the breath after it no part of her moves more than a third of a unit in a tick. */
    @Test void sheGoesOnSmoothlyWhenTheSqueezedChildIsOut() {
        for (var id : new String[]{"reimu", "remilia", "flandre", "marisa", "chen", "alice", "patchouli", "myon"}) {
            var course = BirthCourse.of(BirthWay.SQUEEZED, id, "labor_squeezed", SIZE, (float) BodyShape.of("reimu").height(), 0, 1);
            var before = felt(id, course, 80);
            for (float frame = 81; frame <= 120; frame++) {
                var now = felt(id, course, frame);
                for (int i = 0; i < 3; i++) assertTrue(now[i].distance(before[i]) < .36f, id + " point " + i + " at " + frame + " moves " + now[i].distance(before[i]));
                before = now;
            }
        }
    }
}

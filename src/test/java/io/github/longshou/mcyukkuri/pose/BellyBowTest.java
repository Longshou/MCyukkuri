package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import io.github.longshou.mcyukkuri.pose.TrunkBow.Held;
import io.github.longshou.mcyukkuri.pose.TrunkBow.Toward;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The bow over a belly: the lifted mouth comes down as low as it does without one, and the belly stays on its foot. */
class BellyBowTest {
    private static final float[] AMOUNTS = {.1f, .25f, .5f, .75f, 1};
    private static final String[] MODELS = {"reimu", "marisa", "remilia", "reimu_bean"};

    private static Vector3f mouth(String id) {
        var at = id.contains("_") ? GeometryJson.read("yukkuri_presentation/subspecies.json").field(id + ".mouth").getAsJsonArray()
                : GeometryJson.read("yukkuri_presentation/living.json").field("variants." + id + ".mouth").getAsJsonArray();
        return new Vector3f(at.get(0).getAsFloat(), at.get(1).getAsFloat(), at.get(2).getAsFloat());
    }

    @Test void theMouthComesDownAsLowAsWithoutABelly() {
        for (var id : MODELS) for (float amount : AMOUNTS) {
            var belly = Belly.of(id);
            var shape = BodyShape.of(id);
            var rest = mouth(id);
            var bow = TrunkBow.of(shape, belly, amount, rest);
            var lifted = new Vector3f(rest);
            belly.swell(lifted, amount, 0, Belly.Layer.FACE);
            var plain = TrunkBow.of(shape, rest.y);
            float want = plain == null ? rest.y : plain.place(1, Toward.GROUND, rest).y, way = bow.reach(lifted, 0, Toward.GROUND);
            assertEquals(want, bow.place(way, Toward.GROUND, lifted).y, .05f, id + " " + amount);
            var world = Rig.matrices(1);
            bow.apply(new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0)}, world, 0, Held.at(Toward.GROUND, way));
            assertTrue(world[0].m11() > Math.cos(Math.toRadians(39)), "the face stays in sight " + id + " " + amount);
        }
    }

    @Test void theHeadGoesWithTheRootAndTheBellyStaysOnItsFoot() {
        var bones = new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0)};
        for (var id : MODELS) for (float amount : AMOUNTS) for (float way = .2f; way <= 1.01f; way += .2f) {
            var belly = Belly.of(id);
            var rest = mouth(id);
            var bow = TrunkBow.of(BodyShape.of(id), belly, amount, rest);
            var world = Rig.matrices(1);
            var held = Held.at(Toward.GROUND, way);
            bow.apply(bones, world, 0, held);
            var name = id + " " + amount + " " + way;
            var face = new Vector3f(rest);
            belly.swell(face, amount, 0, Belly.Layer.FACE);
            float groundWay = bow.reach(face, 0, Toward.GROUND);
            var placed = bow.place(way, Toward.GROUND, face);
            assertEquals(0, placed.distance(world[0].transformPosition(new Vector3f(face))), .02f, "mouth " + name);
            assertTrue(world[0].m11() > .2f, "head never turns upside down " + name);
            var back = new Matrix4f(world[0]).invert();
            for (int r = 0; r < belly.rest.length; r++) for (var point : belly.rest[r]) {
                var plain = new Vector3f(point);
                belly.swell(plain, amount, 0, Belly.Layer.SKIN);
                var bowed = world[0].transformPosition(new Vector3f(point));
                belly.swell(bowed, point, world[0], back, amount, 0, Belly.Layer.SKIN, bow);
                assertTrue(bowed.y >= 0, "under the floor " + name);
                if (r > 0 && way <= groundWay + 1e-4f) assertTrue(bowed.y > .05f, "belly ring folded onto floor " + name + " r=" + r);
                // The sole stays on the ground, spreading a little and never carried off with the head.
                if (point.y == 0 && point.x == 0) assertTrue(Math.abs(bowed.z - plain.z) < Math.abs(plain.z) * .25f && bowed.y < .02f, "foot " + name + " " + plain + " " + bowed);
            }
        }
    }
}

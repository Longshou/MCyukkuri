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

/** A child comes out where the navel is, under the edge of the opening, and only ever goes down on its way. */
class BirthOpeningTest {
    private static JsonObject model(String id) throws IOException {
        try (var in = BirthOpeningTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static int[] parts(JsonObject model, Predicate<String> chosen) {
        var out = new ArrayList<Integer>();
        for (var raw : model.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            if (chosen.test(part.get("name").getAsString())) { out.add(part.get("start").getAsInt()); out.add(part.get("count").getAsInt()); }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** A version's skin is cut into small cells and stands out: seen from the front it still covers all of her, but for the hole the present one has too. */
    @Test void theMouldedSkinHasNoGaps() throws IOException {
        var row = new BirthShow(JsonParser.parseString("""
                {"progress": [[28, 0], [60, 0.6], [92, 1]],
                 "skin": {"firm": [[0, 1]], "firm_wide": 4.4, "lump": [[0, 0.8]], "lump_wide": 1.7, "lump_x": 1, "lump_y": -0.5,
                          "pleats": 6, "pleat": [[0, 0.4]], "pleat_wide": 2, "twist": 1, "shade": 1}}""").getAsJsonObject());
        var model = model("reimu");
        var mesh = Rig.floats(model.getAsJsonArray("vertices"));
        var shape = Belly.of("reimu");
        var skin = new BellySkin(mesh, parts(model, LeashRing::bodySurface), shape).ordinary();
        var base = BirthOpening.mesh(mesh, parts(model, name -> name.equals("mamu_base")));
        var ink = BirthOpening.mesh(mesh, parts(model, name -> name.equals("mamu_mark")));
        var at = BodyShape.of("reimu").outlet();
        var site = new Vector3f((float) at.x(), (float) at.y(), (float) at.z());
        var born = BirthOpening.mesh(mesh, parts(model, name -> !name.startsWith("mamu") && !name.startsWith("peni") && !name.contains("puff")));
        for (float frame : new float[]{10, 40, 60}) {
            float progress = row.progress(frame);
            var child = new BirthOpening.Child(born, (float) BodyShape.of("reimu").height(), .14f, progress, progress > 0, 1, -12, .25f);
            var plain = new BirthOpening(shape, skin, base, ink, site, 1, 0, child, 1);
            var shown = new BirthOpening(shape, skin, base, ink, site, 1, 0, child, 1, row, frame);
            float[] area = {0, 0, 0};
            for (int i = 0; i < 2; i++) {
                var opening = i == 0 ? plain : shown;
                opening.follow(new Matrix4f());
                for (int k = 0; k < skin.length; k += 24) {
                    var points = new Vector3f[3];
                    for (int c = 0; c < 3; c++) shape.swell(points[c] = new Vector3f(skin[k + c * 8], skin[k + c * 8 + 1], skin[k + c * 8 + 2]), 1, 0, Belly.Layer.SKIN);
                    float whole = area(points[0], points[1], points[2]);
                    if (whole >= 0) continue; // the front looks along -z
                    int side = i;
                    if (i == 0) area[2] += whole;
                    if (!opening.cut(points, null, new float[6], 1, 1, 1, piece -> {
                        for (int c = 1; c + 1 < piece.size(); c++) area[side] += area(piece.getFirst().point(), piece.get(c).point(), piece.get(c + 1).point());
                    })) area[side] += whole;
                }
            }
            assertEquals(area[0], area[1], .02f, "a gap at " + frame);
            assertEquals(progress > 0, area[2] - area[0] < -.05f, "the hole at " + frame);
        }
    }

    private static float area(Vector3f a, Vector3f b, Vector3f c) { return ((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)) / 2; }

    @Test void theChildComesOutUnderTheEdgeAndGoesDown() throws IOException {
        for (var id : new String[]{"reimu", "remilia", "reimu_deibu"}) {
            var model = model(id);
            var mesh = Rig.floats(model.getAsJsonArray("vertices"));
            var shape = Belly.of(id);
            var skin = new BellySkin(mesh, parts(model, LeashRing::bodySurface), shape).ordinary();
            var base = BirthOpening.mesh(mesh, parts(model, name -> name.equals("mamu_base")));
            var ink = BirthOpening.mesh(mesh, parts(model, name -> name.equals("mamu_mark")));
            var at = BodyShape.of(id).outlet();
            var site = new Vector3f((float) at.x(), (float) at.y(), (float) at.z());
            for (var born : new String[]{"reimu", "marisa", "flandre"}) {
                var peer = model(born);
                var child = BirthOpening.mesh(Rig.floats(peer.getAsJsonArray("vertices")), parts(peer, name -> !name.startsWith("mamu") && !name.startsWith("peni") && !name.contains("puff")));
                float edge = shape.edge(1, 0), top = 0, feet = Float.MAX_VALUE;
                for (int i = 1; i < child.length; i += 8) top = Math.max(top, child[i]);
                float end = Math.max(.25f, edge - top * .19f);
                for (int step = 1; step <= 20; step++) {
                    var opening = new BirthOpening(shape, skin, base, ink, site, 1, 0,
                            new BirthOpening.Child(child, (float) BodyShape.of(born).height(), .19f, step / 20f, true, end, -12, .25f), 1);
                    opening.follow(new Matrix4f());
                    float[] out = {-Float.MAX_VALUE, Float.MAX_VALUE};
                    opening.child(piece -> { for (var v : piece) { out[0] = Math.max(out[0], v.point().y); out[1] = Math.min(out[1], v.point().y); } });
                    var name = id + " " + born + " " + step;
                    assertTrue(out[0] <= edge + .3f, "over the opening " + name + " " + out[0] + " " + edge);
                    assertTrue(out[1] <= feet + .02f, "upwards " + name);
                    feet = Math.min(feet, out[1]);
                }
                assertEquals(end, feet, .1f, id + " " + born);
            }
        }
    }
}

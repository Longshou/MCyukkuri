package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BellySkinTest {
    /** A wound's triangle is laid on the skin whole: its pieces cover it once, and lie out where the belly is drawn. */
    @Test void whatLiesOnTheSkinIsCoveredOnceAndGoesOutWithTheBelly() throws IOException {
        for (String id : new String[]{"reimu", "marisa", "remilia"}) {
            float[] mesh;
            var parts = new ArrayList<Integer>();
            try (var in = BellySkinTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
                var data = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                mesh = Rig.floats(data.getAsJsonArray("vertices"));
                for (var raw : data.getAsJsonArray("parts")) {
                    var part = raw.getAsJsonObject();
                    if (LeashRing.bodySurface(part.get("name").getAsString())) { parts.add(part.get("start").getAsInt()); parts.add(part.get("count").getAsInt()); }
                }
            }
            var belly = Belly.of(id);
            var skin = new BellySkin(mesh, parts.stream().mapToInt(Integer::intValue).toArray(), belly);
            skin.pose(1, (i, out) -> out.set(mesh[i * 8], mesh[i * 8 + 1], mesh[i * 8 + 2]), (point, rest, first) -> belly.swell(point, 1, 0, Belly.Layer.SKIN),
                    (point, rest, first) -> belly.swell(point, 1, 0, Belly.Layer.SKIN),
                    (i, out) -> out.set(mesh[i * 8 + 5], mesh[i * 8 + 6], mesh[i * 8 + 7]));
            Vector3f[] points = {new Vector3f(), new Vector3f(), new Vector3f()}, light = {new Vector3f(), new Vector3f(), new Vector3f()};
            for (int p = 0; p < parts.size(); p += 2) for (int first = parts.get(p); first < parts.get(p) + parts.get(p + 1); first += 3) {
                var laid = skin.lay(first, new float[]{.8f, .1f, .1f}, new float[]{.1f, .8f, .1f}, new float[]{.1f, .1f, .8f});
                float area = 0;
                for (int piece = 0; piece < laid.on().length; piece++) {
                    float[] own = laid.own();
                    int at = piece * 9;
                    area += Math.abs((own[at + 4] - own[at + 1]) * (own[at + 8] - own[at + 2]) - (own[at + 5] - own[at + 2]) * (own[at + 7] - own[at + 1]));
                    skin.piece(laid, piece, points, light);
                    for (int i = 0; i < 3; i++) {
                        var rest = skin.on(first, .8f * own[at + i * 3] + .1f * (1 - own[at + i * 3]), .8f * own[at + i * 3 + 1] + .1f * (1 - own[at + i * 3 + 1]),
                                .8f * own[at + i * 3 + 2] + .1f * (1 - own[at + i * 3 + 2]));
                        belly.swell(rest, 1, 0, Belly.Layer.SKIN);
                        assertEquals(0, rest.distance(points[i]), .45f, id + " " + first);
                    }
                }
                assertEquals(1, area, .03f, id + " " + first);
            }
        }
    }
}

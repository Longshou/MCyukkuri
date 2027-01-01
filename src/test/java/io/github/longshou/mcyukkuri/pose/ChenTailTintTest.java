package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChenTailTintTest {
    @Test
    void onlyTheDarkTailSegmentsAreTintedAcrossAllOrdinaryModels() throws Exception {
        for (String id : new String[]{"chen", "chen_roundtail", "chen_longtail", "reimu", "marisa", "alice", "patchouli", "myon"}) {
            var dark = new HashMap<String, Integer>();
            if (id.startsWith("chen")) {
                for (String side : new String[]{"left", "right"})
                    for (int i = 0; i < 5; i++)
                        dark.put("chen_tail_" + side + i, i == 4 ? 0x4a79ac : 0x406998);
            }
            try (var stream = getClass().getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
                var model = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var value : model.getAsJsonArray("parts")) {
                    String part = value.getAsJsonObject().get("name").getAsString();
                    int expected = dark.getOrDefault(part, 0xffffff);
                    assertEquals(expected, ChenTailTint.apply(part, 0xffffff), id + ": " + part);
                    dark.remove(part);
                }
            }
            assertTrue(dark.isEmpty(), id + ": missing " + dark.keySet());
        }
    }

    @Test
    void surfaceShadingAppliesToBothFurAndWhiteTip() {
        assertEquals(0x313d42, ChenTailTint.apply("chen_tail_left0", 0xc49670));
        assertEquals(0xc49670, ChenTailTint.apply("chen_tail_left5", 0xc49670));
        assertEquals(0xc49670, ChenTailTint.apply("chen_tail_right6", 0xc49670));
    }

    @Test
    void aCutOrSubdividedNewbornKeepsTheOriginalTriangleColors() {
        float[] vertices = new float[3 * 24];
        for (int t = 0; t < 3; t++) {
            int start = t * 24;
            vertices[start + 8] = 4;
            vertices[start + 17] = 1;
            for (int k = 0; k < 3; k++) vertices[start + k * 8 + 3] = .25f * t;
        }
        // The body is last in the source mesh. The middle part is hidden.
        for (var way : new BirthWay[]{BirthWay.PARTED, BirthWay.SQUEEZED}) {
            var mesh = BirthOpening.unborn(way, vertices, new int[]{6, 3}, new int[]{0, 3}, 8);
            assertEquals(mesh.vertices().length / 24, mesh.sourceFirst().length);
            if (way == BirthWay.SQUEEZED) assertTrue(mesh.sourceFirst().length > 2);
            assertEquals(6, mesh.sourceFirst()[0]);
            assertEquals(0, mesh.sourceFirst()[mesh.sourceFirst().length - 1]);
            for (int n = 0; n < mesh.sourceFirst().length; n++)
                assertEquals(vertices[mesh.sourceFirst()[n] * 8 + 3], mesh.vertices()[n * 24 + 3]);
        }
    }
}

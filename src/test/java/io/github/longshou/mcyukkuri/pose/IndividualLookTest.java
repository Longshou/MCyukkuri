package io.github.longshou.mcyukkuri.pose;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.pose.IndividualLook.*;
import static org.junit.jupiter.api.Assertions.*;

class IndividualLookTest {
    @Test
    void theBasketAndBodyUseTheSameIdentity() {
        var seen = java.util.EnumSet.noneOf(IndividualLook.class);
        for (int n = 0; n < 32; n++) {
            UUID id = new UUID(0x539db710fe354a21L, 0xae39b20b3bcdf100L + n);
            var appearance = of("chen", id);
            assertEquals(appearance, of("chen", UUID.fromString(id.toString())));
            assertEquals(appearance, of("chen", id.hashCode()));
            seen.add(appearance);
            assertEquals(ORIGINAL, of("chen_longtail", id));
            assertEquals(ORIGINAL, of("chen_roundtail", id));
            assertEquals(ORIGINAL, of("remilia", id));
        }
        assertEquals(java.util.EnumSet.allOf(IndividualLook.class), seen);
        assertEquals(ORIGINAL, of("chen", null));
    }

    @Test
    void fiveSiblingsKeepTheirOwnCoatsAndSpeciesAfterSomeDetach() {
        int species = 0x92418;
        int types = species;
        UUID[] children = {new UUID(0, 2), new UUID(0, 3), new UUID(0, 1), new UUID(1, 1), new UUID(1, 3)};
        for (int i = 0; i < children.length; i++) types |= litterBits(i, children[i]);
        assertEquals(species, types & 0xfffff);
        for (int i = 0; i < children.length; i++)
            assertEquals(of("chen", children[i]), inLitter("chen", types, i));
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

    @Test
    void chenKeepsHerHairAndEarsButAlwaysHasTwoBlackWhiteTippedTails() {
        for (String model : new String[]{"chen", "chen_roundtail", "chen_longtail"}) {
            for (var look : IndividualLook.values()) for (String side : new String[]{"left", "right"}) {
                for (String part : new String[]{"chen_bang_1", "chen_cap", "chen_crown", "chen_back", "chen_ear_block_" + side + "0"})
                    assertEquals(UNCHANGED, look.tint(model, part));
                for (int i = 0; i < 7; i++) {
                    int color = look.tint(model, "chen_tail_" + side + i);
                    assertEquals(i >= 5 ? UNCHANGED : i == 4 ? 0x4a79ac : 0x406998, color);
                }
            }
        }
    }

    @Test
    void allSixCommonSpeciesHaveThreeDistinctLooksWithoutRecoloringTheirHair() throws Exception {
        for (String id : new String[]{"reimu", "marisa", "alice", "patchouli", "chen", "myon"}) {
            var signatures = new java.util.HashSet<java.util.List<Integer>>();
            try (var stream = getClass().getResourceAsStream("/assets/mcyukkuri/yukkuri/" + id + ".json")) {
                var model = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
                for (var look : IndividualLook.values()) {
                    var signature = new java.util.ArrayList<Integer>();
                    for (var value : model.getAsJsonObject().getAsJsonArray("parts")) {
                        String part = value.getAsJsonObject().get("name").getAsString();
                        int tint = look.tint(id, part);
                        signature.add(tint);
                        if (part.startsWith("face_") || part.startsWith("rounded_")) assertEquals(UNCHANGED, tint, part);
                        if (part.contains("hair") || part.contains("bang") || part.startsWith("braid_lock_core"))
                            assertTrue(tint == UNCHANGED || tint == OMIT, part);
                    }
                    assertTrue(signatures.add(signature), id + ": " + look);
                }
            }
        }
    }

    @Test
    void surfaceShadingStillAppliesToIndividualFur() {
        int dark = ORIGINAL.tint("chen", "chen_tail_left0");
        assertEquals(dark, modulate(dark, UNCHANGED));
        assertEquals(0xc49670, modulate(UNCHANGED, 0xc49670));
        assertEquals(0x313d42, modulate(dark, 0xc49670));
    }
}

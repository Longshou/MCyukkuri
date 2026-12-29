package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies every body model's standing pitch/presentation lift rests its body skin on the ground (pure JUnit, no MC). */
class StandingGroundLiftTest {
    private static JsonObject readJson(String resource) {
        try (var stream = StandingGroundLiftTest.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("Missing resource: " + resource);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> allModelIds() {
        var ids = new TreeSet<String>();
        ids.addAll(readJson("/assets/mcyukkuri/yukkuri_presentation/living.json").getAsJsonObject("variants").keySet());
        ids.addAll(readJson("/assets/mcyukkuri/yukkuri_presentation/subspecies.json").keySet());
        return List.copyOf(ids);
    }

    private static float[] vertices(JsonObject model) {
        var arr = model.getAsJsonArray("vertices");
        float[] out = new float[arr.size()];
        for (int i = 0; i < out.length; i++) out[i] = arr.get(i).getAsFloat();
        return out;
    }

    private static int[] skinRanges(JsonObject model) {
        var out = new ArrayList<Integer>();
        for (var raw : model.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            String name = part.get("name").getAsString();
            String anatomy = part.has("anatomy") ? part.get("anatomy").getAsString() : "";
            if (!anatomy.isEmpty() || !LeashRing.bodySurface(name) || name.contains("puff")) continue;
            out.add(part.get("start").getAsInt());
            out.add(part.get("count").getAsInt());
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int[] visibleRanges(JsonObject model, String id, boolean accessory) {
        var living = readJson("/assets/mcyukkuri/yukkuri_presentation/living.json").getAsJsonObject("variants");
        var sub = readJson("/assets/mcyukkuri/yukkuri_presentation/subspecies.json");
        var variant = living.has(id) ? living.getAsJsonObject(id) : sub.getAsJsonObject(id);
        var prefixes = new ArrayList<String>();
        for (var p : variant.getAsJsonArray("accessory_prefixes")) prefixes.add(p.getAsString());
        var out = new ArrayList<Integer>();
        for (var raw : model.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            String name = part.get("name").getAsString();
            String anatomy = part.has("anatomy") ? part.get("anatomy").getAsString() : "";
            if (!anatomy.isEmpty() || name.contains("puff") || name.startsWith("face_")) continue;
            if (!accessory && prefixes.stream().anyMatch(name::startsWith)) continue;
            out.add(part.get("start").getAsInt());
            out.add(part.get("count").getAsInt());
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static float minTransformedY(float[] vertices, int[] ranges, Matrix4f transform) {
        float min = Float.MAX_VALUE;
        var p = new Vector3f();
        for (int r = 0; r < ranges.length; r += 2) {
            int start = ranges[r], end = start + ranges[r + 1];
            for (int v = start; v < end; v++) {
                p.set(vertices[v * 8], vertices[v * 8 + 1], vertices[v * 8 + 2]).div(16f);
                min = Math.min(min, transform.transformPosition(p).y);
            }
        }
        return min;
    }

    @Test void standingPitchLiftGroundsBodySkinAcrossAllModelsAgesAndAngles() {
        var ids = allModelIds();
        assertEquals(24, ids.size(), "Expected all 24 body models from living.json + subspecies.json");
        int[] angles = {-50, -45, -40, -35, -30, -25, -20, -15, -10, -5, 0, 5, 10, 13, 15, 20, 25, 26, 30, 35, 40, 45, 50};
        float[] growthScales = {0.45f, 0.7f, 1.0f}; // baby, young, adult

        for (String id : ids) {
            var model = readJson("/assets/mcyukkuri/yukkuri/" + id + ".json");
            float[] verts = vertices(model);
            int[] skin = skinRanges(model);
            assertTrue(skin.length > 0, "Missing body_surface for " + id);
            float restMin = minTransformedY(verts, skin, new Matrix4f());

            for (float scale : growthScales) {
                for (int deg : angles) {
                    float lift = Overlays.standingPitchLift(verts, 8, skin, deg);
                    var m = new Matrix4f().scale(scale).translate(0f, lift, 0f).rotateX((float) Math.toRadians(deg));
                    float posedMin = minTransformedY(verts, skin, m);
                    assertEquals(restMin * scale, posedMin, 1e-4f,
                            () -> id + " scale=" + scale + " pitch=" + deg + " lift=" + lift);
                }
            }
        }
    }

    @Test void kotatsuAndLongtailDoNotFloatOnQuiltOrTailWhenLeaningBack() {
        for (String id : List.of("marisa_kotatsu", "chen_longtail", "marisa_tsumuri", "patchouli")) {
            var model = readJson("/assets/mcyukkuri/yukkuri/" + id + ".json");
            float[] verts = vertices(model);
            int[] skin = skinRanges(model);
            float lift26 = Overlays.standingPitchLift(verts, 8, skin, 26f);
            var m = new Matrix4f().translate(0f, lift26, 0f).rotateX((float) Math.toRadians(26f));
            assertEquals(0f, minTransformedY(verts, skin, m), 1e-4f, id + " skin should touch ground at 26 deg");
            assertEquals(0.112f, lift26, 0.005f, id + " lift at 26 deg must match rounded body skin, not quilt/tail/shell/hair");
        }
    }

    @Test void maxStandingPitchKeepsBodyAndWornPartsAboveGroundForAllModels() {
        for (String id : allModelIds()) {
            var model = readJson("/assets/mcyukkuri/yukkuri/" + id + ".json");
            float[] verts = vertices(model);
            int[] skin = skinRanges(model);
            for (boolean accessory : new boolean[]{false, true}) {
                int[] visible = visibleRanges(model, id, accessory);
                float maxLean = Overlays.maxStandingPitch(verts, 8, skin, visible, 26f);
                assertTrue(maxLean >= 0f && maxLean <= 26f, id + " acc=" + accessory);
                float lift = Overlays.standingPitchLift(verts, 8, skin, maxLean);
                var m = new Matrix4f().translate(0f, lift, 0f).rotateX((float) Math.toRadians(maxLean));
                assertEquals(0f, minTransformedY(verts, skin, m), 1e-4f, id + " skin grounded at maxLean=" + maxLean);
                assertTrue(minTransformedY(verts, visible, m) >= -0.01f / 16f - 1e-4f,
                        () -> id + " acc=" + accessory + " sank at maxLean=" + maxLean);
            }
        }
        // Specific geometric sanity checks (no species list in production code).
        assertEquals(2.0f, maxLeanFor("marisa_kotatsu", true), 0.5f, "Kotatsu quilt limits lean while worn");
        assertEquals(26.0f, maxLeanFor("marisa_kotatsu", false), 0.01f, "Tableless kotatsu Marisa leans normally");
        assertEquals(10.0f, maxLeanFor("chen_longtail", true), 0.5f, "Long tail hits ground around 10 deg");
        assertEquals(18.5f, maxLeanFor("chen", true), 0.5f, "Standard tail hits ground around 18.5 deg");
        assertEquals(20.25f, maxLeanFor("patchouli", true), 0.5f, "Long back hair hits ground around 20.25 deg");
        assertEquals(26.0f, maxLeanFor("reimu", true), 0.01f);
        assertEquals(26.0f, maxLeanFor("marisa", true), 0.01f);
    }

    private static float maxLeanFor(String id, boolean accessory) {
        var model = readJson("/assets/mcyukkuri/yukkuri/" + id + ".json");
        return Overlays.maxStandingPitch(vertices(model), 8, skinRanges(model), visibleRanges(model, id, accessory), 26f);
    }

    @Test void presentationLiftGroundsBodySkinAcrossAllAdultStateKeyframes() {
        var states = readJson("/assets/mcyukkuri/yukkuri_presentation/adult_states.json");
        String[] branches = {"heat", "relief", "act", "pinned", "rapem", "pair_peni", "pair_mamu"};
        for (String id : allModelIds()) {
            var model = readJson("/assets/mcyukkuri/yukkuri/" + id + ".json");
            float[] verts = vertices(model);
            int[] skin = skinRanges(model);
            for (String branch : branches) {
                for (var rawKey : states.getAsJsonArray(branch)) {
                    var arr = rawKey.getAsJsonArray();
                    float[] value = new float[6];
                    for (int k = 0; k < 6; k++) value[k] = arr.get(k + 1).getAsFloat();
                    float lift = Overlays.standingPresentationLift(verts, 8, skin, value);
                    var m = new Matrix4f().translate(0f, lift, 0f).mul(Overlays.presentation(value));
                    float posedMin = minTransformedY(verts, skin, m);
                    if (lift > 0f) {
                        assertEquals(ReproductionPose.GROUND_MARGIN, posedMin, 1e-4f,
                                () -> id + " branch=" + branch + " skin lifted off ground");
                    } else {
                        assertTrue(posedMin >= ReproductionPose.GROUND_MARGIN - 1e-4f,
                                () -> id + " branch=" + branch + " skin sank below margin");
                    }
                }
            }
        }
    }
}

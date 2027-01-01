package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.PresentationModels;
import io.github.longshou.mcyukkuri.pose.RaincoatShell;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** The raincoat closes over skin and hair on the shipped bodies as they move (user 12-28: no clipping beside the face on the move). */
class RaincoatFitTest {
    private static final String[] MODELS = {"reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre", "reimu_deibu", "marisa_bean", "reimu_wasa"};
    private static final String[] CLIPS = {"idle", "waddle", "hop", "turn", "sleep", "eat", "puff", "stretch", "side_bend", "press", "be_cradled", "restrain", "rump_dance"};
    /** What comes out of each kind: the ribbon's knot, both tails together, each wing. */
    private static final Map<String, Integer> OPENINGS = Map.of("reimu", 1, "chen", 1, "remilia", 2, "flandre", 2);
    private static final int FLOATS = 8;

    private static JsonObject read(String path) throws IOException {
        try (var in = RaincoatFitTest.class.getResourceAsStream("/assets/mcyukkuri/" + path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static float[] readFloats(com.google.gson.JsonElement el) {
        if (el.isJsonPrimitive()) {
            var bytes = java.util.Base64.getDecoder().decode(el.getAsString());
            var fb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            var out = new float[fb.remaining()];
            fb.get(out);
            return out;
        }
        var raw = el.getAsJsonArray();
        var out = new float[raw.size()];
        for (int i = 0; i < out.length; i++) out[i] = raw.get(i).getAsFloat();
        return out;
    }

    private static JsonObject frame(String clip, float time, JsonArray headwear, boolean bare, float belly) {
        var coat = new JsonObject();
        coat.add("accessories", headwear); coat.addProperty("bare", bare); coat.addProperty("measure", true);
        var request = new JsonObject();
        request.addProperty("action", clip); request.addProperty("time", time); request.addProperty("expression", "neutral");
        request.addProperty("scale", 1); request.addProperty("vertexFormat", "float32le"); request.add("raincoat", coat);
        if (belly > 0) { var spec = new JsonObject(); spec.addProperty("amount", belly); spec.addProperty("contraction", 0); request.add("belly", spec); }
        return request;
    }

    private static float[] covers(String where, JsonObject drawn) {
        var fit = drawn.getAsJsonObject("raincoat_fit");
        assertNotNull(fit, where + ": no coat");
        assertTrue(fit.get("out").getAsFloat() <= 0, where + ": " + fit);
        assertTrue(fit.get("strays").getAsFloat() <= 0, where + ": a limb beside its opening " + fit);
        var mesh = readFloats(drawn.get("raincoat"));
        for (float value : mesh) assertTrue(Float.isFinite(value), where + ": broken mesh");
        return mesh;
    }

    private static float minY(float[] mesh) {
        float low = Float.MAX_VALUE;
        for (int i = 0; i < mesh.length; i += FLOATS) low = Math.min(low, mesh[i + 1]);
        return low;
    }

    private static Path assets() { return Path.of("src/main/resources/assets/mcyukkuri").toAbsolutePath(); }
    private static RenderPose loadPose(String id) throws IOException {
        var request = new JsonObject();
        request.add("model", read("yukkuri/" + id + ".json"));
        request.add("fit", PresentationModels.revision(assets(), "placement_fit", id));
        request.add("revision", PresentationModels.revision(assets(), "motion_corrections", id));
        return new RenderPose(request);
    }

    @Test
    void nothingComesThroughTheCoatOnTheMove() throws IOException {
        JsonObject living = read("yukkuri_presentation/living.json").getAsJsonObject("variants"), subspecies = read("yukkuri_presentation/subspecies.json");
        for (String id : MODELS) {
            var pose = loadPose(id);
            var headwear = (living.has(id) ? living : subspecies).getAsJsonObject(id).getAsJsonArray("accessory_prefixes");
            float clock = 0, travel = 0, yaw = 0;
            for (String clip : CLIPS) {
                for (float time : new float[]{.15f, .5f, .9f}) {
                    clock += .05f;
                    travel += clip.equals("hop") ? 4f : clip.equals("waddle") ? 1.6f : .6f;
                    if (clip.equals("turn")) yaw += 9f;
                    boolean hangs = clip.equals("be_cradled") || clip.equals("restrain");
                    var request = frame(clip, time, headwear, false, 0);
                    var spec = request.getAsJsonObject("raincoat");
                    var way = new JsonArray();
                    way.add(0); way.add(clip.equals("hop") && time < .6f ? 3f : 0f); way.add(-travel);
                    spec.addProperty("clock", clock); spec.add("travel", way); spec.addProperty("yaw", yaw); spec.addProperty("hangs", hangs);
                    var drawn = pose.draw(request, null);
                    var mesh = covers(id + " " + clip + "@" + time, drawn.data());
                    assertTrue(minY(mesh) >= minY(drawn.vertices()) - .05f, id + " " + clip + "@" + time + ": coat below floor");
                }
            }
            var cut = pose.draw(frame("idle", 0, headwear, false, 0), null).data().getAsJsonObject("raincoat_fit");
            assertEquals(OPENINGS.getOrDefault(id.split("_")[0], 0), cut.get("openings").getAsInt(), id + " openings");
            assertEquals(id.startsWith("chen") ? 2 : 0, cut.get("pockets").getAsInt(), id + " ear pockets");
            covers(id + " without headwear", pose.draw(frame("waddle", .3f, headwear, true, 0), null).data());
            for (String clip : CLIPS) for (float belly : new float[]{.5f, 1})
                covers(id + " pregnant " + belly + " " + clip, pose.draw(frame(clip, .3f, headwear, false, belly), null).data());
        }
    }

    @Test
    void sidelocksHangOverTheCoatAndTheFaceStaysFree() throws IOException {
        var pose = loadPose("reimu");
        var headwear = new JsonArray(); headwear.add("bow_");
        var plain = frame("idle", 0, headwear, false, 0); plain.remove("raincoat");
        var worn = pose.draw(frame("idle", 0, headwear, false, 0), null);
        assertEquals(0, worn.data().getAsJsonObject("raincoat_fit").get("sunk").getAsFloat(), 1e-4f, "no lock sinks into the cloth");
        float[] after = worn.vertices(), before = pose.draw(plain, null).vertices();
        for (var raw : pose.data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject(); String name = part.get("name").getAsString();
            int first = part.get("start").getAsInt() * FLOATS, end = first + part.get("count").getAsInt() * FLOATS;
            float out = 0, moved = 0;
            for (int i = first; i < end; i += FLOATS) {
                out = Math.max(out, Math.abs(after[i]) - Math.abs(before[i]));
                moved = Math.max(moved, Math.abs(after[i] - before[i]) + Math.abs(after[i + 1] - before[i + 1]) + Math.abs(after[i + 2] - before[i + 2]));
            }
            // The upper frill is where the lock comes out of the hair, above the cape: from there it slants out over the cloth.
            if (name.startsWith("cuff") && !name.startsWith("cuff_top")) assertTrue(out > .2f, name + " is carried out over the cloth: " + out);
            if (name.startsWith("face_") || name.startsWith("bang") || name.endsWith("_body_surface")) assertEquals(0, moved, 1e-4f, name);
        }
    }

    private static float[] coat(RenderPose pose, JsonArray headwear, String clip, float time, Float clock, float travel) { return coat(pose, headwear, clip, time, clock, 0, travel, 0, false); }

    private static float[] coat(RenderPose pose, JsonArray headwear, String clip, float time, Float clock, float travel, boolean hangs) { return coat(pose, headwear, clip, time, clock, 0, travel, 0, hangs); }

    private static float[] coat(RenderPose pose, JsonArray headwear, String clip, float time, Float clock, float travelY, float travelZ, float yaw, boolean hangs) {
        var request = frame(clip, time, headwear, false, 0);
        if (clock != null) {
            var spec = request.getAsJsonObject("raincoat"); var way = new JsonArray();
            way.add(0); way.add(travelY); way.add(-travelZ); spec.addProperty("clock", clock); spec.add("travel", way); spec.addProperty("yaw", yaw); spec.addProperty("hangs", hangs);
        }
        var drawnObj = pose.draw(request, null);
        var drawn = drawnObj.data();
        var out = covers(clip + "@" + time, drawn);
        assertTrue(minY(out) >= minY(drawnObj.vertices()) - .05f, clip + "@" + time + ": coat below floor " + minY(out) + " vs " + minY(drawnObj.vertices()));
        return out;
    }

    private static float hemWidth(float[] coat) {
        float low = Float.MAX_VALUE, left = low, right = -low;
        for (int i = 0; i < coat.length; i += FLOATS) low = Math.min(low, coat[i + 1]);
        for (int i = 0; i < coat.length; i += FLOATS) if (coat[i + 1] < low + .3f) { left = Math.min(left, coat[i]); right = Math.max(right, coat[i]); }
        return right - left;
    }

    private static float apart(float[] a, float[] b) {
        float most = 0;
        for (int i = 0; i < a.length; i += FLOATS) for (int c = 0; c < 3; c++) most = Math.max(most, Math.abs(a[i + c] - b[i + c]));
        return most;
    }

    /** User 12-28/12-29: heavy oiled cloth follows late, swings out and settles in 1-2 beats; seen on walk, turn, hop/landing and lift; small on small bodies. */
    @Test
    void theHemComesAfterTheBodyAndComesToRest() throws IOException {
        var pose = loadPose("chen");
        var headwear = new JsonArray(); headwear.add("chen_hat_");
        float[] still = coat(pose, headwear, "idle", 0, null, 0);
        assertEquals(0, apart(still, coat(pose, headwear, "idle", 0, 0f, 0)), 1e-3f, "a coat just put on hangs still");
        float clock = 0, travel = 0, lag = 0;
        for (int i = 0; i < 6; i++) { clock += .05f; travel += 1.6f; lag = Math.max(lag, apart(still, coat(pose, headwear, "idle", 0, clock, travel))); }
        assertTrue(lag > .18f && lag < .55f, "walk hem lag: " + lag);
        float rest = Float.MAX_VALUE;
        for (int i = 0; i < 20; i++) { clock += .05f; rest = apart(still, coat(pose, headwear, "idle", 0, clock, travel)); }
        assertTrue(rest < .02f, "settles in 1-2 beats: " + rest);
        // turn: lazy lag that settles cleanly
        float yaw = 0, turnLag = 0;
        for (int i = 0; i < 8; i++) { clock += .05f; yaw += 9f; turnLag = Math.max(turnLag, apart(still, coat(pose, headwear, "idle", 0, clock, 0, travel, yaw, false))); }
        assertTrue(turnLag > .10f && turnLag < .50f, "turn hem lag: " + turnLag);
        for (int i = 0; i < 20; i++) { clock += .05f; rest = apart(still, coat(pose, headwear, "idle", 0, clock, 0, travel, yaw, false)); }
        assertTrue(rest < .02f, "turn settles: " + rest);
        // lifted, the skirt falls in against the body; set down it spreads again
        float[] held = null;
        for (int i = 0; i < 24; i++) { clock += .05f; held = coat(pose, headwear, "idle", 0, clock, 0, travel, yaw, true); }
        assertTrue(hemWidth(held) < hemWidth(still) - .9f, "the skirt falls in: " + hemWidth(still) + " " + hemWidth(held));
        // hop up and landing while on ground vs tucked: measure pure vertical swing against each rest shape
        float y = 0, hopLag = 0, landLag = 0;
        for (int i = 0; i < 4; i++) { clock += .05f; y += 3.2f; hopLag = Math.max(hopLag, apart(held, coat(pose, headwear, "idle", 0, clock, y, travel, yaw, true))); }
        for (int i = 0; i < 4; i++) { clock += .05f; y -= 3.2f; hopLag = Math.max(hopLag, apart(held, coat(pose, headwear, "idle", 0, clock, y, travel, yaw, true))); }
        assertTrue(hopLag > .20f && hopLag < .95f, "airborne vertical swing bounded: " + hopLag);
        for (int i = 0; i < 24; i++) { clock += .05f; held = coat(pose, headwear, "idle", 0, clock, 0, travel, yaw, false); }
        assertTrue(apart(still, held) < .03f, "and spreads again");
        for (int i = 0; i < 4; i++) { clock += .05f; y -= 3.2f; coat(pose, headwear, "idle", 0, clock, y, travel, yaw, false); }
        for (int i = 0; i < 6; i++) { clock += .05f; landLag = Math.max(landLag, apart(still, coat(pose, headwear, "idle", 0, clock, 0, travel, yaw, false))); }
        assertTrue(landLag > .20f && landLag < .90f, "landing hem lag bounded: " + landLag);
        // small body swings less than a full-sized one at the same world walking speed
        var bean = loadPose("marisa_bean");
        var beanHat = new JsonArray(); beanHat.add("marisa_hat_");
        float[] beanStill = coat(bean, beanHat, "idle", 0, null, 0);
        float beanClock = 0, beanTravel = 0, beanLag = 0;
        for (int i = 0; i < 6; i++) { beanClock += .05f; beanTravel += 1.6f; beanLag = Math.max(beanLag, apart(beanStill, coat(bean, beanHat, "idle", 0, beanClock, beanTravel))); }
        assertTrue(beanLag > .03f && beanLag < lag * .8f, "small body lag " + beanLag + " vs chen " + lag);
    }

    /** Game-side block transforms feed the same model-unit delta as RenderPose and keep exact cache stability far from spawn. */
    @Test
    void worldDeltaUsesModelUnitsAndDoubleCameraSubtraction() {
        var delta = new Matrix4f();
        var scratch = new Matrix4f();
        // Entity stands still at (100000, 64, -100000) while camera moves 1.25 blocks on X and -0.5 on Z.
        var prevLocal = new Matrix4f().translation(-2f, 0f, 3f);
        var nowLocal = new Matrix4f().translation(-3.25f, 0f, 3.5f);
        assertTrue(!RaincoatShell.hasMoved(prevLocal, 100002.0, 64.0, -100003.0, nowLocal, 100003.25, 64.0, -100003.5),
                "stationary entity far from spawn must not trip moved()");
        RaincoatShell.worldDelta(prevLocal, 100002.0, 64.0, -100003.0, nowLocal, 100003.25, 64.0, -100003.5, delta, scratch);
        assertEquals(0f, delta.m30(), 1e-4f);
        assertEquals(0f, delta.m31(), 1e-4f);
        assertEquals(0f, delta.m32(), 1e-4f);

        // Walking 0.1 blocks/tick along -Z (2 blocks/s = 1.6 model units/tick) yields +1.6 model units in previous-frame delta.
        var stepPrev = new Matrix4f().translation(0f, 0f, -1f);
        var stepNow = new Matrix4f().translation(0f, 0f, -1.1f);
        assertTrue(RaincoatShell.hasMoved(stepPrev, 100000.0, 64.0, -100000.0, stepNow, 100000.0, 64.0, -100000.0));
        RaincoatShell.worldDelta(stepPrev, 100000.0, 64.0, -100000.0, stepNow, 100000.0, 64.0, -100000.0, delta, scratch);
        assertEquals(0f, delta.m30(), 1e-4f);
        assertEquals(0f, delta.m31(), 1e-4f);
        assertEquals(1.6f, delta.m32(), 1e-4f);
    }
}

package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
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

    private static JsonObject frame(String clip, float time, JsonArray headwear, boolean bare, float belly) {
        var coat = new JsonObject();
        coat.add("accessories", headwear); coat.addProperty("bare", bare); coat.addProperty("measure", true);
        var request = new JsonObject();
        request.addProperty("action", clip); request.addProperty("time", time); request.addProperty("expression", "neutral");
        request.addProperty("scale", 1); request.add("raincoat", coat);
        if (belly > 0) { var spec = new JsonObject(); spec.addProperty("amount", belly); spec.addProperty("contraction", 0); request.add("belly", spec); }
        return request;
    }

    private static void covers(String where, JsonObject drawn) {
        var fit = drawn.getAsJsonObject("raincoat_fit");
        assertNotNull(fit, where + ": no coat");
        assertTrue(fit.get("out").getAsFloat() <= 0, where + ": " + fit);
        assertTrue(fit.get("strays").getAsFloat() <= 0, where + ": a limb beside its opening " + fit);
        for (var value : drawn.getAsJsonArray("raincoat")) assertTrue(Float.isFinite(value.getAsFloat()), where + ": broken mesh");
    }

    @Test
    void nothingComesThroughTheCoatOnTheMove() throws IOException {
        JsonObject fits = read("yukkuri_presentation/placement_fit.json").getAsJsonObject("models");
        JsonObject motions = read("yukkuri_presentation/motion_corrections.json").getAsJsonObject("models");
        JsonObject living = read("yukkuri_presentation/living.json").getAsJsonObject("variants"), subspecies = read("yukkuri_presentation/subspecies.json");
        for (String id : MODELS) {
            var request = new JsonObject();
            request.add("model", read("yukkuri/" + id + ".json")); request.add("fit", fits.get(id)); request.add("revision", motions.get(id));
            var pose = new RenderPose(request);
            var headwear = (living.has(id) ? living : subspecies).getAsJsonObject(id).getAsJsonArray("accessory_prefixes");
            for (String clip : CLIPS) for (float time : new float[]{.15f, .5f, .9f})
                covers(id + " " + clip + "@" + time, pose.draw(frame(clip, time, headwear, false, 0), null).data());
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
        var request = new JsonObject();
        request.add("model", read("yukkuri/reimu.json"));
        request.add("fit", read("yukkuri_presentation/placement_fit.json").getAsJsonObject("models").get("reimu"));
        request.add("revision", read("yukkuri_presentation/motion_corrections.json").getAsJsonObject("models").get("reimu"));
        var pose = new RenderPose(request);
        var headwear = new JsonArray(); headwear.add("bow_");
        var plain = frame("idle", 0, headwear, false, 0); plain.remove("raincoat");
        float[] before = pose.draw(plain, null).vertices(), after = pose.draw(frame("idle", 0, headwear, false, 0), null).vertices();
        for (var raw : request.getAsJsonObject("model").getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject(); String name = part.get("name").getAsString();
            int first = part.get("start").getAsInt() * FLOATS, end = first + part.get("count").getAsInt() * FLOATS;
            float out = 0, moved = 0;
            for (int i = first; i < end; i += FLOATS) {
                out = Math.max(out, Math.abs(after[i]) - Math.abs(before[i]));
                moved = Math.max(moved, Math.abs(after[i] - before[i]) + Math.abs(after[i + 1] - before[i + 1]) + Math.abs(after[i + 2] - before[i + 2]));
            }
            if (name.startsWith("cuff")) assertTrue(out > .2f, name + " is carried out over the cloth: " + out);
            if (name.startsWith("face_") || name.startsWith("bang") || name.endsWith("_body_surface")) assertEquals(0, moved, 1e-4f, name);
        }
    }

    private static float[] coat(RenderPose pose, JsonArray headwear, String clip, float time, Float clock, float travel) { return coat(pose, headwear, clip, time, clock, travel, false); }

    private static float[] coat(RenderPose pose, JsonArray headwear, String clip, float time, Float clock, float travel, boolean hangs) {
        var request = frame(clip, time, headwear, false, 0);
        if (clock != null) {
            var spec = request.getAsJsonObject("raincoat"); var way = new JsonArray();
            way.add(0); way.add(0); way.add(-travel); spec.addProperty("clock", clock); spec.add("travel", way); spec.addProperty("hangs", hangs);
        }
        var drawn = pose.draw(request, null).data();
        covers(clip + "@" + time, drawn);
        var raw = drawn.getAsJsonArray("raincoat"); var out = new float[raw.size()];
        for (int i = 0; i < out.length; i++) out[i] = raw.get(i).getAsFloat();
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

    /** User 12-28: the coat is to go along as the body moves. A body that sets off leaves its hem behind for a moment; standing, it hangs as before, without a bounce. */
    @Test
    void theHemComesAfterTheBodyAndComesToRest() throws IOException {
        var request = new JsonObject();
        request.add("model", read("yukkuri/chen.json"));
        request.add("fit", read("yukkuri_presentation/placement_fit.json").getAsJsonObject("models").get("chen"));
        request.add("revision", read("yukkuri_presentation/motion_corrections.json").getAsJsonObject("models").get("chen"));
        var pose = new RenderPose(request);
        var headwear = new JsonArray(); headwear.add("chen_hat_");
        float[] still = coat(pose, headwear, "idle", 0, null, 0);
        assertEquals(0, apart(still, coat(pose, headwear, "idle", 0, 0f, 0)), 1e-3f, "a coat just put on hangs still");
        float clock = 0, travel = 0, lag = 0;
        for (int i = 0; i < 6; i++) { clock += .05f; travel += 1.6f; lag = Math.max(lag, apart(still, coat(pose, headwear, "idle", 0, clock, travel))); }
        assertTrue(lag > .15f && lag < 1, "the hem lags: " + lag);
        float before = Float.MAX_VALUE;
        for (int i = 0; i < 24; i++) {
            clock += .05f;
            float now = apart(still, coat(pose, headwear, "idle", 0, clock, travel));
            if (i > 8) assertTrue(now < before + .02f, "it does not bounce: " + before + " " + now);
            before = now;
        }
        assertTrue(before < .03f, "it comes to rest: " + before);
        // lifted, the skirt no longer spread over the ground falls in against the body; set down it spreads again
        float[] held = null;
        for (int i = 0; i < 24; i++) { clock += .05f; held = coat(pose, headwear, "idle", 0, clock, travel, true); }
        assertTrue(hemWidth(held) < hemWidth(still) - .9f, "the skirt falls in: " + hemWidth(still) + " " + hemWidth(held));
        for (int i = 0; i < 24; i++) { clock += .05f; held = coat(pose, headwear, "idle", 0, clock, travel, false); }
        assertTrue(apart(still, held) < .03f, "and spreads again");
    }
}

package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A squeezed face is pressed and stretched as one: the mouth is painted on the head like the eyes, and nothing bends it by itself. */
class PressedFaceTest {
    private static float[] size(JsonObject model, String name, SqueezeDeform.State state) {
        var vertices = model.getAsJsonArray("vertices");
        for (var raw : model.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            if (!part.get("name").getAsString().equals(name)) continue;
            float left = 99, right = -99, low = 99, high = -99;
            int first = part.get("start").getAsInt();
            for (int v = first; v < first + part.get("count").getAsInt(); v++) {
                if (vertices.get(v * 8 + 7).getAsFloat() >= -.15f) continue;
                var at = state.warp(SqueezeDeform.Frame.STANDARD, new Vector3f(vertices.get(v * 8).getAsFloat(), vertices.get(v * 8 + 1).getAsFloat(), vertices.get(v * 8 + 2).getAsFloat()));
                left = Math.min(left, at.x); right = Math.max(right, at.x); low = Math.min(low, at.y); high = Math.max(high, at.y);
            }
            return new float[]{right - left, high - low};
        }
        throw new AssertionError(name);
    }

    @Test void theMouthKeepsItsSizeAgainstTheEyesUnderAFullSqueeze() throws Exception {
        for (var form : new String[]{"reimu", "marisa", "marisa_kotatsu"}) {
            var model = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/mcyukkuri/yukkuri/" + form + ".json"))).getAsJsonObject();
            for (var mode : SqueezeDeform.Mode.values()) {
                var full = new SqueezeDeform.State(mode, 1f, 0, 0);
                float[] mouth = size(model, "face_mouth", SqueezeDeform.State.NONE), eye = size(model, "face_eye_left", SqueezeDeform.State.NONE);
                float[] pressedMouth = size(model, "face_mouth", full), pressedEye = size(model, "face_eye_left", full);
                float wide = pressedMouth[0] / pressedEye[0] / (mouth[0] / eye[0]), tall = pressedMouth[1] / pressedEye[1] / (mouth[1] / eye[1]);
                System.out.printf("Pressed face %s %s: mouth to eye %.2f times as wide, %.2f times as tall as unpressed%n", form, mode, wide, tall);
                assertTrue(wide > .55f && wide < 1.45f && tall > .55f && tall < 1.45f, form + " " + mode + ": " + wide + " x " + tall);
            }
        }
    }
}

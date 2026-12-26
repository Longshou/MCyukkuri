package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import io.github.longshou.mcyukkuri.pose.Rig;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Two of one size side by side in the nuzzle, as a film draws them. Their cheeks meet half way between their feet: what hangs at a cheek lies
 * behind it and not in the other one, and a hat is pushed off the other head by one hand only ({@code pose/BrimTip}), so it stays on its own.
 */
class CheekToCheekTest {
    /** The cheeks lie together from here to here (seconds). */
    private static final float FROM = 2, TO = 7.4f;
    /** Below the fringe (model units). Over it the hair of two heads that touch always meets. */
    private static final float FRINGE = 6;
    /** How far a strand may reach past the place where the cheeks meet and past the hair of its own head (model units), and how far a hat may lean
     *  on its head (degrees). */
    private static final float SUNK = .8f, LEAN = 18;

    private record Body(String form, String id, JsonObject data, Rig.Bone[] bones) {
        private int bone(String name) {
            for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i;
            return -1;
        }
        /** Start and count of the parts that hang on this bone: a side bone's strand, or the skin and the fixed hair of the head. */
        private List<int[]> on(String name) {
            var out = new ArrayList<int[]>();
            int root = bone(name);
            for (var raw : data.getAsJsonArray("parts")) {
                var part = raw.getAsJsonObject();
                int start = part.get("start").getAsInt(), bone = data.getAsJsonArray("weights").get(start).getAsJsonArray().get(0).getAsInt();
                if (root >= 0 && Rig.descends(bones, bone, root)) out.add(new int[]{start, part.get("count").getAsInt()});
            }
            return out;
        }
    }

    private static Body body(Path assets, String form) throws Exception {
        var request = new JsonObject();
        request.addProperty("op", "register");
        request.add("model", new OfflineModel(assets, form).data);
        var out = RenderPose.run(assets, request);
        var data = out.getAsJsonObject("model");
        return new Body(form, out.get("id").getAsString(), data, Rig.bones(data.getAsJsonArray("bones")));
    }

    private static JsonObject frame(Path assets, Body own, Body other, String clip, float seconds, float offset) throws Exception {
        return RenderPose.run(assets, JsonParser.parseString("{op:render,id:'" + own.id + "',action:" + clip + ",time:" + seconds + ",clock:" + seconds
                + ",expression:neutral,scale:1,beside:[{id:'" + other.id + "',scale:1,yaw:0,offset:[" + offset + ",0,0]}]}").getAsJsonObject());
    }

    /** How far the strand between them goes past the meeting place, and how far the hat leans. */
    private static float[] measure(Body own, String side, JsonObject frame, float meets) {
        float[] v = Rig.floats(frame.getAsJsonArray("vertices"));
        float sign = side.equals("right") ? 1 : -1, sunk = reach(v, own.on("hand_" + side), sign) - Math.max(meets, reach(v, own.on("head"), sign));
        int hat = own.bone("hat_follow");
        return new float[]{sunk, hat < 0 ? 0 : (float) Math.toDegrees(up(frame, hat).angle(up(frame, own.bone("features_squash"))))};
    }

    /** The farthest of these parts to this side, below the fringe. */
    private static float reach(float[] vertices, List<int[]> parts, float sign) {
        float out = Float.NEGATIVE_INFINITY;
        for (var part : parts) for (int i = part[0]; i < part[0] + part[1]; i++)
            if (vertices[i * 8 + 1] < FRINGE) out = Math.max(out, sign * vertices[i * 8]);
        return out;
    }

    private static Vector3f up(JsonObject frame, int bone) {
        var rows = frame.getAsJsonArray("world").get(bone).getAsJsonArray();
        return new Vector3f(rows.get(1).getAsFloat(), rows.get(5).getAsFloat(), rows.get(9).getAsFloat());
    }

    @Test void nothingGoesThroughTheOther() throws Exception {
        var assets = Path.of(CheekToCheekTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json").toURI()).getParent().getParent();
        var faults = new ArrayList<String>();
        for (var pair : List.of(List.of("reimu", "marisa"), List.of("marisa", "patchouli"), List.of("remilia", "reimu"))) {
            Body left = body(assets, pair.get(0)), right = body(assets, pair.get(1));
            float apart = (float) SideProfile.nuzzle(new SideProfile.Body(left.form, 1, 0), new SideProfile.Body(right.form, 1, 0), 0).across();
            var worst = new float[2][2];
            for (float t = FROM; t <= TO; t += .2f) {
                for (int pass = 0; pass < 2; pass++) { // a hat answers the other body as last drawn
                    var one = measure(left, "left", frame(assets, left, right, "snuggle_left", t, -apart), apart / 2);
                    var two = measure(right, "right", frame(assets, right, left, "snuggle_right", t, apart), apart / 2);
                    if (pass == 1) for (int k = 0; k < 2; k++) { worst[0][k] = Math.max(worst[0][k], one[k]); worst[1][k] = Math.max(worst[1][k], two[k]); }
                }
            }
            for (int k = 0; k < 2; k++) {
                String line = pair.get(k) + " beside " + pair.get(1 - k) + ": strand " + worst[k][0] + ", hat " + worst[k][1];
                System.out.println("CheekToCheek " + line);
                if (worst[k][0] > SUNK || worst[k][1] > LEAN) faults.add(line);
            }
        }
        assertTrue(faults.isEmpty(), () -> "strands in the other's cheek (model units) or hats off the head (degrees): " + faults);
    }
}

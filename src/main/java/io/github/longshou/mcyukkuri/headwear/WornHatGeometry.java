package io.github.longshou.mcyukkuri.headwear;

import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import io.github.longshou.mcyukkuri.pose.Overlays;

/** The authored worn-hat motion and contact shapes, and lift-off motion for every removable ornament. */
public final class WornHatGeometry {
    static final JsonObject DATA = GeometryJson.read("yukkuri_presentation/hat_interactions.json").data();

    public static JsonObject worn(String assetId) {
        return DATA.getAsJsonObject("variants").getAsJsonObject(assetId);
    }

    /** Any removable ornament (hats, caps, bonnets, headbands, bows, shells) with its lift-off bone(s) and authored motion. */
    public static JsonObject ornament(String assetId) {
        return DATA.getAsJsonObject("ornaments").getAsJsonObject(assetId);
    }

    /** Pose this form's ornament at a lift-off phase: hats on the shared curve ({@link Overlays#hat}), tied ornaments on their baked track.
     *  The put-back plays the same motion backwards. */
    public static void applyMotion(float[][] pose, String assetId, float phase, boolean returning) {
        var orn = ornament(assetId);
        if (orn == null) return;
        var bones = orn.getAsJsonArray("bones");
        if (!orn.has("track")) {
            float lift = orn.get("lift").getAsFloat(), forward = orn.get("forward").getAsFloat();
            for (var bone : bones) Overlays.hat(pose[bone.getAsInt()], phase, returning, lift, forward);
            return;
        }
        var track = orn.getAsJsonArray("track");
        float at = Math.clamp(returning ? 1 - phase : phase, 0, 1) * (track.size() - 1);
        int from = Math.min((int) at, track.size() - 2);
        for (int i = 0; i < bones.size(); i++) {
            var a = track.get(from).getAsJsonArray().get(i).getAsJsonArray();
            var b = track.get(from + 1).getAsJsonArray().get(i).getAsJsonArray();
            float[] bone = pose[bones.get(i).getAsInt()];
            for (int k = 0; k < 6; k++) bone[k] += a.get(k).getAsFloat() + (at - from) * (b.get(k).getAsFloat() - a.get(k).getAsFloat());
        }
    }

    private WornHatGeometry() {}
}

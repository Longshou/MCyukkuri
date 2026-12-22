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

    /** Any removable ornament (hats, caps, bonnets, headbands, bows, shells) with authored lift-off bone(s) and travel. */
    public static JsonObject ornament(String assetId) {
        var ornaments = DATA.getAsJsonObject("ornaments");
        return ornaments != null ? ornaments.getAsJsonObject(assetId) : worn(assetId);
    }

    /** Apply the shared lift-off or put-back curve ({@link Overlays#hat}) to every bone carrying this form's ornament. */
    public static void applyMotion(float[][] pose, String assetId, float phase, boolean returning) {
        var orn = ornament(assetId);
        if (orn == null) return;
        float lift = orn.get("lift").getAsFloat(), forward = orn.get("forward").getAsFloat();
        if (orn.has("bones")) {
            for (var el : orn.getAsJsonArray("bones")) Overlays.hat(pose[el.getAsInt()], phase, returning, lift, forward);
        } else {
            Overlays.hat(pose[orn.get("bone").getAsInt()], phase, returning, lift, forward);
        }
    }

    private WornHatGeometry() {}
}

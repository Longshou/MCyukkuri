package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.packs.resources.ResourceManager;

/** The straining clips of a body that relieves itself, and what leaves it. */
final class ToiletPresentation {
    /** The dropping's prop and the share of its full size it first shows at the opening. */
    private static final String WASTE = "yukkuri_waste";
    private static final float EMERGING = .35f;
    private ToiletPresentation() {}

    static JsonObject reload(ResourceManager resources) {
        try (var reader = resources.getResourceOrThrow(MCYukkuri.id("yukkuri_presentation/toilet_contact.json")).openAsReader()) {
            var data = JsonParser.parseReader(reader).getAsJsonObject();
            if (data.get("format").getAsInt() != 1) throw new IllegalArgumentException("Unsupported toilet motions");
            return data.getAsJsonObject("models");
        } catch (IOException error) { throw new UncheckedIOException("Cannot load toilet presentation", error); }
    }

    /** Care at the child's rear: the first toilet and every leaf-swaddle phase. */
    static boolean rearCare(String behavior) {
        return switch (behavior) {
            case Behaviors.FIRST_TOILET_ASSIST, Behaviors.LEAF_SWADDLE_WRAP, Behaviors.SWADDLE_UNWRAP, Behaviors.SWADDLE_TOILET_ASSIST,
                    Behaviors.SWADDLE_CLEAN, Behaviors.SWADDLE_REWRAP -> true;
            default -> false;
        };
    }

    static boolean authored(String behavior) {
        return switch (behavior) {
            case Behaviors.TOILET, Behaviors.GROUND_TOILET, Behaviors.BOAT_TOILET, Behaviors.TOILET_ACCIDENT, Behaviors.FIRST_TOILET_WAIT -> true;
            default -> false;
        };
    }

    /**
     * The stool leaves the model's own anus (油菊) as the straining clip pushes: ToiletContact.stool, the same stool the server lets go
     * as the real item at {@code DROP_TICKS} (ToiletContact.release), grows out along the rear-downward normal between
     * {@code EMERGE_FROM_TICKS} and that tick. It is drawn as the very dropping the loose item and the ground pile show afterwards
     * (HouseScrapRenderer, SupplyPileRenderer), standing on {@link ToiletContact.Stool#bottom} at the ground size, so the hand-over at
     * the drop tick changes neither shape, size nor place. Drawn in the model frame under the body's own clip pose.
     */
    static void renderStool(YukkuriView actor, String behavior, float ticks, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(behavior.equals(Behaviors.TOILET) || behavior.equals(Behaviors.GROUND_TOILET) || behavior.equals(Behaviors.BOAT_TOILET) || behavior.equals(Behaviors.TOILET_ACCIDENT))) return;
        if (actor.toiletVolume() <= 0 || ticks < ToiletContact.EMERGE_FROM_TICKS || ticks >= ToiletContact.DROP_TICKS) return;
        var stool = ToiletContact.stool(actor, behavior, ticks);
        if (stool == null) return;
        var at = stool.bottom();
        // Never nothing: a small first knob at the opening that swells to the full dropping.
        float bodyScale=actor.growthScale()*actor.getScale();
        float scale = WastePresentation.scale(actor.toiletVolume()) / bodyScale
                * (float) (EMERGING + (1 - EMERGING) * stool.grown());
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.scale(scale, scale, scale);
        PropModels.center(WASTE, pose, true);
        PropModels.render(WASTE, 8, pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}

package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;

/** Renders a committed non-item bite at the lip; portions are visual only and never become an inventory stack. */
final class BodyFoodMouthRenderer {
    /** {@code eater} is the biter's model id, used when the mouthful has no remains in sight to take its filling from. */
    static void render(BodyFood.Bite bite, String eater, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (bite == null || bite.isEmpty()) return;
        float tasteScale = switch (bite.taste()) {
            case "stale" -> .9f;
            case "foul" -> .78f;
            default -> 1f;
        };
        pose.pushPose();
        pose.translate(0, -.018, -.025);
        pose.scale(.095f * tasteScale, .095f * tasteScale, .095f * tasteScale);
        PropModels.renderAs("core_filling", HairWoundAssets.lumpLook(species(bite, eater)), pose, buffers, light, overlay);
        pose.popPose();
    }

    /** A mouthful taken from remains is that body's own filling; a live or carried bite shows the biter's. */
    private static String species(BodyFood.Bite bite, String eater) {
        if (bite.source() != null)
            for (var entity : Minecraft.getInstance().level.entitiesForRendering())
                if (entity instanceof RemainsEntity remains && remains.getUUID().equals(bite.source()))
                    return RemainsRenderer.asset(remains.syncedRemains().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe());
        return eater;
    }

    private BodyFoodMouthRenderer() {}
}

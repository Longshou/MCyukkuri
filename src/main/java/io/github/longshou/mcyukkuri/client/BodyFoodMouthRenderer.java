package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Renders a committed non-item bite at the lip; portions are visual only and never become an inventory stack. */
final class BodyFoodMouthRenderer {
    private static final Map<UUID, RemainsEntity> REMAINS = new HashMap<>();
    private static Level trackedLevel;

    static void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        if (event.getLevel() != trackedLevel) {
            REMAINS.clear();
            trackedLevel = event.getLevel();
        }
        if (event.getEntity() instanceof RemainsEntity remains) {
            REMAINS.put(remains.getUUID(), remains);
        }
    }

    static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() || event.getLevel() != trackedLevel) return;
        if (event.getEntity() instanceof RemainsEntity remains) {
            REMAINS.remove(remains.getUUID(), remains);
        }
    }

    static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        if (event.getLevel() == trackedLevel) {
            REMAINS.clear();
            trackedLevel = null;
        }
    }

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
        UUID source = bite.source();
        if (source != null && Minecraft.getInstance().level == trackedLevel) {
            RemainsEntity remains = REMAINS.get(source);
            if (remains != null && !remains.isRemoved()) {
                return RemainsRenderer.asset(remains.syncedRemains().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe());
            }
        }
        return eater;
    }

    private BodyFoodMouthRenderer() {}
}

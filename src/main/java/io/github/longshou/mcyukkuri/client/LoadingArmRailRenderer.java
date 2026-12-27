package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.plant.LoadingArmRailBlock;
import io.github.longshou.mcyukkuri.plant.LoadingArmRailBlockEntity;
import io.github.longshou.mcyukkuri.plant.PlantWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;

/** The turntable in the cells of a guide rail that have no fixed beam (corner, tee, cross), always at rest east-west. */
public final class LoadingArmRailRenderer implements BlockEntityRenderer<LoadingArmRailBlockEntity> {
    private static final ResourceLocation TURNTABLE = MCYukkuri.id("block/loading_arm_rail_turntable");
    private static final ModelResourceLocation TURNTABLE_MODEL = ModelResourceLocation.standalone(TURNTABLE);

    public LoadingArmRailRenderer(BlockEntityRendererProvider.Context context) {}

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PlantWorld.RAIL_ENTITY.get(), LoadingArmRailRenderer::new);
    }

    public static void models(ModelEvent.RegisterAdditional event) { event.register(TURNTABLE_MODEL); }

    @Override public void render(LoadingArmRailBlockEntity rail, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!rail.getBlockState().getValue(LoadingArmRailBlock.SHAPE).junction()) return;
        var minecraft = Minecraft.getInstance();
        minecraft.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderType.cutout()), null,
                minecraft.getModelManager().getModel(TURNTABLE_MODEL), 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
    }
}
